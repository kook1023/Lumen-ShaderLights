package io.github.kook1023.lumen.iris;

import io.github.kook1023.lumen.LumenShaderLights;
import io.github.kook1023.lumen.config.Animation;
import io.github.kook1023.lumen.config.LumenConfig;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The light table: one row per distinct placed light the shader pack should treat specially (your exact colour,
 * intensity, animation). A placed block then gets the block id {@code 11024 + row}, and packs that read the table
 * (the PhotonFork, via {@code customTexture.lumen_light_table = headys_lumen:light_table} in shaders.properties) look
 * up the rest. The table is a small texture (384 x 128) the mod keeps up to date:
 * <pre>
 *   row r -> texels x = (r % 128) * 3 + 0..2, y = r / 128 (rows 0-8190: lines 0-63), and the same x at y + 64
 *   texel 0: R,G = the pack's own block id (low, high byte)   B = flags: 1 custom colour, 2 animated
 *   texel 1: R,G,B = custom colour
 *   texel 2: R = intensity 1-15, G = flicker speed 1-20, B = flicker strength 0-100 (percent; 0 for other animations)
 *   (1.6.0+, at y + 64)
 *   texel 3: R = kind (0 flicker, 1 wave, 2 heartbeat)   G = 1 synced to the song tempo, + curve * 2 (0 smooth,
 *            1 linear, 2 punchy)   B = depth 0-100 (percent)
 *   texel 4: R,G,B = rise, hold, fall (percent of one cycle, together at most 100)
 *   texel 5: R,G = cycle length * 100 (beats when synced, else seconds; low, high byte)
 *            B = heartbeat: second beat at (percent of the cycle), A = its strength (percent)
 *   texel (381, 127): R,G = song tempo in BPM (low, high byte)   B = 1 (the animation texels above are there)
 *   texel (382, 127): R,G,B = cueBeats, a 24-bit fraction of 8 beats (see below)
 *   texel (381, 63):  R,G,B = timeOffset, a 24-bit fraction of 3600 seconds (see below; 0 before 1.6.0)
 *   last texel (383, 127): the signature "LUM" (76, 85, 77), so a pack can tell the table is really there
 * </pre>
 * A synced light's position in its cycle is {@code fract((frameTimeCounter * bpm / 60 - cueBeats) / length)}, a light
 * in seconds uses {@code frameTimeCounter + timeOffset}. Both texels are kept up to date by {@link BeatClock}, so they
 * follow the real time (Iris' frameTimeCounter alone runs slow) and match the held lights: they all pulse together. The pack's own block id lets the pack
 * keep treating the block as what it is (a torch, lava, a furnace) for everything except the light it gives.
 * Packs from before 1.6.0 only read texels 0-2: they see other animations as steady lights.
 */
public final class LightTable {
    public static final int BASE = 10000 + 1024;
    public static final int MAX_ROWS = 8191;             // lines 0-63 (their animation texels at y + 64); the last spot is shared
    public static final int EXT_OFFSET = 64;             // lines down to a row's animation texels
    public static final int ROWS_PER_LINE = 128;
    public static final int WIDTH = ROWS_PER_LINE * 3;   // 384
    public static final int HEIGHT = 128;
    /** "LUM" in the last texel: packs check it and treat our ids as plain torches if the table is missing. */
    public static final int SIGNATURE = (76 << 24) | (85 << 16) | (77 << 8) | 255;
    public static final ResourceLocation LOCATION = ResourceLocation.tryParse("headys_lumen:light_table");

    /** One row. rgb = -1: use the pack's own colour for that block. anim = null: steady. */
    public record Row(int packId, int rgb, int level, Animation.Spec anim) {
        public boolean animated() {
            return anim != null;
        }
    }

    private static final List<Row> ROWS = new ArrayList<>();
    private static final Map<Row, Integer> INDEX = new HashMap<>();
    private static DynamicTexture texture;
    private static boolean dirty;
    private static boolean globalsDirty;

    private LightTable() {
    }

    /** Registers the texture with Minecraft. Call on the render thread before shader packs load (client start). */
    public static synchronized void register() {
        if (texture != null) {
            return;
        }
        try {
            texture = new DynamicTexture(new NativeImage(NativeImage.Format.RGBA, WIDTH, HEIGHT, true));
            Minecraft.getInstance().getTextureManager().register(LOCATION, texture);
            dirty = true;
            upload();
        } catch (RuntimeException | LinkageError e) {
            LumenShaderLights.LOGGER.error("Could not create the light table texture", e);
        }
    }

    static synchronized void clear() {
        ROWS.clear();
        INDEX.clear();
        dirty = true;
    }

    /**
     * @param packId the pack's own block id for this block (what it would be without the mod)
     * @param color  your colour, or null to keep the pack's own
     * @param anim   the animation, or null for steady
     * @return the block id to give the block, or -1 if the table is full
     */
    static synchronized int idFor(int packId, Vector3f color, int level, Animation.Spec anim) {
        int rgb = color == null ? -1
                : (Math.round(color.x * 255f) << 16) | (Math.round(color.y * 255f) << 8) | Math.round(color.z * 255f);
        Row row = new Row(packId, rgb, Math.max(0, Math.min(15, level)), anim);
        Integer index = INDEX.get(row);
        if (index == null) {
            if (ROWS.size() >= MAX_ROWS) {
                return -1;
            }
            index = ROWS.size();
            ROWS.add(row);
            INDEX.put(row, index);
            dirty = true;
        }
        return BASE + index;
    }

    /** The song tempo, "Restart beat" or the clock correction changed: send the shared texels again (no chunk rebuild). */
    public static synchronized void markGlobalsDirty() {
        globalsDirty = true;
    }

    public static synchronized int size() {
        return ROWS.size();
    }

    /** The row behind a block id from {@link #idFor}, or null. */
    public static synchronized Row rowOf(int blockId) {
        int i = blockId - BASE;
        return i >= 0 && i < ROWS.size() ? ROWS.get(i) : null;
    }

    /** The six texels of a row as 0xRRGGBBAA (what the shader reads): 0-2 at the row's spot, 3-5 at y + 64. */
    public static int[] texels(Row r) {
        int flags = (r.rgb() >= 0 ? 1 : 0) | (r.animated() ? 2 : 0);
        int rgb = Math.max(0, r.rgb());
        Animation.Spec a = r.anim();
        boolean flicker = a != null && a.isFlicker();
        int speed = flicker ? Math.max(1, Math.min(20, Math.round(a.speed()))) : 0;
        int strength = flicker ? Math.max(0, Math.min(100, Math.round(a.strength() * 100f))) : 0;
        int kind = a == null ? 0 : a.kind();
        int mode = a == null ? 0 : (a.synced() ? 1 : 0) | (a.curve().ordinal() << 1);
        int length = a == null ? 0 : Math.max(1, Math.min(65535, Math.round(a.length() * 100f)));
        return new int[] {
                rgba(r.packId() & 255, (r.packId() >> 8) & 255, flags),
                rgba((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255),
                rgba(r.level(), speed, strength),
                rgba(kind, mode, a == null ? 0 : a.depth()),
                rgba(a == null ? 0 : a.rise(), a == null ? 0 : a.hold(), a == null ? 0 : a.fall()),
                rgba(length & 255, (length >> 8) & 255, a == null ? 0 : a.beatAt(), a == null ? 255 : a.beatStrength())};
    }

    /** The three shared texels: song tempo; cueBeats (0-8) and timeOffset (0-3600 s), see {@link BeatClock}. */
    public static int[] globals(int bpm, double cueBeats, double timeOffset) {
        int cue = (int) (Math.round(cueBeats / 8.0 * 16777216.0) & 0xFFFFFF);
        int off = (int) (Math.round(timeOffset / 3600.0 * 16777216.0) & 0xFFFFFF);
        return new int[] {
                rgba(bpm & 255, (bpm >> 8) & 255, 1),
                rgba(cue & 255, (cue >> 8) & 255, (cue >> 16) & 255),
                rgba(off & 255, (off >> 8) & 255, (off >> 16) & 255)};
    }

    private static int rgba(int r, int g, int b) {
        return rgba(r, g, b, 255);
    }

    private static int rgba(int r, int g, int b, int a) {
        return (r << 24) | (g << 16) | (b << 8) | (a & 255);
    }

    /** 0xRRGGBBAA -> the ABGR that NativeImage takes */
    static int abgr(int c) {
        return (c & 255) << 24 | ((c >> 8) & 255) << 16 | ((c >> 16) & 255) << 8 | ((c >>> 24) & 255);
    }

    /** Writes the rows into the texture and sends it to the graphics card. Call on the render thread. */
    public static synchronized void upload() {
        if (!dirty && !globalsDirty) {
            return;
        }
        if (texture == null) {
            register(); // calls upload() again once it exists
            return;
        }
        NativeImage image = texture.getPixels();
        if (image == null) {
            return;
        }
        if (dirty) {
            for (int i = 0; i < ROWS.size(); i++) {
                int[] t = texels(ROWS.get(i));
                int x = (i % ROWS_PER_LINE) * 3;
                int y = i / ROWS_PER_LINE;
                for (int k = 0; k < 3; k++) {
                    image.setPixelRGBA(x + k, y, abgr(t[k]));
                    image.setPixelRGBA(x + k, y + EXT_OFFSET, abgr(t[k + 3]));
                }
            }
            image.setPixelRGBA(WIDTH - 1, HEIGHT - 1, abgr(SIGNATURE));
        }
        int[] g = globals(LumenConfig.get().bpm, BeatClock.cueTexel(), BeatClock.offsetTexel());
        image.setPixelRGBA(WIDTH - 3, HEIGHT - 1, abgr(g[0]));
        image.setPixelRGBA(WIDTH - 2, HEIGHT - 1, abgr(g[1]));
        image.setPixelRGBA(WIDTH - 3, EXT_OFFSET - 1, abgr(g[2])); // row 8191's own spot, never used by a row
        texture.upload();
        dirty = false;
        globalsDirty = false;
    }
}
