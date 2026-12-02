package io.github.kook1023.lumen.config;

import java.util.Locale;

/**
 * Light animations: Flicker (a random flame), Pulse, Heartbeat, Breathe and Wave.
 *
 * Every animation except Flicker is the same thing underneath: a WAVE that repeats once per cycle.
 * <pre>
 *   brightness
 *   1 |      ____
 *     |     /    \
 *     |    /      \
 *   0 |___/        \________
 *       rise  hold  fall  rest      (parts of one cycle, in percent)
 * </pre>
 * Rise is the ease in, Hold the time at full brightness, Fall the ease out; whatever is left of the cycle (Rest) stays
 * at the dim end. Depth says how dim "dim" is: 0% never dims (a steady light), 100% goes fully dark.
 * The Curve bends the rise and fall: Smooth eases both ends, Linear is an even ramp, Punchy is fast at the bright end.
 *
 * A cycle lasts either a number of beats of the song tempo (all of those lights stay in step with each other and with
 * "Restart beat") or a number of seconds (each light on its own).
 *
 * The shader packs (lumen_color_ids.glsl) run exactly the same maths for placed lights, so a torch in your hand and the
 * same torch on the wall pulse together. Keep the two in sync when you change anything here.
 */
public final class Animation {
    /** What a light does. */
    public enum Type { FLICKER, PULSE, HEARTBEAT, BREATHE, WAVE }

    /** Where the cycle length comes from: the song tempo (synced) or seconds (each light on its own). */
    public enum Tempo { SONG_BPM, SECONDS }

    /** Beats per cycle, for Tempo SONG_BPM. */
    public enum Beats {
        QUARTER(0.25f), HALF(0.5f), ONE(1f), TWO(2f), FOUR(4f), EIGHT(8f);

        public final float value;

        Beats(float value) {
            this.value = value;
        }

        /** The allowed value closest to {@code v}. */
        public static Beats nearest(float v) {
            Beats best = ONE;
            for (Beats b : values()) {
                if (Math.abs(b.value - v) < Math.abs(best.value - v)) {
                    best = b;
                }
            }
            return best;
        }
    }

    /** The wave's shape, for Type WAVE. CUSTOM uses your own Rise, Hold, Fall and Curve. */
    public enum Shape { SINE, TRIANGLE, SAW_UP, SAW_DOWN, SQUARE, CUSTOM }

    /** How the rise and fall bend. */
    public enum Curve { SMOOTH, LINEAR, PUNCHY }

    /** Heartbeat defaults: the second, softer beat starts 22% into the cycle, at 75% strength. */
    public static final int HEARTBEAT_GAP = 22;
    public static final int HEARTBEAT_SECOND = 75;

