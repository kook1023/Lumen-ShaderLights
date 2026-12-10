package io.github.kook1023.lumen.config.gui;

import io.github.kook1023.lumen.config.Animation;
import io.github.kook1023.lumen.config.Colors;
import io.github.kook1023.lumen.config.LightPalette;
import io.github.kook1023.lumen.config.LumenConfig;
import io.github.kook1023.lumen.config.LightMatcher;
import me.shedaniel.clothconfig2.api.AbstractConfigListEntry;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import me.shedaniel.clothconfig2.gui.AbstractConfigScreen;
import me.shedaniel.clothconfig2.gui.entries.MultiElementListEntry;
import me.shedaniel.clothconfig2.gui.entries.NestedListListEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * The in-game editor, built with Cloth Config. Only ever loaded when Cloth Config is installed.
 * Saving writes config/headys_lumen.json and applies the changes instantly (no rejoin needed).
 */
public final class ClothConfigScreen {
    private static final String KEY = "headys_lumen.config.";

    private ClothConfigScreen() {
    }

    /** One row of the item list: the data plus the widgets that edit it. */
    private static final class Row {
        final LumenConfig.Entry data;
        AbstractConfigListEntry<String> id;
        AbstractConfigListEntry<Integer> level;
        AbstractConfigListEntry<Boolean> useColor;
        AbstractConfigListEntry<Integer> hue;
        AbstractConfigListEntry<Integer> saturation;
        ColorPreviewEntry preview;
        AbstractConfigListEntry<String> pretend;
        AbstractConfigListEntry<LumenConfig.AnimationMode> animation;
        AbstractConfigListEntry<LumenConfig.SwitchMode> lightsUp;
        /** Items already in your list: "Remove on save" (null for new rows, they have the X button). */
        AbstractConfigListEntry<Boolean> remove;
        int originalHue;
        int originalSaturation;

        Row(LumenConfig.Entry data) {
            this.data = data;
        }

        List<AbstractConfigListEntry<?>> widgets() {
            return List.of(id, level, useColor, hue, saturation, preview, animation, pretend, lightsUp);
        }

        /** The colour as stored (full brightness), from the current slider positions. */
        int storedRgb() {
            return Colors.hsvToRgb(hue.getValue() / 360f, saturation.getValue() / 100f, 1f);
        }

        /** What the preview box shows: hue + saturation + intensity (as brightness). -1 = no custom colour. */
        int previewRgb() {
            if (!useColor.getValue()) {
                return -1;
            }
            float brightness = Math.max(0.15f, level.getValue() / 15f);
            return Colors.hsvToRgb(hue.getValue() / 360f, saturation.getValue() / 100f, brightness);
        }

        Component previewCaption() {
            if (!useColor.getValue()) {
                return Component.translatable(KEY + "item.preview.pack");
            }
            return Component.literal(Colors.toHex(storedRgb()) + "  |  " + level.getValue() + "/15");
        }

        /**
         * Reads the widgets back into a fresh entry. The Animations-tab settings are copied from the old entry
         * here, and the Animations tab's widgets are written over them afterwards ({@link #applyAnimations}).
         */
        LumenConfig.Entry toEntry(Map<LumenConfig.Entry, LumenConfig.Entry> origin) {
            LumenConfig.Entry e = new LumenConfig.Entry();
            e.copyAnimationFrom(data);
            origin.put(e, data);
            e.id = id.getValue() == null ? "" : id.getValue().trim();
            e.level = level.getValue();
            e.pretendToBe = pretend.getValue() == null ? "" : pretend.getValue().trim();
            e.animation = Animation.name(animation.getValue());
            e.lightsUp = Animation.name(lightsUp.getValue());
            // The colour is kept even when "Use custom colour" is off, so switching it back on restores it
            boolean moved = hue.getValue() != originalHue || saturation.getValue() != originalSaturation;
            boolean had = Colors.parseHex(data.color) >= 0;
            e.useColor = useColor.getValue();
            if (moved || (e.useColor && !had)) {
                e.color = Colors.toHex(storedRgb());
            } else {
                // untouched sliders keep the exact hex from the file (the sliders are only whole degrees/percent)
                e.color = had ? data.color : "";
            }
            return e;
        }
    }

