package io.github.kook1023.lumen.iris;

import io.github.kook1023.lumen.LumenShaderLights;
import io.github.kook1023.lumen.config.LumenConfig;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.OptionalLong;

/**
 * The beat every synced light follows (Animation tempo "Song tempo"), and the clock all animations run on.
 *
 * Held lights are animated here in the mod, placed lights in the shader pack. Packs only get one clock: Iris'
 * {@code frameTimeCounter}. That clock runs a little SLOW: Iris adds each frame's time in whole milliseconds (a
 * 16.7 ms frame counts as 16 ms), about 4% slow at 60 fps and more at higher frame rates, so 120 BPM came out near
 * 115. So the mod keeps the real time (the same frame start Iris uses, in nanoseconds) and corrects the pack:
 * <pre>
 *   real beat (mod)      songBeats = (frameSeconds - cue) * bpm / 60
 *   pack                 frameTimeCounter * bpm / 60 - cueTexel   (synced lights)
 *                        frameTimeCounter + offsetTexel           (lights in seconds)
 * </pre>
 * Every tick the mod works out {@code cueTexel} and {@code offsetTexel} from a matching pair of real time and
 * frameTimeCounter (the same frame), so both give the real time, and sends them through the light table when they
 * drifted. This also covers Iris resetting frameTimeCounter every hour.
 */
public final class BeatClock {
    private static final long EPOCH = System.nanoTime();

    /** The "Restart beat" key (unbound by default; Options > Controls > Key Binds > Heady's Lumen). See LumenKeys. */
    public static KeyMapping restartKey;

    private static boolean looked;
    private static Object timer;
    private static Method frameTimeCounter;
    private static Field lastStartTime;

    /** Replace the real clock and Iris' frameTimeCounter in tests. */
    static java.util.function.DoubleSupplier clock;
    static java.util.function.DoubleSupplier shaderClock;

    /** Real time (frameSeconds) when the beat was last restarted. */
    private static double cueTime;
    /** What the light table holds right now (see the class comment). */
    private static double cueTexel;
    private static double offsetTexel;
    private static int texelBpm = -1;

    private BeatClock() {
    }

    /**
     * Real time in seconds of the frame being drawn: the frame start Iris also uses, at full precision (without Iris,
     * or before its first frame, the system clock).
     */
    public static double frameSeconds() {
        if (clock != null) {
            return clock.getAsDouble();
        }
        long now = System.nanoTime();
        lookUp();
        if (timer != null && lastStartTime != null) {
            try {
                OptionalLong start = (OptionalLong) lastStartTime.get(timer);
                // a frame start older than half a second means Iris is not drawing (no shader pack): use the clock
                if (start.isPresent() && now - start.getAsLong() < 500_000_000L) {
                    return (start.getAsLong() - EPOCH) / 1.0e9;
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                lastStartTime = null;
            }
        }
        return (now - EPOCH) / 1.0e9;
    }

    /** Iris' frameTimeCounter: the clock the shader pack sees (runs a little slow, see above). */
    public static double shaderSeconds() {
        if (shaderClock != null) {
            return shaderClock.getAsDouble();
        }
        lookUp();
        if (timer != null) {
            try {
                return ((Number) frameTimeCounter.invoke(timer)).floatValue();
            } catch (ReflectiveOperationException | RuntimeException e) {
                timer = null;
            }
        }
        return frameSeconds() % 3600.0;
    }

    /** Beats of the song tempo since "Restart beat", right now. */
    public static double songBeats() {
        return (frameSeconds() - cueTime) * LumenConfig.get().bpm / 60.0;
    }

    /** For the light table: frameTimeCounter * bpm / 60 minus this = the real beat. 0 to 8. */
    public static synchronized double cueTexel() {
        return cueTexel;
    }

    /** For the light table: frameTimeCounter plus this = the real time (modulo 3600 s). 0 to 3600. */
    public static synchronized double offsetTexel() {
        return offsetTexel;
    }

    /** Starts the beat now: every synced light begins its cycle at this moment. */
    public static void restart() {
        double t = frameSeconds();
        synchronized (BeatClock.class) {
            cueTime = t;
        }
        correct(true);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(
                    Component.translatable("headys_lumen.beat.restarted", LumenConfig.get().bpm), true);
        }
    }

    /** Called every frame (held lights) and every tick: the "Restart beat" key. */
    public static void pollKey() {
        KeyMapping key = restartKey;
        if (key != null) {
            boolean pressed = false;
            while (key.consumeClick()) {
                pressed = true;
            }
            if (pressed) {
                restart();
            }
        }
    }

    /** Every client tick (between frames): the key, the pack's clock correction, changed texels to the pack. */
    public static void tick() {
        pollKey();
        correct(false);
        LightTable.upload(); // only does something when a row or a shared texel changed
    }

    /**
     * Works out the two correction texels from this frame's real time and frameTimeCounter, and marks them for
     * upload when they moved more than about half a millisecond (or {@code force}).
     */
    static void correct(boolean force) {
        double real = frameSeconds();
        double shader = shaderSeconds();
        int bpm = LumenConfig.get().bpm;
        double beats = (real - cueTime) * bpm / 60.0;
        double cue = mod(shader * bpm / 60.0 - beats, 8.0);
        double offset = mod(real - shader, 3600.0);
        boolean changed;
        synchronized (BeatClock.class) {
            double dc = Math.abs(cue - cueTexel);
            dc = Math.min(dc, 8.0 - dc);
            double doff = Math.abs(offset - offsetTexel);
            doff = Math.min(doff, 3600.0 - doff);
            changed = force || bpm != texelBpm || dc > 0.0005 * bpm / 60.0 || doff > 0.0005;
            if (changed) {
                cueTexel = cue;
                offsetTexel = offset;
                texelBpm = bpm;
            }
        }
        if (changed) {
            LightTable.markGlobalsDirty();
        }
    }

    private static double mod(double v, double m) {
        return v - m * Math.floor(v / m);
    }

    /** Finds Iris' SystemTimeUniforms.TIMER (both package layouts). */
    private static void lookUp() {
        if (looked) {
            return;
        }
        looked = true;
        for (String name : new String[] {"net.irisshaders.iris.uniforms.SystemTimeUniforms",
                "net.coderbot.iris.uniforms.SystemTimeUniforms"}) {
            try {
                Class<?> type = Class.forName(name);
                Object t = type.getField("TIMER").get(null);
                frameTimeCounter = t.getClass().getMethod("getFrameTimeCounter");
                try {
                    Field f = t.getClass().getDeclaredField("lastStartTime");
                    f.setAccessible(true);
                    lastStartTime = f.getType() == OptionalLong.class ? f : null;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    lastStartTime = null;
                }
                timer = t;
                return;
            } catch (ClassNotFoundException e) {
                // try the other layout
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                LumenShaderLights.LOGGER.warn("Could not read Iris' shader timer; held and placed lights may not "
                        + "pulse exactly together: {}", e.toString());
                return;
            }
        }
    }

    /** For /lumen status. */
    public static String describe() {
        lookUp();
        int bpm = LumenConfig.get().bpm;
        String c = timer == null ? "own clock (Iris not found)"
                : lastStartTime != null ? "Iris frame time, corrected" : "Iris shader timer (not corrected)";
        return bpm + " BPM, " + c;
    }
}