    /**
     * A resolved animation, ready to run.
     *
     * @param kind     0 = flicker, 1 = wave, 2 = heartbeat (a wave plus a second, softer beat)
     * @param speed    flicker only: changes per second, 1-20
     * @param strength flicker only: how far it dims, 0..1 of the intensity
     * @param synced   true: the cycle is {@code length} beats of the song tempo; false: {@code length} seconds
     * @param length   beats or seconds per cycle
     * @param rise     percent of the cycle (rise + hold + fall is at most 100)
     * @param hold     percent of the cycle
     * @param fall     percent of the cycle
     * @param depth    how far the wave dims, 0-100 percent of the intensity
     * @param beatAt   heartbeat only: where the second beat starts, percent of the cycle
     * @param beatStrength heartbeat only: how strong the second beat is, percent of the first
     */
    public record Spec(int kind, float speed, float strength, boolean synced, float length,
                       int rise, int hold, int fall, Curve curve, int depth, int beatAt, int beatStrength) {

        public static Spec flicker(float speed, float strength) {
            return new Spec(0, speed, strength, false, 1f, 0, 0, 0, Curve.SMOOTH, 0, 0, 0);
        }

        /** A heartbeat: a wave plus a second beat {@code beatAt}% later at {@code beatStrength}%. */
        public static Spec heartbeat(boolean synced, float length, int depth, int beatAt, int beatStrength) {
            Spec w = wave(false, synced, length, 6, 0, 18, Curve.PUNCHY, depth);
            return new Spec(2, 0f, 0f, w.synced(), w.length(), w.rise(), w.hold(), w.fall(), w.curve(), w.depth(),
                    clamp(beatAt, 8, 50), clamp(beatStrength, 20, 100));
        }

        /** A wave; rise + hold + fall are squeezed to fit one cycle if they add up to more than 100. */
        public static Spec wave(boolean heartbeat, boolean synced, float length, int rise, int hold, int fall,
                                Curve curve, int depth) {
            rise = clamp(rise, 0, 100);
            hold = clamp(hold, 0, 100);
            fall = clamp(fall, 0, 100);
            int sum = rise + hold + fall;
            if (sum > 100) {
                float k = 100f / sum;
                rise = Math.round(rise * k);
                hold = Math.round(hold * k);
                fall = Math.min(100 - rise - hold, Math.round(fall * k));
            }
            return new Spec(heartbeat ? 2 : 1, 0f, 0f, synced, Math.max(0.01f, length), rise, hold, fall,
                    curve == null ? Curve.SMOOTH : curve, clamp(depth, 0, 100),
                    heartbeat ? HEARTBEAT_GAP : 0, heartbeat ? HEARTBEAT_SECOND : 0);
        }

        public boolean isFlicker() {
            return kind == 0;
        }

        /** False for a light that would never change (zero depth or strength). */
        public boolean moves() {
            return isFlicker() ? speed > 0f && strength > 0f : depth > 0;
        }

        /** For /lumen status. */
        public String describe() {
            if (isFlicker()) {
                return "flicker (speed " + Math.round(speed) + ", strength " + Math.round(strength * 100) + "%)";
            }
            String name = kind == 2 ? "heartbeat (second beat at " + beatAt + "%, " + beatStrength + "%)" : "wave " + rise + "/" + hold + "/" + fall + " "
                    + curve.name().toLowerCase(Locale.ROOT);
            String len = synced ? trim(length) + (length == 1f ? " beat" : " beats") + " (synced)"
                    : trim(length) + " s";
            return name + ", " + len + ", depth " + depth + "%";
        }

        private static String trim(float v) {
            return v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v);
        }
    }

    private Animation() {
    }

    // ----------------------------------------------------------------------------------- from your settings

    /** The animation a list entry asks for (its own Animations-tab settings). */
    public static Spec of(LumenConfig.Entry e) {
        Type type = parse(Type.class, e.animationType, Type.FLICKER);
        if (type == Type.FLICKER) {
            return Spec.flicker(clamp(e.flickerSpeed, 1, 20), clamp(e.flickerStrength, 5, 100) / 100f);
        }
        boolean synced = parse(Tempo.class, e.tempo, Tempo.SONG_BPM) == Tempo.SONG_BPM;
        float length = synced ? Beats.nearest(e.beatsPerCycle).value
                : Math.max(0.2f, Math.min(10f, e.cycleSeconds));
        int depth = e.depth;
        return switch (type) {
            case PULSE -> Spec.wave(false, synced, length, 8, 0, 55, Curve.PUNCHY, depth);
            case HEARTBEAT -> Spec.heartbeat(synced, length, depth, e.secondBeatAt, e.secondBeatStrength);
            case BREATHE -> Spec.wave(false, synced, length, 50, 0, 50, Curve.SMOOTH, depth);
            default -> switch (parse(Shape.class, e.waveShape, Shape.SINE)) {
                case SINE -> Spec.wave(false, synced, length, 50, 0, 50, Curve.SMOOTH, depth);
                case TRIANGLE -> Spec.wave(false, synced, length, 50, 0, 50, Curve.LINEAR, depth);
                case SAW_UP -> Spec.wave(false, synced, length, 100, 0, 0, Curve.LINEAR, depth);
                case SAW_DOWN -> Spec.wave(false, synced, length, 0, 0, 100, Curve.LINEAR, depth);
                case SQUARE -> Spec.wave(false, synced, length, 0, 50, 0, Curve.LINEAR, depth);
                case CUSTOM -> Spec.wave(false, synced, length, e.rise, e.hold, e.fall,
                        parse(Curve.class, e.curve, Curve.SMOOTH), depth);
            };
        };
    }

    /** "song_bpm" -> SONG_BPM; anything unknown -> {@code fallback}. */
    public static <E extends Enum<E>> E parse(Class<E> type, String s, E fallback) {
        if (s == null || s.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    public static String name(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------------------------------- the maths

    /**
     * Brightness factor between {@code 1 - depth} (or {@code 1 - strength}) and 1.
     *
     * @param seconds   the shader timer (Iris' frameTimeCounter), for flicker and second-based cycles
     * @param songBeats beats since "Restart beat" (see BeatClock), for synced cycles
     * @param seed      keeps lights that are not synced out of step (0 = main hand, 1 = off-hand)
     */
    public static float factor(Spec s, double seconds, double songBeats, int seed) {
        if (s == null) {
            return 1f;
        }
        if (s.isFlicker()) {
            return Flicker.factorAt(seconds, s.speed(), s.strength(), seed);
        }
        double phase = s.synced()
                ? frac(songBeats / s.length())
                : frac(seconds / s.length() + frac(seed * 0.618034));
        return 1f - (s.depth() / 100f) * (1f - shape(s, (float) phase));
    }

    /** The wave's height (0..1) at {@code phase} (0..1) of the cycle. */
    public static float shape(Spec s, float phase) {
        float r = s.rise() / 100f;
        float h = s.hold() / 100f;
        float f = s.fall() / 100f;
        float v = segment(phase, r, h, f, s.curve());
        if (s.kind() == 2) {
            v = Math.max(v, (s.beatStrength() / 100f) * segment(phase - s.beatAt() / 100f, r, h, f, s.curve()));
        }
        return v;
    }

    static float segment(float p, float r, float h, float f, Curve curve) {
        if (p < 0f) {
            return 0f;
        }
        if (p < r) {
            return ease(p / r, curve);
        }
        p -= r;
        if (p < h) {
            return 1f;
        }
        p -= h;
        if (p < f) {
            return ease(1f - p / f, curve);
        }
        return 0f;
    }

    static float ease(float x, Curve curve) {
        x = Math.max(0f, Math.min(1f, x));
        return switch (curve) {
            case LINEAR -> x;
            case PUNCHY -> x * x;
            case SMOOTH -> (float) (0.5 - 0.5 * Math.cos(Math.PI * x));
        };
    }

    static double frac(double x) {
        return x - Math.floor(x);
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