    /** One item in the Animations tab: how that light animates. */
    private static final class AnimRow {
        final LumenConfig.Entry data;
        AbstractConfigListEntry<Animation.Type> type;
        AbstractConfigListEntry<Integer> speed;
        AbstractConfigListEntry<Integer> strength;
        AbstractConfigListEntry<Animation.Tempo> tempo;
        AbstractConfigListEntry<Animation.Beats> beats;
        AbstractConfigListEntry<Integer> tenths;
        AbstractConfigListEntry<Animation.Shape> shape;
        AbstractConfigListEntry<Integer> rise;
        AbstractConfigListEntry<Integer> hold;
        AbstractConfigListEntry<Integer> fall;
        AbstractConfigListEntry<Animation.Curve> curve;
        AbstractConfigListEntry<Integer> depth;
        AbstractConfigListEntry<Integer> beatAt;
        AbstractConfigListEntry<Integer> beatStrength;

        AnimRow(LumenConfig.Entry data) {
            this.data = data;
        }

        void writeTo(LumenConfig.Entry e) {
            e.animationType = Animation.name(type.getValue());
            e.flickerSpeed = speed.getValue();
            e.flickerStrength = strength.getValue();
            e.tempo = Animation.name(tempo.getValue());
            e.beatsPerCycle = beats.getValue().value;
            e.cycleSeconds = tenths.getValue() / 10f;
            e.waveShape = Animation.name(shape.getValue());
            e.rise = rise.getValue();
            e.hold = hold.getValue();
            e.fall = fall.getValue();
            e.curve = Animation.name(curve.getValue());
            e.depth = depth.getValue();
            e.secondBeatAt = beatAt.getValue();
            e.secondBeatStrength = beatStrength.getValue();
        }
    }

    /** Links the Light items tab and the Animations tab, which edit the same entries, while saving. */
    private static final class SaveLink {
        /** your items, one section each (in list order) */
        final List<Row> existing = new ArrayList<>();
        /** rows added with "+" (filled in when the "Add items" list saves) */
        final List<Row> added = new ArrayList<>();
        /** new entry (from the Light items tab) -> the entry it was made from */
        final Map<LumenConfig.Entry, LumenConfig.Entry> origin = new IdentityHashMap<>();
        /** original entry -> its widgets in the Animations tab */
        final Map<LumenConfig.Entry, AnimRow> animations = new IdentityHashMap<>();
    }

    /**
     * Runs after every widget saved: builds your list from the Light items tab (new rows first, as before 1.6.0 the
     * "+" put them on top; items marked "Remove" left out), then writes the Animations tab into those entries.
     */
    private static void applyItems(SaveLink link) {
        List<LumenConfig.Entry> out = new ArrayList<>();
        for (Row row : link.added) {
            out.add(row.toEntry(link.origin));
        }
        for (Row row : link.existing) {
            if (row.remove == null || !row.remove.getValue()) {
                out.add(row.toEntry(link.origin));
            }
        }
        LumenConfig.get().items = out;
        applyAnimations(link);
    }

    /** Writes the Animations tab into the entries the Light items tab produced. */
    private static void applyAnimations(SaveLink link) {
        for (LumenConfig.Entry e : LumenConfig.get().items) {
            LumenConfig.Entry from = link.origin.get(e);
            AnimRow row = from == null ? null : link.animations.get(from);
            if (row != null) {
                row.writeTo(e);
            }
        }
    }

