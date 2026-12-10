package io.github.kook1023.lumen.iris;

import io.github.kook1023.lumen.LumenShaderLights;
import io.github.kook1023.lumen.config.Animation;
import io.github.kook1023.lumen.config.FlickerGroups;
import io.github.kook1023.lumen.config.LightMatcher;
import io.github.kook1023.lumen.config.LightMatcher.Match;
import io.github.kook1023.lumen.config.LightPalette;
import io.github.kook1023.lumen.config.LumenConfig;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Placed lights: makes the shader pack treat a placed modded torch / lantern as the vanilla light it poses as.
 *
 * Shader packs recognise a placed block by the id Iris gives it from the pack's block.properties, written into the
 * chunk mesh. A modded torch is not in that file, so it gets -1: no coloured light, and some packs (Kappa, KappaPT)
 * treat it as a solid cube that casts a full block of shadow.
 *
 * When Iris loads a pack it hands its block id map to {@code WorldRenderingSettings.setBlockStateIds}. The mixin
 * {@code PlacedLightsMixin} passes that map through {@link #augment}, which returns a copy with your blocks added,
 * each under the id of the vanilla block it poses as. The same rules as held items decide what that is: your list
 * ("Pretend to be", else the closest colour), then auto-detect (soul torch, lantern, ...). Matching goes through the
 * block's ITEM, so a wall torch follows the entry of the torch item that places it.
 *
 * When you change settings, {@link #refresh} builds a fresh copy from the pack's original map and reloads the world
 * renderer (like F3+A), so blocks that are already placed update too.
 */
public final class PlacedLights {
    private static final ResourceLocation LAVA = ResourceLocation.tryParse("minecraft:lava");
    private static final ResourceLocation LAVA_BUCKET = ResourceLocation.tryParse("minecraft:lava_bucket");
    private static final ResourceLocation LAVA_CAULDRON = ResourceLocation.tryParse("minecraft:lava_cauldron");

    /** Vanilla standing torches and the wall block they place on a wall. */
    private static final Map<String, String> WALL_SIBLINGS = Map.of(
            "minecraft:torch", "minecraft:wall_torch",
            "minecraft:soul_torch", "minecraft:soul_wall_torch",
            "minecraft:redstone_torch", "minecraft:redstone_wall_torch");

    private static volatile Object2IntMap<BlockState> original;   // the pack's own map, as Iris gave it
    private static volatile Object2IntMap<BlockState> lastAugmented;
    private static volatile int lastAdded;
    private static volatile int lastCoded;
    private static volatile int lastAnimated;
    private static volatile int lastUnknown;
    private static volatile List<String> lastPoses = List.of();
    private static volatile String failure;

    private PlacedLights() {
    }

    // ------------------------------------------------------------------------------------------- the main step

    /** Called by the mixin with the map Iris is about to store. Returns the map Iris should store instead. */
    public static Object2IntMap<BlockState> augment(Object2IntMap<BlockState> incoming) {
        if (incoming == null || incoming == lastAugmented) {
            return incoming; // nothing loaded, or our own map coming back through refresh()
        }
        original = incoming;
        try {
            Object2IntMap<BlockState> out = build(incoming);
            lastAugmented = out;
            return out;
        } catch (RuntimeException | LinkageError e) {
            failure = e.toString();
            LumenShaderLights.LOGGER.error("Placed lights: could not add blocks to the shader's block ids", e);
            return incoming;
        }
    }

    /**
     * Re-applies after a settings change and rebuilds the world's meshes, but only if the result changed (a rebuild
     * is a short hitch, like F3+A). Call on the render thread.
     */
    public static void refresh() {
        Object2IntMap<BlockState> base = original;
        if (base == null) {
            return; // no shader pack loaded
        }
        try {
            Object settings = settingsInstance();
            if (settings == null) {
                return;
            }
            Object2IntMap<BlockState> out = build(base);
            if (out.equals(lastAugmented)) {
                return; // nothing that placed blocks use has changed
            }
            lastAugmented = out;
            Method set = settings.getClass().getMethod("setBlockStateIds", Object2IntMap.class);
            set.invoke(settings, out);
            Minecraft mc = Minecraft.getInstance();
            if (mc.levelRenderer != null && mc.level != null) {
                mc.levelRenderer.allChanged(); // like F3+A: placed blocks pick up the new ids
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            failure = e.toString();
            LumenShaderLights.LOGGER.error("Placed lights: could not refresh", e);
        }
    }

    // --------------------------------------------------------------------------------------- building the copy

    static Object2IntMap<BlockState> build(Object2IntMap<BlockState> pack) {
        Object2IntOpenHashMap<BlockState> out = new Object2IntOpenHashMap<>(pack);
        out.defaultReturnValue(pack.defaultReturnValue());
        LumenConfig cfg = LumenConfig.get();
        int added = 0;
        codedCount = 0;
        animCount = 0;
        unknownCount = 0;
        poses = new ArrayList<>();
        if (cfg.enabled && cfg.placedLights) {
            List<Ref> refs = knownRefs(pack);
            boolean table = PackScanner.packUnderstandsColorIds();
            LightTable.clear();
            for (Block block : BuiltInRegistries.BLOCK) {
                added += addBlock(block, pack, out, refs, cfg, table);
            }
            LightTable.upload();
        }
        lastAdded = added;
        lastCoded = codedCount;
        lastAnimated = animCount;
        lastUnknown = unknownCount;
        lastPoses = List.copyOf(poses);
        LumenShaderLights.LOGGER.info("Placed lights: {} block states given a light id", added);
        return out;
    }

    private record Ref(Block block, int rgb) {
    }

    /**
     * Reference lights whose block the pack has an id for (for "closest colour"). Only blocks that actually glow as
     * placed: a redstone lamp, respawn anchor or glow berries are dark in their default state, and packs that give
     * such a state an id (Rethinking Voxels) would make your torch dark too.
     */
    private static List<Ref> knownRefs(Object2IntMap<BlockState> pack) {
        List<Ref> refs = new ArrayList<>();
        for (LightPalette.Ref r : LightPalette.REFS) {
            Block b = vanillaBlock(r.location());
            if (b != null && b.defaultBlockState().getLightEmission() > 0
                    && pack.getOrDefault(b.defaultBlockState(), -1) >= 0) {
                refs.add(new Ref(b, r.rgb()));
            }
        }
        return refs;
    }

    private static int codedCount;
    private static int animCount;
    private static List<String> poses = new ArrayList<>();

    /** One block, then its on/off setting ("Gives light" in Light items). */
    private static int addBlock(Block block, Object2IntMap<BlockState> pack, Object2IntMap<BlockState> out,
                                List<Ref> refs, LumenConfig cfg, boolean table) {
        currentEntry = null;
        int added = addStates(block, pack, out, refs, cfg, table);
        return added + applySwitch(block, pack, out, currentEntry);
    }

    /** The list entry addStates found for the block it is handling (for applySwitch). */
    private static LumenConfig.Entry currentEntry;

    private static int addStates(Block block, Object2IntMap<BlockState> pack, Object2IntMap<BlockState> out,
                                 List<Ref> refs, LumenConfig cfg, boolean table) {
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(block);
        boolean vanilla = "minecraft".equals(blockId.getNamespace());
        Item item = block.asItem();
        ItemStack stack = item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
        // A potted plant (minecraft:potted_torchflower) follows the plant's own entry (minecraft:torchflower)
        ResourceLocation groupId = blockId;
        boolean potted = false;
        if (stack.isEmpty() && blockId.getPath().startsWith("potted_")) {
            ResourceLocation plant = ResourceLocation.tryParse(blockId.getNamespace() + ":" + blockId.getPath().substring(7));
            if (plant != null && BuiltInRegistries.ITEM.containsKey(plant)) {
                item = BuiltInRegistries.ITEM.get(plant);
                stack = new ItemStack(item);
                groupId = plant;
                potted = true;
            }
        }
        // A wall-mounted block without an item of its own (mod:blue_wall_torch) follows its standing sibling
        // (mod:blue_torch): same entry, same group
        if (stack.isEmpty() && blockId.getPath().contains("wall_")) {
            ResourceLocation standing = ResourceLocation.tryParse(
                    blockId.getNamespace() + ":" + blockId.getPath().replace("wall_", ""));
            if (standing != null && BuiltInRegistries.ITEM.containsKey(standing)) {
                item = BuiltInRegistries.ITEM.get(standing);
                stack = new ItemStack(item);
                groupId = standing;
            }
        }
        // A block with no item (lava, fire, portals) is matched by its own block id in your list, e.g. minecraft:lava
        boolean noItem = stack.isEmpty();
        ResourceLocation matchId = blockId;
        if (LAVA_CAULDRON.equals(blockId) && LightMatcher.entryForBlock(blockId) == null) {
            noItem = true; // matched like lava itself, by block id
            // A lava cauldron is lava: it follows your entry for minecraft:lava (or minecraft:lava_bucket), unless
            // you list minecraft:lava_cauldron itself
            groupId = LAVA;
            matchId = LightMatcher.entryForBlock(LAVA) != null ? LAVA
                    : LightMatcher.entryForBlock(LAVA_BUCKET) != null ? LAVA_BUCKET : blockId;
        }
        Match m = noItem ? LightMatcher.matchForBlock(matchId) : LightMatcher.matchFor(stack);
        LumenConfig.Entry entry = noItem ? LightMatcher.entryForBlock(matchId) : LightMatcher.entryFor(stack);
        currentEntry = entry;
        // Animation needs a pack that reads the light table (the PhotonFork); it is sorted by the BLOCK's id, so lava,
        // fire and wall torches count too
        Animation.Spec anim = table && cfg.placedFlicker
                ? FlickerGroups.resolve(cfg, groupId, entry, m.pretendTo())
                : null;

        // 1) your lights (list or auto-detect): pose as a vanilla light. Blocks with no item (lava, fire) keep
        //    what they are, so they only change in packs with the light table (a fluid posing as a torch would
        //    look wrong)
        if (m.level() > 0 && (table || !noItem)) {
            boolean override = m.exact() && (m.color() != null || m.pretendTo() != null);
            boolean packKnows = pack.getOrDefault(block.defaultBlockState(), -1) >= 0;
            boolean keepOwn = (vanilla && !(override && cfg.placedRecolorVanilla)) || (packKnows && !override);
            if (!keepOwn) {
                // With the light table your colour is exact, so the block only needs a fitting SHAPE to pose as:
                // itself if the pack knows it, else a torch. Without it, the closest colour picks the light.
                Block target = noItem ? block
                        : table && m.color() != null && m.pretendTo() == null
                        ? (packKnows ? block : vanillaBlock(ResourceLocation.tryParse("minecraft:torch")))
                        : targetFor(m, refs);
                if (target != null) {
                    return poseAs(block, potted ? null : item, target, blockId, pack, out, m, table, anim);
                }
            }
        }
        // 2) a modded light the pack does not know at all would be dark in packs with colored lights (stock Photon
        //    lights it through the vanilla light map). Through the light table it gets a warm white light at its own
        //    brightness, like a torch, only in the states where it glows.
        if (table && !vanilla && cfg.placedUnknownLights && m.level() <= 0 && unknownLight(block, pack)) {
            Block torch = vanillaBlock(ResourceLocation.tryParse("minecraft:torch"));
            int level = 0;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                level = Math.max(level, state.getLightEmission());
            }
            if (torch != null) {
                Match generic = new Match(level, new Vector3f(UNKNOWN_LIGHT), null, false, anim);
                unknownCount++;
                return poseAs(block, null, torch, blockId, pack, out, generic, true, anim);
            }
        }
        // 3) any other light that should animate keeps the pack's own id, wrapped in a table row
        return anim == null ? 0 : animateOwn(block, pack, out, anim);
    }

    /**
     * "Gives light" in Light items, for blocks that switch on and off (lamps, furnaces, candles, campfires, redstone
     * torches, modded lamps): When on (the default: switched off it stays dark), When off (only switched off), or
     * Always. Runs after the block was handled: each state that should (not) give light borrows the id of its twin,
     * the same state switched the other way.
     */
    private static int applySwitch(Block block, Object2IntMap<BlockState> pack, Object2IntMap<BlockState> out,
                                   LumenConfig.Entry entry) {
        LumenConfig.SwitchMode mode = entry == null ? LumenConfig.SwitchMode.WHEN_ON : entry.switchMode();
        if (mode == LumenConfig.SwitchMode.WHEN_ON) {
            return 0;
        }
        List<BlockState> states = block.getStateDefinition().getPossibleStates();
        java.util.Map<BlockState, Integer> before = new java.util.HashMap<>();
        for (BlockState st : states) {
            before.put(st, out.containsKey(st) ? out.getInt(st) : pack.getOrDefault(st, -1));
        }
        int changed = 0;
        for (BlockState st : states) {
            BlockState twin = twinOf(st);
            if (twin == null) {
                continue; // this block does not switch
            }
            boolean on = st.getLightEmission() > 0;
            boolean light = mode == LumenConfig.SwitchMode.ALWAYS || !on; // ALWAYS, or WHEN_OFF and switched off
            if (light == on) {
                continue; // already right
            }
            int id = before.getOrDefault(twin, -1);
            if (id >= 0) {
                out.put(st, id);
            } else {
                out.removeInt(st); // the pack does not know the twin either: leave it to the pack (dark)
            }
            changed++;
        }
        return changed;
    }

    /** The same state switched the other way (lit=false for a lit lamp), or null if the block does not switch. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState twinOf(BlockState state) {
        boolean on = state.getLightEmission() > 0;
        for (Property p : state.getProperties()) {
            Object current = state.getValue(p);
            for (Object v : p.getPossibleValues()) {
                if (v.equals(current)) {
                    continue;
                }
                BlockState t = state.setValue(p, (Comparable) v);
                if ((t.getLightEmission() > 0) != on) {
                    return t;
                }
            }
        }
        return null;
    }

    /** Warm white, close to the vanilla light map Photon uses for lights it has no color for. */
    private static final Vector3f UNKNOWN_LIGHT = new Vector3f(1.0f, 0.86f, 0.68f);
    private static int unknownCount;

    /** True if the block glows in some state and the pack has an id for none of those states. */
    private static boolean unknownLight(Block block, Object2IntMap<BlockState> pack) {
        boolean glows = false;
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            if (state.getLightEmission() > 0) {
                glows = true;
                if (pack.getOrDefault(state, -1) >= 0) {
                    return false;
                }
            }
        }
        return glows;
    }

    private static int poseAs(Block block, Item item, Block target, ResourceLocation blockId, Object2IntMap<BlockState> pack,
                              Object2IntMap<BlockState> out, Match m, boolean table, Animation.Spec anim) {
        // A wall torch is placed by the same item as the standing one, but is its own block.
        boolean isWall = item instanceof BlockItem bi && bi.getBlock() != block;
        if (isWall) {
            Block wall = vanillaBlock(ResourceLocation.tryParse(
                    WALL_SIBLINGS.getOrDefault(BuiltInRegistries.BLOCK.getKey(target).toString(), "")));
            if (wall != null) {
                target = wall;
            }
        }
        if (poses.size() < 8 && !isWall) {
            poses.add(blockId + " -> " + BuiltInRegistries.BLOCK.getKey(target));
        }
        // A block that never glows by itself (wool in your list) is a light in every state; one that does (a lamp
        // that can be switched off, a modded torch with lit=false) is only a light, and only animates, in the
        // states where it glows: switched off it stays dark
        boolean glowsSomewhere = false;
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            glowsSomewhere |= state.getLightEmission() > 0;
        }
        int added = 0;
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            BlockState like = copyProperties(state, target.defaultBlockState());
            boolean glows = state.getLightEmission() > 0;
            if (glowsSomewhere && !glows) {
                // switched off: stay dark. Pose only as a dark state (an unlit redstone torch), without a table row
                int dark = like.getLightEmission() == 0 ? pack.getOrDefault(like, -1) : -1;
                if (dark >= 0) {
                    out.put(state, dark);
                    added++;
                }
                continue;
            }
            if (glows && like.getLightEmission() == 0) {
                continue; // your block glows here but that vanilla state is dark (e.g. an unlit redstone torch)
            }
            int id = pack.getOrDefault(like, -1);
            // id -1: the pack has no id for that exact state, e.g. it lists only "redstone_torch:lit=true",
            // so an unlit modded state stays as it was
            if (id < 0) {
                continue;
            }
            Animation.Spec f = anim;
            if (table && (m.color() != null || f != null)) {
                // The pack reads the light table: exact colour, intensity and animation
                int coded = LightTable.idFor(id, m.color(), m.level(), f);
                if (coded >= 0) {
                    id = coded;
                    codedCount++;
                    animCount += f != null ? 1 : 0;
                }
            }
            out.put(state, id);
            added++;
        }
        return added;
    }

    /** A light that keeps the pack's own id (vanilla lava, a known modded lamp, ...) but animates. */
    private static int animateOwn(Block block, Object2IntMap<BlockState> pack, Object2IntMap<BlockState> out,
                                  Animation.Spec anim) {
        int added = 0;
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            int id = pack.getOrDefault(state, -1);
            if (state.getLightEmission() <= 0 || id < 0) {
                continue; // dark in this state (unlit furnace), or the pack has no id for it
            }
            int coded = LightTable.idFor(id, null, state.getLightEmission(), anim);
            if (coded >= 0) {
                out.put(state, coded);
                added++;
                codedCount++;
                animCount++;
            }
        }
        return added;
    }

    /** The vanilla block to pose as: your "Pretend to be", else the closest colour, else a torch. */
    private static Block targetFor(Match m, List<Ref> refs) {
        if (m.pretendTo() != null) {
            Block b = vanillaBlock(m.pretendTo());
            if (b != null) {
                return b;
            }
        }
        if (m.color() != null && LumenConfig.get().pickNearestColorItem && !refs.isEmpty()) {
            Vector3f c = m.color();
            int rgb = (Math.round(c.x * 255f) << 16) | (Math.round(c.y * 255f) << 8) | Math.round(c.z * 255f);
            // Skip very dim lights (sculk sensor 1, magma 3, amethyst 5, sea pickle 6): a torch posing as one is
            // nearly dark. Lights up to level 7 (redstone torch) stay possible.
            int minEmission = Math.min(m.level(), 7);
            Ref best = null;
            float bestDistance = Float.MAX_VALUE;
            for (Ref r : refs) {
                if (r.block().defaultBlockState().getLightEmission() < minEmission) {
                    continue;
                }
                float d = LightPalette.distance(rgb, r.rgb());
                if (d < bestDistance) {
                    bestDistance = d;
                    best = r;
                }
            }
            if (best != null) {
                return best.block();
            }
        }
        return LumenConfig.get().spoofTorchItemId ? vanillaBlock(ResourceLocation.tryParse("minecraft:torch")) : null;
    }

    /** The block a vanilla item id places (sea_lantern -> sea lantern block), or null if it is not a block item. */
    private static Block vanillaBlock(ResourceLocation id) {
        if (id == null) {
            return null;
        }
        if (BuiltInRegistries.ITEM.containsKey(id) && BuiltInRegistries.ITEM.get(id) instanceof BlockItem bi) {
            return bi.getBlock();
        }
        if (BuiltInRegistries.BLOCK.containsKey(id)) {
            return BuiltInRegistries.BLOCK.get(id);
        }
        return null;
    }

    /** Copies same-named properties (facing, lit, hanging, waterlogged) from the modded state onto the vanilla one. */
    private static BlockState copyProperties(BlockState from, BlockState to) {
        BlockState result = to;
        for (Property<?> target : to.getProperties()) {
            for (Property<?> source : from.getProperties()) {
                if (source.getName().equals(target.getName()) && source.getValueClass() == target.getValueClass()) {
                    result = setSame(result, target, from.getValue(source));
                }
            }
        }
        return result;
    }

    private static <T extends Comparable<T>> BlockState setSame(BlockState state, Property<T> property, Object value) {
        T typed = property.getValueClass().cast(value);
        return property.getPossibleValues().contains(typed) ? state.setValue(property, typed) : state;
    }

    private static Object settingsInstance() throws ReflectiveOperationException {
        for (String name : new String[] {"net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings",
                "net.coderbot.iris.block_rendering.BlockRenderingSettings"}) {
            try {
                return Class.forName(name).getField("INSTANCE").get(null);
            } catch (ClassNotFoundException ignored) {
                // try the older package
            }
        }
        return null;
    }

    /** For /lumen status. */
    public static String describe() {
        if (!LumenConfig.get().placedLights) {
            return "off (setting)";
        }
        if (failure != null) {
            return "FAILED (" + failure + ")";
        }
        if (original == null) {
            return "waiting for a shader pack";
        }
        return lastAdded + " block states changed"
                + (lastCoded > 0 ? " (" + lastCoded + " through the light table, " + lastAnimated + " of them animate, "
                        + LightTable.size() + " table rows)" : "")
                + (lastUnknown > 0 ? "; " + lastUnknown + " modded lights the pack did not know now give warm white light" : "");
    }

    /** For /lumen status: which vanilla light each of your placed blocks poses as (first few). */
    public static List<String> poses() {
        return lastPoses;
    }
}
