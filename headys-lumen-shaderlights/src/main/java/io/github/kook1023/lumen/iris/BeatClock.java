package io.github.kook1023.lumen.iris;

import io.github.kook1023.lumen.LumenShaderLights;
import io.github.kook1023.lumen.config.LumenConfig;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * The beat every synced light follows (Animation tempo "Song BPM").
 *
 * Held lights are animated here in the mod, placed lights in the shader pack. To keep them in step, both use the same
 * clock: Iris' {@code frameTimeCounter} (seconds, the uniform every shader pack gets). The beat is
 * <pre>
 *   songBeats = frameTimeCounter * bpm / 60 - cueBeats
 * </pre>
 * where {@code cueBeats} is the beat on which you last pressed "Restart beat" ({@code /lumen beat} or its key), kept
 * modulo 8 (every cycle length divides 8 beats, so that loses nothing). The mod sends bpm and cueBeats to the pack
 * through two texels of the light table.
 *
 * Iris resets frameTimeCounter to 0 every hour; we notice the jump and move the cue with it, so the beat runs on.
 */
public final class BeatClock {
    private static final long START = System.nanoTime();

    /** The "Restart beat" key (unbound by default; Options > Controls > Key Binds > Heady's Lumen). See LumenKeys. */
    public static KeyMapping restartKey;

    private static boolean looked;
    private static Object timer;
    private static Method frameTimeCounter;
    private static Method lastFrameTime;

    /** Replaces the timer in tests. */
    static java.util.function.DoubleSupplier clock;

    /** frameTimeCounter (seconds) when the beat was last restarted. */
    private static double cueTime;
    private static double lastSeen = -1;
    private static int lastBpm = -1;

    private BeatClock() {
    }

    /** The shader timer: Iris' frameTimeCounter, or (without Iris) our own clock that also wraps every hour. */
    public static double seconds() {
        if (clock != null) {
            return clock.getAsDouble();
        }
        lookUp();
        if (timer != null) {
            try {
                return ((Number) frameTimeCounter.invoke(timer)).floatValue();
            } catch (ReflectiveOperationException | RuntimeException e) {
                timer = null;
            }
        }
        return ((System.nanoTime() - START) / 1.0e9) % 3600.0;
    }

    /** Beats of the song tempo since "Restart beat" (modulo 8), right now. */
    public static double songBeats() {
        double t = seconds();
        follow(t);
        int bpm = LumenConfig.get().bpm;
        return t * bpm / 60.0 - cueBeats(bpm);
    }

    /** The beat "Restart beat" was pressed on, 0 to 8 (what the light table sends to the pack). */
    public static synchronized double cueBeats(int bpm) {
        double b = cueTime * bpm / 60.0;
        return b - 8.0 * Math.floor(b / 8.0);
    }

    /** Starts the beat now: every synced light begins its cycle at this moment. */
    public static void restart() {
        double t = seconds();
        synchronized (BeatClock.class) {
            cueTime = t;
            lastSeen = t;
        }
        LightTable.markGlobalsDirty();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(
                    Component.translatable("headys_lumen.beat.restarted", LumenConfig.get().bpm), true);
        }
    }

    /** Called every frame (held lights) and every tick: the key, the hourly timer reset, a changed tempo. */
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

    /** Every client tick (between frames): poll the key, follow the timer, send changed texels to the pack. */
    public static void tick() {
        pollKey();
        follow(seconds());
        int bpm = LumenConfig.get().bpm;
        if (bpm != lastBpm) {
            lastBpm = bpm;
            LightTable.markGlobalsDirty();
        }
        LightTable.upload(); // only does something when a row or the beat changed
    }

    private static synchronized void follow(double t) {
        if (lastSeen >= 0 && t < lastSeen) {
            // The timer went back (Iris resets it every hour): move the cue back as well, so the beat runs on.
            cueTime += t - lastSeen - lastFrame();
            LightTable.markGlobalsDirty();
        }
        lastSeen = t;
    }

    private static double lastFrame() {
        if (timer != null && lastFrameTime != null) {
            try {
                return ((Number) lastFrameTime.invoke(timer)).floatValue();
            } catch (ReflectiveOperationException | RuntimeException e) {
                return 0.0;
            }
        }
        return 0.0;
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
                Field f = type.getField("TIMER");
                Object t = f.get(null);
                frameTimeCounter = t.getClass().getMethod("getFrameTimeCounter");
                try {
                    lastFrameTime = t.getClass().getMethod("getLastFrameTime");
                } catch (NoSuchMethodException e) {
                    lastFrameTime = null;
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
        return bpm + " BPM, clock " + (timer != null ? "Iris shader timer" : "own (Iris not found)");
    }
}