    /**
     * @param tab the tab to open on: 1 = General, 2 = Light items, 3 = Animations, 4 = Handheld, 5 = Placed blocks
     *            (/lumen config 1-5)
     */
    public static Screen create(Screen parent, int tab) {
        LumenConfig current = LumenConfig.get();
        SaveLink link = new SaveLink();

        ConfigBuilder builder = ConfigBuilder.create()
                .setParentScreen(parent)
                .setTitle(Component.translatable(KEY + "title"))
                .setSavingRunnable(() -> {
                    applyItems(link);
                    LumenConfig.applyAndSave();
                });
        ConfigEntryBuilder eb = builder.entryBuilder();

        // ---------------------------------------------------------------- General tab
        ConfigCategory general = builder.getOrCreateCategory(Component.translatable(KEY + "category.general"));

        general.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "enabled"), current.enabled)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "enabled.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().enabled = v)
                .build());

        general.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "match_suffix"), current.matchTorchSuffix)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "match_suffix.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().matchTorchSuffix = v)
                .build());

        general.addEntry(eb.startIntSlider(Component.translatable(KEY + "light_level"), current.defaultLightLevel, 1, 15)
                .setDefaultValue(14)
                .setTooltip(Component.translatable(KEY + "light_level.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().defaultLightLevel = v)
                .build());

        general.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "spoof_id"), current.spoofTorchItemId)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "spoof_id.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().spoofTorchItemId = v)
                .build());

        general.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "nearest_item"), current.pickNearestColorItem)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "nearest_item.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().pickNearestColorItem = v)
                .build());

        // ---------------------------------------------------------------- Items tab
        ConfigCategory items = builder.getOrCreateCategory(Component.translatable(KEY + "category.items"));
        items.addEntry(eb.startTextDescription(Component.translatable(KEY + "items.help")).build());

        // Brand-new rows: a list with a "+" button (and X to drop a new row again). elem == null: "+" was pressed.
        BiFunction<Row, NestedListListEntry<Row, MultiElementListEntry<Row>>, MultiElementListEntry<Row>> newCell =
                (elem, list) -> {
                    Row row = elem != null ? elem : new Row(new LumenConfig.Entry());
                    buildWidgets(eb, row);
                    return new MultiElementListEntry<>(Component.translatable(KEY + "item.new"), row,
                            new ArrayList<>(row.widgets()), true);
                };
        items.addEntry(new NestedListListEntry<>(
                Component.translatable(KEY + "items.add"),
                new ArrayList<>(),
                true,
                () -> Optional.of(new Component[] {Component.translatable(KEY + "items.add.tooltip")}),
                saved -> {
                    link.added.clear();
                    link.added.addAll(saved);
                },
                () -> new ArrayList<>(),
                eb.getResetButtonKey(),
                true,   // X on every new row
                true,   // new rows appear at the top, right under the "+" button
                newCell));

        // Your items: one collapsible section each, so the Search box at the top of the tab finds them by id
        for (LumenConfig.Entry entry : current.items) {
            Row row = new Row(entry);
            buildWidgets(eb, row);
            row.remove = eb.startBooleanToggle(Component.translatable(KEY + "item.remove"), false)
                    .setDefaultValue(false)
                    .setTooltip(Component.translatable(KEY + "item.remove.tooltip"))
                    .setYesNoTextSupplier(v -> Component.translatable(KEY + (v ? "item.remove.yes" : "item.remove.no")))
                    .setSaveConsumer(v -> { })
                    .build();
            List<AbstractConfigListEntry> inner = new ArrayList<>(row.widgets());
            inner.add(row.remove);
            link.existing.add(row);
            items.addEntry(section(eb, Component.literal(entry.id.isBlank() ? "?" : entry.id), entry.id, inner,
                    Component.translatable(KEY + "item.section.tooltip")));
        }

        // ---------------------------------------------------------------- Animations tab
        ConfigCategory anim = builder.getOrCreateCategory(Component.translatable(KEY + "category.animations"));
        anim.addEntry(eb.startTextDescription(Component.translatable(KEY + "anim.help")).build());

        anim.addEntry(eb.startIntSlider(Component.translatable(KEY + "anim.bpm"), current.bpm, 40, 240)
                .setDefaultValue(120)
                .setTooltip(Component.translatable(KEY + "anim.bpm.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.bpm.value", v))
                .setSaveConsumer(v -> LumenConfig.get().bpm = v)
                .build());

        AbstractConfigListEntry<LumenConfig.FlickerPreset> preset = eb.startEnumSelector(
                        Component.translatable(KEY + "anim.preset"), LumenConfig.FlickerPreset.class, current.flickerPreset)
                .setDefaultValue(LumenConfig.FlickerPreset.IMMERSION)
                .setEnumNameProvider(p -> Component.translatable(KEY + "anim.preset." + p.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "anim.preset.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().flickerPreset = v)
                .build();
        anim.addEntry(preset);

        // The groups only matter in "Use the groups" mode, so they only show there
        addGroup(eb, anim, preset, "torches", current.flickerTorches, true, v -> LumenConfig.get().flickerTorches = v);
        addGroup(eb, anim, preset, "lanterns", current.flickerLanterns, true, v -> LumenConfig.get().flickerLanterns = v);
        addGroup(eb, anim, preset, "fire", current.flickerFire, true, v -> LumenConfig.get().flickerFire = v);
        addGroup(eb, anim, preset, "redstone", current.flickerRedstone, false, v -> LumenConfig.get().flickerRedstone = v);
        addGroup(eb, anim, preset, "sea", current.flickerSea, false, v -> LumenConfig.get().flickerSea = v);
        addGroup(eb, anim, preset, "nether", current.flickerNether, true, v -> LumenConfig.get().flickerNether = v);
        addGroup(eb, anim, preset, "froglights", current.flickerFroglights, true, v -> LumenConfig.get().flickerFroglights = v);
        addGroup(eb, anim, preset, "cave", current.flickerCave, true, v -> LumenConfig.get().flickerCave = v);
        addGroup(eb, anim, preset, "end", current.flickerEnd, true, v -> LumenConfig.get().flickerEnd = v);

        anim.addEntry(eb.startIntSlider(Component.translatable(KEY + "anim.default_speed"), current.defaultFlickerSpeed, 1, 20)
                .setDefaultValue(6)
                .setTooltip(Component.translatable(KEY + "anim.default_speed.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.speed.value", v))
                .setSaveConsumer(v -> LumenConfig.get().defaultFlickerSpeed = v)
                .build());

        anim.addEntry(eb.startIntSlider(Component.translatable(KEY + "anim.default_strength"), current.defaultFlickerStrength, 5, 100)
                .setDefaultValue(35)
                .setTooltip(Component.translatable(KEY + "anim.default_strength.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.percent.value", v))
                .setSaveConsumer(v -> LumenConfig.get().defaultFlickerStrength = v)
                .build());

        anim.addEntry(eb.startIntSlider(Component.translatable(KEY + "anim.glow_depth"), current.defaultGlowDepth, 0, 100)
                .setDefaultValue(30)
                .setTooltip(Component.translatable(KEY + "anim.glow_depth.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.percent.value", v))
                .setSaveConsumer(v -> LumenConfig.get().defaultGlowDepth = v)
                .build());

        anim.addEntry(eb.startIntSlider(Component.translatable(KEY + "anim.glow_seconds"),
                        Math.round(Math.max(0.2f, Math.min(10f, current.defaultGlowSeconds)) * 10f), 2, 100)
                .setDefaultValue(40)
                .setTooltip(Component.translatable(KEY + "anim.glow_seconds.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.seconds.value", String.format(Locale.ROOT, "%.1f", v / 10f)))
                .setSaveConsumer(v -> LumenConfig.get().defaultGlowSeconds = v / 10f)
                .build());

        // One collapsible section per item of your list (as it was when this screen opened)
        List<LumenConfig.Entry> animated = current.items.stream()
                .filter(e -> e.animationMode() == LumenConfig.AnimationMode.ON).toList();
        anim.addEntry(eb.startTextDescription(Component.translatable(animated.isEmpty()
                ? KEY + "anim.items.empty" : KEY + "anim.items.help")).build());
        for (LumenConfig.Entry entry : animated) {
            AnimRow row = new AnimRow(entry);
            link.animations.put(entry, row);
            anim.addEntry(buildAnimation(eb, row));
        }

        // ---------------------------------------------------------------- Handheld tab
        ConfigCategory hand = builder.getOrCreateCategory(Component.translatable(KEY + "category.handheld"));
        hand.addEntry(eb.startTextDescription(Component.translatable(KEY + "handheld.help")).build());

        hand.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "send_color"), current.sendLightColor)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "send_color.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().sendLightColor = v)
                .build());

        hand.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "match_rendered"), current.matchRenderedItem)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "match_rendered.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().matchRenderedItem = v)
                .build());

        hand.addEntry(eb.startEnumSelector(Component.translatable(KEY + "rgb_id_mode"),
                        LumenConfig.IdColorMode.class, current.rgbIdMode)
                .setDefaultValue(LumenConfig.IdColorMode.AUTO)
                .setEnumNameProvider(mode -> Component.translatable(KEY + "rgb_id_mode." + mode.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "rgb_id_mode.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().rgbIdMode = v)
                .build());

        // ---------------------------------------------------------------- Placed blocks tab
        ConfigCategory placed = builder.getOrCreateCategory(Component.translatable(KEY + "category.placed"));
        placed.addEntry(eb.startTextDescription(Component.translatable(KEY + "placed.help")).build());

        placed.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "placed_lights"), current.placedLights)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "placed_lights.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().placedLights = v)
                .build());

        placed.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "placed_recolor_vanilla"), current.placedRecolorVanilla)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "placed_recolor_vanilla.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().placedRecolorVanilla = v)
                .build());

        placed.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "placed_animate"), current.placedFlicker)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "placed_animate.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().placedFlicker = v)
                .build());

        placed.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "placed_unknown"), current.placedUnknownLights)
                .setDefaultValue(true)
                .setTooltip(Component.translatable(KEY + "placed_unknown.tooltip"))
                .setSaveConsumer(v -> LumenConfig.get().placedUnknownLights = v)
                .build());

        Screen screen = builder.build();
        // Pick the starting tab. (Cloth's setFallbackCategory does NOT work here: it compares tab names as plain text,
        // and our tab names are translated, so it never matches. The tab index is a public field, so set it directly.)
        if (tab >= 2 && tab <= 5 && screen instanceof AbstractConfigScreen tabs) {
            tabs.selectedCategoryIndex = tab - 1;
        }
        return screen;
    }

    /** One group switch. Only shown while the mode above is "Use the groups" (it does nothing in the others). */
    private static void addGroup(ConfigEntryBuilder eb, ConfigCategory cat,
                                 AbstractConfigListEntry<LumenConfig.FlickerPreset> preset, String key, boolean value,
                                 boolean def, java.util.function.Consumer<Boolean> save) {
        cat.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "anim.group." + key), value)
                .setDefaultValue(def)
                .setTooltip(Component.translatable(KEY + "anim.group." + key + ".tooltip"))
                .setYesNoTextSupplier(v -> Component.translatable(KEY + (v ? "anim.yes" : "anim.no")))
                .setDisplayRequirement(() -> preset.getValue() == LumenConfig.FlickerPreset.GROUPS)
                .setSaveConsumer(save)
                .build());
    }

    /** The Animations-tab section of one item; settings that do not apply to the chosen animation are hidden. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static AbstractConfigListEntry buildAnimation(ConfigEntryBuilder eb, AnimRow row) {
        LumenConfig.Entry d = row.data;
        row.type = eb.startEnumSelector(Component.translatable(KEY + "anim.type"), Animation.Type.class,
                        Animation.parse(Animation.Type.class, d.animationType, Animation.Type.FLICKER))
                .setDefaultValue(Animation.Type.FLICKER)
                .setEnumNameProvider(v -> Component.translatable(KEY + "anim.type." + v.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "anim.type.tooltip"))
                .setSaveConsumer(v -> { })
                .build();
        AbstractConfigListEntry<Animation.Type> type = row.type;
        me.shedaniel.clothconfig2.api.Requirement flicker = () -> type.getValue() == Animation.Type.FLICKER;
        me.shedaniel.clothconfig2.api.Requirement wave = () -> type.getValue() != Animation.Type.FLICKER;

        row.speed = eb.startIntSlider(Component.translatable(KEY + "anim.speed"), d.flickerSpeed, 1, 20)
                .setDefaultValue(6)
                .setTooltip(Component.translatable(KEY + "anim.speed.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.speed.value", v))
                .setDisplayRequirement(flicker)
                .setSaveConsumer(v -> { })
                .build();
        row.strength = eb.startIntSlider(Component.translatable(KEY + "anim.strength"), d.flickerStrength, 5, 100)
                .setDefaultValue(35)
                .setTooltip(Component.translatable(KEY + "anim.strength.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.percent.value", v))
                .setDisplayRequirement(flicker)
                .setSaveConsumer(v -> { })
                .build();

        row.tempo = eb.startEnumSelector(Component.translatable(KEY + "anim.tempo"), Animation.Tempo.class,
                        Animation.parse(Animation.Tempo.class, d.tempo, Animation.Tempo.SONG_BPM))
                .setDefaultValue(Animation.Tempo.SONG_BPM)
                .setEnumNameProvider(v -> Component.translatable(KEY + "anim.tempo." + v.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "anim.tempo.tooltip"))
                .setDisplayRequirement(wave)
                .setSaveConsumer(v -> { })
                .build();
        AbstractConfigListEntry<Animation.Tempo> tempo = row.tempo;

        row.beats = eb.startEnumSelector(Component.translatable(KEY + "anim.beats"), Animation.Beats.class,
                        Animation.Beats.nearest(d.beatsPerCycle))
                .setDefaultValue(Animation.Beats.ONE)
                .setEnumNameProvider(v -> Component.translatable(KEY + "anim.beats." + v.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "anim.beats.tooltip"))
                .setDisplayRequirement(() -> wave.check() && tempo.getValue() == Animation.Tempo.SONG_BPM)
                .setSaveConsumer(v -> { })
                .build();
        row.tenths = eb.startIntSlider(Component.translatable(KEY + "anim.seconds"),
                        Math.round(Math.max(0.2f, Math.min(10f, d.cycleSeconds)) * 10f), 2, 100)
                .setDefaultValue(20)
                .setTooltip(Component.translatable(KEY + "anim.seconds.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.seconds.value", String.format(Locale.ROOT, "%.1f", v / 10f)))
                .setDisplayRequirement(() -> wave.check() && tempo.getValue() == Animation.Tempo.SECONDS)
                .setSaveConsumer(v -> { })
                .build();

        row.shape = eb.startEnumSelector(Component.translatable(KEY + "anim.shape"), Animation.Shape.class,
                        Animation.parse(Animation.Shape.class, d.waveShape, Animation.Shape.SINE))
                .setDefaultValue(Animation.Shape.SINE)
                .setEnumNameProvider(v -> Component.translatable(KEY + "anim.shape." + v.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "anim.shape.tooltip"))
                .setDisplayRequirement(() -> type.getValue() == Animation.Type.WAVE)
                .setSaveConsumer(v -> { })
                .build();
        AbstractConfigListEntry<Animation.Shape> shape = row.shape;
        me.shedaniel.clothconfig2.api.Requirement custom =
                () -> type.getValue() == Animation.Type.WAVE && shape.getValue() == Animation.Shape.CUSTOM;

        row.rise = percent(eb, "anim.rise", d.rise, 50, custom);
        row.hold = percent(eb, "anim.hold", d.hold, 0, custom);
        row.fall = percent(eb, "anim.fall", d.fall, 50, custom);
        row.curve = eb.startEnumSelector(Component.translatable(KEY + "anim.curve"), Animation.Curve.class,
                        Animation.parse(Animation.Curve.class, d.curve, Animation.Curve.SMOOTH))
                .setDefaultValue(Animation.Curve.SMOOTH)
                .setEnumNameProvider(v -> Component.translatable(KEY + "anim.curve." + v.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "anim.curve.tooltip"))
                .setDisplayRequirement(custom)
                .setSaveConsumer(v -> { })
                .build();
        row.depth = percent(eb, "anim.depth", d.depth, 60, wave);
        me.shedaniel.clothconfig2.api.Requirement heart = () -> type.getValue() == Animation.Type.HEARTBEAT;
        row.beatAt = eb.startIntSlider(Component.translatable(KEY + "anim.beat_at"),
                        Math.max(8, Math.min(50, d.secondBeatAt)), 8, 50)
                .setDefaultValue(Animation.HEARTBEAT_GAP)
                .setTooltip(Component.translatable(KEY + "anim.beat_at.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.beat_at.value", v))
                .setDisplayRequirement(heart)
                .setSaveConsumer(v -> { })
                .build();
        row.beatStrength = eb.startIntSlider(Component.translatable(KEY + "anim.beat_strength"),
                        Math.max(20, Math.min(100, d.secondBeatStrength)), 20, 100)
                .setDefaultValue(Animation.HEARTBEAT_SECOND)
                .setTooltip(Component.translatable(KEY + "anim.beat_strength.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.percent.value", v))
                .setDisplayRequirement(heart)
                .setSaveConsumer(v -> { })
                .build();

        List<AbstractConfigListEntry> inner = new ArrayList<>(List.of(row.type, row.speed, row.strength, row.tempo,
                row.beats, row.tenths, row.shape, row.rise, row.hold, row.fall, row.curve, row.depth, row.beatAt,
                row.beatStrength));
        Component title = Component.translatable(KEY + "anim.item.title", d.id,
                Component.translatable(KEY + "anim.type." + row.type.getValue().name().toLowerCase(Locale.ROOT)));
        return section(eb, title, d.id, inner, Component.translatable(KEY + "anim.item.tooltip", d.id));
    }

    /**
     * A collapsible section for one item. Cloth's Search box filters sections by their title AND their contents, so
     * every widget inside also gets the item's id as search words; then searching "torch" shows the whole section.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static AbstractConfigListEntry section(ConfigEntryBuilder eb, Component title, String itemId,
                                                   List<AbstractConfigListEntry> inner, Component tooltip) {
        List<String> words = searchWords(itemId);
        for (AbstractConfigListEntry e : inner) {
            e.appendSearchTags(words);
        }
        AbstractConfigListEntry section = eb.startSubCategory(title, inner).setTooltip(tooltip).build();
        section.appendSearchTags(words);
        return section;
    }

    /** "examplemod:blue_torch" -> examplemod:blue_torch, examplemod, blue_torch, blue, torch */
    static List<String> searchWords(String itemId) {
        List<String> words = new ArrayList<>();
        String id = itemId == null ? "" : itemId.trim();
        if (id.isEmpty()) {
            return words;
        }
        words.add(id);
        for (String part : id.split("[:/]")) {
            if (!part.isEmpty() && !words.contains(part)) {
                words.add(part);
            }
            for (String piece : part.split("_")) {
                if (!piece.isEmpty() && !words.contains(piece)) {
                    words.add(piece);
                }
            }
        }
        return words;
    }

    private static AbstractConfigListEntry<Integer> percent(ConfigEntryBuilder eb, String key, int value, int def,
                                                            me.shedaniel.clothconfig2.api.Requirement show) {
        return eb.startIntSlider(Component.translatable(KEY + key), Math.max(0, Math.min(100, value)), 0, 100)
                .setDefaultValue(def)
                .setTooltip(Component.translatable(KEY + key + ".tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "anim.percent.value", v))
                .setDisplayRequirement(show)
                .setSaveConsumer(v -> { })
                .build();
    }

    private static void buildWidgets(ConfigEntryBuilder eb, Row row) {
        LumenConfig.Entry d = row.data;

        int rgb = Colors.parseHex(d.color);
        boolean hasColor = rgb >= 0 && d.useColor;
        float[] hsv = rgb >= 0 ? Colors.rgbToHsv(rgb) : new float[] {30f / 360f, 1f, 1f};
        row.originalHue = Math.round(hsv[0] * 360f);
        row.originalSaturation = Math.round(hsv[1] * 100f);

        row.id = eb.startStrField(Component.translatable(KEY + "item.id"), d.id)
                .setDefaultValue("")
                .setTooltip(Component.translatable(KEY + "item.id.tooltip"))
                .setErrorSupplier(s -> LightMatcher.validateId(s).<Component>map(Component::translatable))
                .build();

        row.level = eb.startIntSlider(Component.translatable(KEY + "item.intensity"), d.level, 0, 15)
                .setDefaultValue(14)
                .setTooltip(Component.translatable(KEY + "item.intensity.tooltip"))
                .setTextGetter(v -> v == 0
                        ? Component.translatable(KEY + "item.intensity.off")
                        : Component.translatable(KEY + "item.intensity.value", v))
                .build();

        row.useColor = eb.startBooleanToggle(Component.translatable(KEY + "item.use_color"), hasColor)
                .setDefaultValue(false)
                .setTooltip(Component.translatable(KEY + "item.use_color.tooltip"))
                .build();

        // The hue label is drawn in the hue's own colour (a mini preview); the box below shows hue + saturation + intensity.
        row.hue = eb.startIntSlider(Component.translatable(KEY + "item.hue"), row.originalHue, 0, 360)
                .setDefaultValue(30)
                .setTooltip(Component.translatable(KEY + "item.hue.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "item.hue.value", v)
                        .withStyle(Style.EMPTY.withColor(Colors.hsvToRgb(v / 360f, 1f, 1f))))
                .build();

        row.saturation = eb.startIntSlider(Component.translatable(KEY + "item.saturation"), row.originalSaturation, 0, 100)
                .setDefaultValue(100)
                .setTooltip(Component.translatable(KEY + "item.saturation.tooltip"))
                .setTextGetter(v -> Component.translatable(KEY + "item.saturation.value", v))
                .build();

        row.preview = new ColorPreviewEntry(Component.translatable(KEY + "item.preview"), row::previewRgb, row::previewCaption);

        row.animation = eb.startEnumSelector(Component.translatable(KEY + "item.animation"),
                        LumenConfig.AnimationMode.class, d.animationMode())
                .setDefaultValue(LumenConfig.AnimationMode.AUTO)
                .setEnumNameProvider(mode -> Component.translatable(KEY + "item.animation." + mode.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "item.animation.tooltip"))
                .build();

        row.lightsUp = eb.startEnumSelector(Component.translatable(KEY + "item.lights_up"),
                        LumenConfig.SwitchMode.class, d.switchMode())
                .setDefaultValue(LumenConfig.SwitchMode.WHEN_ON)
                .setEnumNameProvider(mode -> Component.translatable(KEY + "item.lights_up." + mode.name().toLowerCase(Locale.ROOT)))
                .setTooltip(Component.translatable(KEY + "item.lights_up.tooltip"))
                .build();

        row.pretend = eb.startStringDropdownMenu(Component.translatable(KEY + "item.pretend"), d.pretendToBe)
                .setSelections(LightPalette.ids())
                .setDefaultValue("")
                .setSuggestionMode(true)
                .setTooltip(Component.translatable(KEY + "item.pretend.tooltip"))
                .build();
    }
}
