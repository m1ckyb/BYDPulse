package au.jaso.naglab;

/**
 * Pure-Java Automatic HUD Brightness curve, rate limiter, and HUD value helpers
 * (adapted from chrisfriday/build-your-profiles, MIT).
 *
 * BYD DiLink 5 HUD ranges (ISettingService):
 * - State / Nav / Driver content: 1 = OFF, 2 = ON (normalized to 0 / 1 in Telemetry)
 * - Brightness: 1..11
 * - Height: 1..21 (displayed as -10..+10)
 * - Rotation angle: 1..11 (displayed as -5..+5)
 * - Mode: 1 = Classic, 2 = Snow
 */
final class HudAuto {
    static final int BRIGHT_MIN = 1, BRIGHT_MAX = 11;
    static final int HEIGHT_MIN = 1, HEIGHT_MAX = 21;
    static final int ANGLE_MIN = 1, ANGLE_MAX = 11;
    static final int MODE_CLASSIC = 1, MODE_SNOW = 2;

    static final int DEFAULT_AUTO_MIN = 3;
    static final int DEFAULT_AUTO_MAX = 10;

    /** Log-scale ambient light bounds (lux). */
    static final float LUX_DARK = 5.0f;
    static final float LUX_BRIGHT = 2000.0f;

    /** Minimum time between automatic HUD brightness writes to avoid flicker under trees/bridges. */
    static final long MIN_STEP_GAP_MS = 4_000L;

    private int lastApplied = -1;
    private long lastWriteMs = Long.MIN_VALUE;

    static int clampBright(int v) {
        return Math.max(BRIGHT_MIN, Math.min(BRIGHT_MAX, v));
    }

    static int clampHeight(int v) {
        return Math.max(HEIGHT_MIN, Math.min(HEIGHT_MAX, v));
    }

    static int clampAngle(int v) {
        return Math.max(ANGLE_MIN, Math.min(ANGLE_MAX, v));
    }

    static String heightLabel(int raw) {
        if (raw < HEIGHT_MIN || raw > HEIGHT_MAX) return "—";
        int d = raw - 11;
        return d > 0 ? ("+" + d) : String.valueOf(d);
    }

    static String angleLabel(int raw) {
        if (raw < ANGLE_MIN || raw > ANGLE_MAX) return "—";
        int d = raw - 6;
        return d > 0 ? ("+" + d) : String.valueOf(d);
    }

    static String modeLabel(int raw) {
        if (raw == MODE_CLASSIC) return "Classic";
        if (raw == MODE_SNOW) return "Snow";
        return "—";
    }

    /**
     * Map ambient lux to HUD brightness [minBright..maxBright] using a log10 curve so dusk/dawn
     * transitions feel smooth to the eye.
     */
    static int targetForLux(float lux, int minBright, int maxBright) {
        int lo = clampBright(minBright);
        int hi = clampBright(maxBright);
        if (lo > hi) {
            int tmp = lo;
            lo = hi;
            hi = tmp;
        }
        if (lo == hi) return lo;
        if (Float.isNaN(lux) || lux < 0f) return -1;
        if (lux <= LUX_DARK) return lo;
        if (lux >= LUX_BRIGHT) return hi;
        double frac = (Math.log10(lux) - Math.log10(LUX_DARK))
                / (Math.log10(LUX_BRIGHT) - Math.log10(LUX_DARK));
        int mapped = lo + (int) Math.round(frac * (hi - lo));
        return Math.max(lo, Math.min(hi, mapped));
    }

    /**
     * Evaluate whether HUD brightness should be updated now.
     * Uses ambient lux when valid (>= 0), otherwise falls back to headlights (lampsOn -> lo, off -> hi).
     * Returns target brightness (1..11), or -1 if no write should happen.
     */
    synchronized int eval(long nowMs, boolean enabled, boolean hudOn, float lux, boolean lampsOn,
                          int minBright, int maxBright, int currentBright) {
        if (!enabled || !hudOn) return -1;
        int lo = clampBright(minBright);
        int hi = clampBright(maxBright);
        if (lo > hi) {
            int tmp = lo;
            lo = hi;
            hi = tmp;
        }
        int target = (!Float.isNaN(lux) && lux >= 0f)
                ? targetForLux(lux, lo, hi)
                : (lampsOn ? lo : hi);
        if (target < BRIGHT_MIN || target > BRIGHT_MAX) return -1;

        int ref = (currentBright >= BRIGHT_MIN && currentBright <= BRIGHT_MAX) ? currentBright : lastApplied;
        if (ref == target) {
            lastApplied = target;
            return -1;
        }
        if (lastWriteMs != Long.MIN_VALUE && (nowMs - lastWriteMs) < MIN_STEP_GAP_MS) {
            return -1;
        }
        lastApplied = target;
        lastWriteMs = nowMs;
        return target;
    }

    synchronized void reset() {
        lastApplied = -1;
        lastWriteMs = Long.MIN_VALUE;
    }
}
