package au.jaso.naglab;

/**
 * Pure-Java safe "Check Settings" self-test model & evaluator (adapted from
 * chrisfriday/build-your-profiles, MIT).
 *
 * Tests one reversible, non-safety setting at a time while strictly parked (Seats.mayMove),
 * verifies read-back of the write, and ALWAYS restores the original value automatically.
 * Never touches AEB/FCW/safety systems, drive mode, or seat/window/mirror/tailgate motors.
 */
final class SelfTest {
    static final int PASS = 1;
    static final int WRITE_IGNORED = 2;
    static final int RESTORE_DIFF = 3;
    static final int UNSUPPORTED = 4;
    static final int ABORTED = 5;

    static final class Check {
        final String id;
        final String label;
        final int minVal;
        final int maxVal;
        final boolean isToggle;

        Check(String id, String label, int minVal, int maxVal, boolean isToggle) {
            this.id = id;
            this.label = label;
            this.minVal = minVal;
            this.maxVal = maxVal;
            this.isToggle = isToggle;
        }
    }

    static final Check[] CHECKS = {
            new Check("welcome_lights", "Smart Welcome Lights", 0, 1, true),
            new Check("headlight_level", "Headlight Height", PulseExtras.HEADLIGHT_MIN, PulseExtras.HEADLIGHT_MAX, false),
            new Check("hud_mode", "HUD Mode (Classic / Snow)", HudAuto.MODE_CLASSIC, HudAuto.MODE_SNOW, false),
            new Check("hud_brightness", "HUD Brightness", HudAuto.BRIGHT_MIN, HudAuto.BRIGHT_MAX, false),
            new Check("defrost_front", "Front Windscreen Defrost", 0, 1, true),
            new Check("defrost_rear", "Rear & Mirror Defrost", 0, 1, true),
            new Check("ac_recirc", "Cabin Air Recirculate", 0, 1, true),
            new Check("adaptive_lights", "Adaptive High Beam", 0, 1, true),
    };

    private SelfTest() {
    }

    /** Strictly requires Park + stationary (unreadable gear = refused). */
    static boolean mayRun(int gear, float speed) {
        return Seats.mayMove(gear, speed);
    }

    /** Choose a safe reversible alternate value inside [minVal..maxVal], or -1 if orig is invalid. */
    static int alternateValue(Check c, int orig) {
        if (c == null || orig < c.minVal || orig > c.maxVal) return -1;
        if (c.isToggle || c.maxVal - c.minVal == 1) {
            return orig == c.minVal ? c.maxVal : c.minVal;
        }
        return orig < c.maxVal ? (orig + 1) : (orig - 1);
    }

    /** Evaluate a completed single-setting write/read-back/restore cycle. */
    static int evaluate(int orig, int alt, int afterWrite, int afterRestore) {
        if (orig < 0 || alt < 0) return UNSUPPORTED;
        if (afterRestore != orig) return RESTORE_DIFF;
        if (afterWrite == alt) return PASS;
        return WRITE_IGNORED;
    }

    static String statusLabel(int code) {
        switch (code) {
            case PASS: return "PASS";
            case WRITE_IGNORED: return "IGNORED";
            case RESTORE_DIFF: return "RESTORE DIFF";
            case UNSUPPORTED: return "N/A";
            case ABORTED: return "ABORTED";
            default: return "PENDING";
        }
    }

    static String statusIcon(int code) {
        switch (code) {
            case PASS: return "✓";
            case WRITE_IGNORED: return "✗";
            case RESTORE_DIFF: return "⚠";
            case UNSUPPORTED: return "—";
            case ABORTED: return "■";
            default: return "…";
        }
    }
}
