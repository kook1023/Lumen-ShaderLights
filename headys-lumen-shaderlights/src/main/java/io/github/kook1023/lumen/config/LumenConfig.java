package io.github.kook1023.lumen.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import io.github.kook1023.lumen.LumenShaderLights;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The settings stored in config/headys_lumen.json. */
public final class LumenConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("headys_lumen.json");
    private static volatile LumenConfig current = new LumenConfig();

    /** One configured item (or wildcard) with its light settings. */
    public static final class Entry {
        /** "modid:item", a wildcard like "modid:*_lamp", or a bare "item" matching any namespace. */
        public String id = "";
        /** Intensity: held light level 0-15 (0 = leave this item alone). Raises light, never lowers it. */
        public int level = 14;
        /** Light colour as "#RRGGBB", or "" to leave the colour to the shader pack. */
        public String color = "";
        /** false = let the pack decide the colour, but keep {@link #color} so switching back restores it. */
        public boolean useColor = true;
        /** Item the shader should think this is (e.g. "minecraft:sea_lantern"), or "" for automatic. */
        public String pretendToBe = "";
        /**
         * "auto" (the Animations tab decides, by group), "on" (always) or "off" (a steady light).
         * HOW it animates is set per item in the Animations tab (the fields below).
         */
        public String animation = null;
        /** Before 1.6.0: "follow" / "on" / "off" (or true/false). Read once into {@link #animation}, then dropped. */
        public String flicker = null;

        /**
         * For blocks that switch on and off (lamps, furnaces, candles, ...): "when_on" (default), "when_off" or
         * "always". See {@link SwitchMode}.
         */
        public String lightsUp = "when_on";

        public SwitchMode switchMode() {
            return Animation.parse(SwitchMode.class, lightsUp, SwitchMode.WHEN_ON);
        }

        // ---- Animations tab, per item
        /** "flicker", "pulse", "heartbeat", "breathe" or "wave" (see {@link Animation.Type}). */
        public String animationType = "flicker";
        /** Flicker speed 1-20 (roughly changes per second). */
        public int flickerSpeed = 6;
        /** How much the flicker dims, in percent of the intensity (5-100). */
        public int flickerStrength = 35;
        /** "song_bpm" (one cycle = some beats of the song tempo, synced) or "seconds" (each light on its own). */
        public String tempo = "song_bpm";
        /** Beats per cycle with tempo "song_bpm": 0.25, 0.5, 1, 2, 4 or 8. */
        public float beatsPerCycle = 1f;
        /** Seconds per cycle with tempo "seconds": 0.2 - 10. */
        public float cycleSeconds = 2f;
        /** Type "wave": "sine", "triangle", "saw_up", "saw_down", "square" or "custom". */
        public String waveShape = "sine";
        /** Shape "custom": rise (ease in), hold (time at full) and fall (ease out), in percent of one cycle. */
        public int rise = 50;
        public int hold = 0;
        public int fall = 50;
        /** Shape "custom": "smooth", "linear" or "punchy". */
        public String curve = "smooth";
        /** How far the wave dims, in percent of the intensity: 0 = steady, 100 = fully dark at the bottom. */
        public int depth = 60;
        /** Heartbeat: where the second beat starts (8-50 % of the cycle) and how strong it is (20-100 %). */
        public int secondBeatAt = Animation.HEARTBEAT_GAP;
        public int secondBeatStrength = Animation.HEARTBEAT_SECOND;

        public AnimationMode animationMode() {
            return AnimationMode.parse(animation != null ? animation : flicker);
        }

        /** Copies the Animations-tab settings (not the on/auto/off switch) from {@code o}. */
        public void copyAnimationFrom(Entry o) {
            animationType = o.animationType;
            flickerSpeed = o.flickerSpeed;
            flickerStrength = o.flickerStrength;
            tempo = o.tempo;
            beatsPerCycle = o.beatsPerCycle;
            cycleSeconds = o.cycleSeconds;
            waveShape = o.waveShape;
            rise = o.rise;
            hold = o.hold;
            fall = o.fall;
            curve = o.curve;
            depth = o.depth;
            secondBeatAt = o.secondBeatAt;
            secondBeatStrength = o.secondBeatStrength;
        }

        public Entry() {
        }
    }

    /** Master switch. */
    public boolean enabled = true;
    /** Auto-detect non-vanilla items whose id path ends in "torch" (covers "_torch" too). */
    public boolean matchTorchSuffix = true;
    /** Light level (1-15) for auto-detected items. */
    public int defaultLightLevel = 14;
    /** Report matched items to the shader as minecraft:torch (if nothing better applies). */
    public boolean spoofTorchItemId = true;
    /** Send the entry's colour to the shader (Iris' heldBlockLightColor uniform). */
    public boolean sendLightColor = true;
    /** For packs without colour support: pose as the pack-known item whose colour is closest. */
    public boolean pickNearestColorItem = true;
    /**
     * Also change how your items are DRAWN (Iris' currentRenderedItemId), for packs that light the hand from the
     * rendered item itself, such as current Rethinking Voxels releases.
     */
    public boolean matchRenderedItem = true;
    /** Placed blocks: give placed modded lights the id of the vanilla light they pose as. */
    public boolean placedLights = true;
    /** Placed blocks: also change placed VANILLA blocks that your list recolours (e.g. a pink minecraft:torch). */
    public boolean placedRecolorVanilla = true;
    /** Placed blocks: lights that animate also animate when placed (packs with the light table: the PhotonFork). */
    public boolean placedFlicker = true;
    /**
     * Placed blocks: modded lights the shader pack does not know get a warm white light at their own brightness (packs
     * with the light table: the PhotonFork). Without it they are dark there, because colored lights replace the
     * vanilla light map.
     */
    public boolean placedUnknownLights = true;

    // ---- Animations tab (the JSON names still say "flicker" so files from before 1.6.0 keep working)
    /** Song tempo for every light whose tempo is "song_bpm" (40-240). */
    public int bpm = 120;
    /** Which lights animate when their Animation is "Auto" (or they are not in your list). */
    public FlickerPreset flickerPreset = FlickerPreset.IMMERSION;
    /** Flicker speed (1-20) and strength (5-100 %) for lights NOT in your list that animate because of their group. */
    public int defaultFlickerSpeed = 6;
    public int defaultFlickerStrength = 35;
    public boolean flickerTorches = true;
    public boolean flickerLanterns = true;
    public boolean flickerFire = true;
    public boolean flickerRedstone = false;
    public boolean flickerSea = false;
    public boolean flickerNether = true;
    public boolean flickerFroglights = true;
    public boolean flickerCave = true;
    public boolean flickerEnd = true;
    /** The soft glow steady-looking lights get on Auto (sea lantern, glowstone, redstone lamps, ...): a sine wave. */
    public int defaultGlowDepth = 30;
    public float defaultGlowSeconds = 4f;
    /** How to treat packs that read the item id as a colour (Rethinking Voxels). */
    public IdColorMode rgbIdMode = IdColorMode.AUTO;
    /** Your own items. */
    public List<Entry> items = new ArrayList<>();

    /**
     * Rethinking Voxels reads the held item id as a 12-bit colour (4 bits each for red, green, blue).
     * AUTO detects that by looking at the ids the pack gives to well-known items (torch = orange, ...).
     */
    public enum IdColorMode { AUTO, ON, OFF }

    /**
     * When a placed block that switches on and off gives light: WHEN_ON (switched off it stays dark), WHEN_OFF (only
     * while switched off) or ALWAYS (both). Blocks that do not switch always give light.
     */
    public enum SwitchMode { WHEN_ON, WHEN_OFF, ALWAYS }

    /** A row's Animation switch: AUTO = its group decides (Animations tab), ON = always, OFF = steady. */
    public enum AnimationMode {
        AUTO, ON, OFF;

        static AnimationMode parse(String s) {
            String v = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
            return switch (v) {
                case "on", "true" -> ON;
                case "off" -> OFF;
                default -> AUTO; // also "follow" from before 1.6.0
            };
        }
    }

    /** Which lights animate on "Auto": GROUPS = the group switches decide; IMMERSION = a hand-picked set; ALL = every light. */
    public enum FlickerPreset { GROUPS, IMMERSION, ALL }

    public static LumenConfig get() {
        return current;
    }

    /** Reads the file (creating it with defaults if missing) and activates it. */
    public static synchronized void load() {
        LumenConfig loaded = null;
        if (Files.exists(FILE)) {
            try (Reader reader = Files.newBufferedReader(FILE)) {
                loaded = GSON.fromJson(reader, LumenConfig.class);
            } catch (IOException | JsonParseException e) {
                // Do not overwrite a file the user may be halfway through editing.
                LumenShaderLights.LOGGER.warn("Could not read {} - keeping the previous settings: {}",
                        FILE.getFileName(), e.toString());
                return;
            }
        }
        boolean writeDefaults = loaded == null;
        if (loaded == null) {
            loaded = new LumenConfig();
        }
        loaded.sanitize();
        current = loaded;
        LightMatcher.rebuild(loaded);
        notifyChanged();
        if (writeDefaults) {
            save();
        }
    }

    public static synchronized void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(FILE)) {
                GSON.toJson(current, writer);
            }
        } catch (IOException e) {
            LumenShaderLights.LOGGER.warn("Could not write {}: {}", FILE.getFileName(), e.toString());
        }
    }

    /** Call after changing fields: cleans values, writes the file and updates the live rules at once. */
    public static synchronized void applyAndSave() {
        current.sanitize();
        save();
        LightMatcher.rebuild(current);
        notifyChanged();
    }

    private static final java.util.List<Runnable> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Runs after every load or save (used to update placed lights). */
    public static void onChange(Runnable listener) {
        LISTENERS.add(listener);
    }

    private static void notifyChanged() {
        for (Runnable r : LISTENERS) {
            r.run();
        }
    }

    /** @return false if that item id was already listed. */
    public static synchronized boolean addItem(String id) {
        String clean = id.trim().toLowerCase(Locale.ROOT);
        for (Entry existing : current.items) {
            if (existing.id.equals(clean)) {
                return false;
            }
        }
        Entry entry = new Entry();
        entry.id = clean;
        entry.level = current.defaultLightLevel;
        current.items.add(entry);
        applyAndSave();
        return true;
    }

    /** @return false if no entry has exactly that id (wildcard entries are never removed this way). */
    public static synchronized boolean removeItem(String id) {
        String clean = id.trim().toLowerCase(Locale.ROOT);
        boolean removed = current.items.removeIf(e -> e.id.equals(clean));
        if (removed) {
            applyAndSave();
        }
        return removed;
    }

    private static String text(String s) {
        return s == null ? "" : s.trim();
    }

    private void sanitize() {
        defaultLightLevel = Math.max(1, Math.min(15, defaultLightLevel));
        if (rgbIdMode == null) {
            rgbIdMode = IdColorMode.AUTO;
        }
        if (flickerPreset == null) {
            flickerPreset = FlickerPreset.IMMERSION;
        }
        bpm = Math.max(40, Math.min(240, bpm));
        defaultFlickerSpeed = Math.max(1, Math.min(20, defaultFlickerSpeed));
        defaultGlowDepth = Math.max(0, Math.min(100, defaultGlowDepth));
        defaultGlowSeconds = Math.round(Math.max(0.2f, Math.min(10f, defaultGlowSeconds)) * 10f) / 10f;
        defaultFlickerStrength = Math.max(5, Math.min(100, defaultFlickerStrength));
        List<Entry> clean = new ArrayList<>();
        if (items != null) {
            for (Entry e : items) {
                if (e == null || text(e.id).isEmpty()) {
                    continue;
                }
                e.id = text(e.id).toLowerCase(Locale.ROOT);
                e.level = Math.max(0, Math.min(15, e.level));
                int rgb = Colors.parseHex(e.color);
                e.color = rgb < 0 ? "" : Colors.toHex(rgb);
                e.pretendToBe = text(e.pretendToBe).toLowerCase(Locale.ROOT);
                // Files from before 1.6.0 kept the switch in "flicker"
                e.animation = Animation.name(e.animationMode());
                e.flicker = null;
                e.animationType = Animation.name(Animation.parse(Animation.Type.class, e.animationType, Animation.Type.FLICKER));
                e.flickerSpeed = Math.max(1, Math.min(20, e.flickerSpeed));
                e.flickerStrength = Math.max(5, Math.min(100, e.flickerStrength));
                e.tempo = Animation.name(Animation.parse(Animation.Tempo.class, e.tempo, Animation.Tempo.SONG_BPM));
                e.beatsPerCycle = Animation.Beats.nearest(e.beatsPerCycle).value;
                e.cycleSeconds = Math.round(Math.max(0.2f, Math.min(10f, e.cycleSeconds)) * 10f) / 10f;
                e.waveShape = Animation.name(Animation.parse(Animation.Shape.class, e.waveShape, Animation.Shape.SINE));
                e.rise = Math.max(0, Math.min(100, e.rise));
                e.hold = Math.max(0, Math.min(100, e.hold));
                e.fall = Math.max(0, Math.min(100, e.fall));
                e.curve = Animation.name(Animation.parse(Animation.Curve.class, e.curve, Animation.Curve.SMOOTH));
                e.depth = Math.max(0, Math.min(100, e.depth));
                e.lightsUp = Animation.name(e.switchMode());
                e.secondBeatAt = Math.max(8, Math.min(50, e.secondBeatAt));
                e.secondBeatStrength = Math.max(20, Math.min(100, e.secondBeatStrength));
                clean.add(e);
            }
        }
        items = clean;
    }
}
