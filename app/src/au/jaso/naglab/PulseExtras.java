package au.jaso.naglab;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java logic for BYD Pulse cabin, lighting, audio, spoken-alert, and seat/mirror safety
 * features (adapted from chrisfriday/build-your-profiles, MIT, verified on AU BYD Sealion 7).
 */
final class PulseExtras {
    private PulseExtras() {}

    // ---- Centre screen brightness (Settings.System.SCREEN_BRIGHTNESS, 0..255) ----
    static final int MIN_BRIGHTNESS_PCT = 5;

    /** Convert Android system brightness (0..255) to BYD slider percent (5..100), or -1 if invalid. */
    static int brightnessPctOf(int raw) {
        if (raw < 0 || raw > 255) return -1;
        return Math.max(MIN_BRIGHTNESS_PCT, raw * 100 / 255);
    }

    /** Convert percent (5..100) to Android system brightness (0..255), rounding up so read-back matches. */
    static int brightnessRawOf(int pct) {
        int p = Math.max(MIN_BRIGHTNESS_PCT, Math.min(100, pct));
        return (p * 255 + 99) / 100;
    }

    // ---- Headlight height (ISettingService.getHeadlampLevel / setHeadlampLevel, raw 1..11) ----
    static final int HEADLIGHT_MIN = 1, HEADLIGHT_MAX = 11;

    static int clampHeadlightLevel(int raw) {
        return Math.max(HEADLIGHT_MIN, Math.min(HEADLIGHT_MAX, raw));
    }

    /** BYD displays raw 1..11 as 0.0 to 5.0 in 0.5 steps: (raw - 1) / 2.0. */
    static String headlightLabel(int raw) {
        if (raw < HEADLIGHT_MIN || raw > HEADLIGHT_MAX) return "—";
        int halfSteps = raw - 1;
        if ((halfSteps & 1) == 0) return String.valueOf(halfSteps / 2);
        return String.format(Locale.US, "%.1f", halfSteps / 2.0f);
    }

    // ---- Seat & Mirror movement safety gate ----
    /**
     * Seat and mirror memory moves require:
     * - Park + stationary (Seats.mayMove), AND
     * - Front doors closed (doorOpenState == 0; 1 = open, -1 = unreadable -> refused for safety).
     */
    static boolean mayMoveSeatOrMirror(int gear, float speed, int frontDoorOpenState) {
        return Seats.mayMove(gear, speed) && frontDoorOpenState == 0;
    }

    // ---- Ambient Lighting (ISettingService.setIAL* + ICarBodyService.setAmbient*) ----
    static final int AMBIENT_AREA_FRONT = 1, AMBIENT_AREA_REAR = 2, AMBIENT_AREA_WHOLE = 3;

    static int clampAmbientArea(int area) {
        if (area == AMBIENT_AREA_FRONT || area == AMBIENT_AREA_REAR) return area;
        return AMBIENT_AREA_WHOLE;
    }

    static String ambientAreaLabel(int area) {
        if (area == AMBIENT_AREA_FRONT) return "Front";
        if (area == AMBIENT_AREA_REAR) return "Rear";
        if (area == AMBIENT_AREA_WHOLE) return "Whole";
        return "—";
    }

    /** Convert UI brightness step (0..5) to BYD wire value (1..6). */
    static int ambientBrightnessToWire(int step) {
        return Math.max(0, Math.min(5, step)) + 1;
    }

    /** Convert BYD wire brightness (1..6) to UI step (0..5), or -1 if invalid. */
    static int ambientBrightnessFromWire(int raw) {
        if (raw < 1 || raw > 6) return -1;
        return raw - 1;
    }

    // ---- Spoken Alerts / Intelligent Broadcast Settings (Settings.System keys) ----
    static final class SpokenAlert {
        final String key;
        final String label;
        final boolean safety;

        SpokenAlert(String key, String label, boolean safety) {
            this.key = key;
            this.label = label;
            this.safety = safety;
        }
    }

    static final SpokenAlert[] SPOKEN_ALERTS = {
            new SpokenAlert("byd_report_toggle", "Safety Alert Broadcast (Master)", true),
            new SpokenAlert("byd_seatbelt_toggle", "Seatbelt Reminder", true),
            new SpokenAlert("byd_door_toggle", "Door Unlocked", true),
            new SpokenAlert("byd_park_toggle", "Parking Brake", true),
            new SpokenAlert("byd_leave_toggle", "Vehicle Not in Park", true),
            new SpokenAlert("byd_start_toggle", "Power / Start Failure", true),
            new SpokenAlert("byd_key_power_toggle", "Key Battery Low", false),
            new SpokenAlert("byd_night_run_toggle", "Night Light Reminder", false),
            new SpokenAlert("byd_uncheck_key_toggle", "No Key Detected", false),
            new SpokenAlert("dms_waring_tips", "Driver Monitoring Voice Tips", false),
    };

    private static final Map<String, SpokenAlert> ALERT_BY_KEY = new LinkedHashMap<>();
    static {
        for (SpokenAlert a : SPOKEN_ALERTS) ALERT_BY_KEY.put(a.key, a);
    }

    static SpokenAlert findSpokenAlert(String key) {
        return key == null ? null : ALERT_BY_KEY.get(key);
    }

    /** Build a safe single-setting shell command for local ADB, or null if key is unknown. */
    static String spokenAlertPutCommand(String key, boolean on) {
        if (findSpokenAlert(key) == null) return null;
        return "settings put system " + key + " " + (on ? 1 : 0);
    }

    /** Convert AudioManager volume index + max into 0..100 percent. */
    static int volumePct(int cur, int max) {
        if (max <= 0 || cur < 0) return -1;
        return Math.max(0, Math.min(100, Math.round(cur * 100f / max)));
    }

    /** Convert 0..100 percent into AudioManager volume index (0..max). */
    static int volumeStep(int pct, int max) {
        if (max <= 0) return 0;
        int p = Math.max(0, Math.min(100, pct));
        return Math.round(p * max / 100f);
    }
}
