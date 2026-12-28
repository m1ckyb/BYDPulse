package au.jaso.naglab;

/**
 * Pure-Java state machine for Semi-Auto High Beam (Stalk-Aware Auto High Beam Pause & Re-Arm).
 *
 * Behaviour (requested for AU BYD Sealion 7):
 * - When enabled and Auto High Beam (AiDistanceLight) is ON and High Beam is active:
 *   if High Beam turns OFF (1 -> 0), pause Auto High Beam (CMD_PAUSE -> setAiDistanceLightState(OFF))
 *   so Auto High Beam does NOT automatically switch high beam back on.
 * - While paused, when the driver next manually turns High Beam ON (0 -> 1),
 *   re-arm Auto High Beam (CMD_REARM -> setAiDistanceLightState(ON)).
 * - Disabling the feature or turning headlights completely off resets the paused state cleanly.
 * - Includes a 1.5 s post-command guard so our own write doesn't immediately re-trigger a transition.
 */
final class SemiAutoBeam {
    static final int CMD_NONE = 0;
    static final int CMD_PAUSE = 1;
    static final int CMD_REARM = 2;

    static final long CMD_GUARD_MS = 1_500L;

    private boolean paused;
    private int lastHighBeam = -1;
    private long lastCmdMs = Long.MIN_VALUE;

    synchronized boolean isPaused() {
        return paused;
    }

    synchronized void reset() {
        paused = false;
        lastHighBeam = -1;
        lastCmdMs = Long.MIN_VALUE;
    }

    /**
     * Evaluate one poll tick.
     *
     * @param nowMs      monotonic elapsedRealtime ms
     * @param enabled    true when Semi-Auto High Beam toggle is ON
     * @param autoBeam   1 = Auto High Beam ON, 0 = OFF, -1 = unknown
     * @param highBeam   1 = High Beam lamp ON, 0 = OFF, -1 = unknown
     * @param lampsOn    true when exterior headlights are on
     * @return CMD_NONE, CMD_PAUSE, or CMD_REARM
     */
    synchronized int eval(long nowMs, boolean enabled, int autoBeam, int highBeam, boolean lampsOn) {
        if (!enabled) {
            reset();
            return CMD_NONE;
        }
        if (!lampsOn && highBeam == 0) {
            // Headlights switched off (daytime / parked): clear any stale pause
            paused = false;
            lastHighBeam = 0;
            return CMD_NONE;
        }
        if (highBeam < 0) return CMD_NONE;

        int prevHb = lastHighBeam;
        lastHighBeam = highBeam;

        if (lastCmdMs != Long.MIN_VALUE && (nowMs - lastCmdMs) < CMD_GUARD_MS) {
            return CMD_NONE;
        }
        if (prevHb < 0) return CMD_NONE;

        if (!paused) {
            // Auto High Beam was ON and High Beam just went ON -> OFF: pause Auto High Beam
            if (autoBeam == 1 && prevHb == 1 && highBeam == 0) {
                paused = true;
                lastCmdMs = nowMs;
                return CMD_PAUSE;
            }
            return CMD_NONE;
        } else {
            // Paused: wait for driver to manually turn High Beam ON (0 -> 1) to re-arm
            if (prevHb == 0 && highBeam == 1) {
                paused = false;
                lastCmdMs = nowMs;
                return CMD_REARM;
            }
            // If driver manually re-enabled Auto High Beam from BYD's menu while high beam is off,
            // leave paused cleared so we track fresh from ON.
            if (autoBeam == 1 && highBeam == 1) {
                paused = false;
            }
            return CMD_NONE;
        }
    }

    synchronized String stateLabel() {
        return paused ? "Paused (flick HB ON to re-arm)" : "Armed";
    }
}
