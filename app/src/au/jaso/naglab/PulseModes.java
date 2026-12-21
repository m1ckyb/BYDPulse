package au.jaso.naglab;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Car Modes state, 4-digit Owner PIN, auto-timer, Car Wash restore snapshot,
 * and Valet / Kids / Guest session telemetry (max speed, distance, doors opened, volume cap).
 */
final class PulseModes {
    static final int MODE_NONE = 0;
    static final int MODE_CAR_WASH = 1;
    static final int MODE_SCREEN_CLEAN = 2;
    static final int MODE_VALET = 3;

    private static final String KEY_PIN = "pulse_owner_pin";

    static volatile int activeMode = MODE_NONE;
    static volatile long endsAtMs = 0L;

    // Car Wash restore snapshot
    static volatile int washPriorRecirc = -1;
    static volatile int washPriorMirrors = -1;

    // Valet / Kids / Guest session log
    static volatile float maxSpeedKmh = 0f;
    static volatile float startOdoKm = Float.NaN;
    static volatile float distanceKm = 0f;
    static volatile int doorsOpened = 0;
    static volatile int lastDoorMask = 0;

    private PulseModes() {}

    static String modeName(int mode) {
        switch (mode) {
            case MODE_CAR_WASH: return "Car Wash Mode";
            case MODE_SCREEN_CLEAN: return "Screen Clean Mode";
            case MODE_VALET: return "Valet / Guest Mode";
            default: return "None";
        }
    }

    static boolean hasPin(Context c) {
        String p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(KEY_PIN, "");
        return p != null && p.length() >= 4;
    }

    static boolean checkPin(Context c, String entered) {
        String saved = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(KEY_PIN, "");
        return saved != null && !saved.isEmpty() && saved.equals(entered);
    }

    static void setPin(Context c, String pin) {
        SharedPreferences.Editor e = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit();
        if (pin == null || pin.trim().isEmpty()) e.remove(KEY_PIN);
        else e.putString(KEY_PIN, pin.trim());
        e.apply();
    }

    static void startSession(int mode, int timerMinutes) {
        activeMode = mode;
        endsAtMs = timerMinutes > 0 ? (SystemClock.elapsedRealtime() + timerMinutes * 60_000L) : 0L;
        maxSpeedKmh = 0f;
        distanceKm = 0f;
        doorsOpened = 0;
        Trips.Reading r = NagService.live;
        startOdoKm = (r != null && r.odo > 0) ? (float) r.odo : Float.NaN;
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        lastDoorMask = t != null ? t.doorMask : 0;
    }

    static String endSessionSummary() {
        String name = modeName(activeMode);
        String out = String.format(Locale.US, "%s ended · Max %.0f km/h · %.1f km · %d door%s opened",
                name, maxSpeedKmh, distanceKm, doorsOpened, doorsOpened == 1 ? "" : "s");
        activeMode = MODE_NONE;
        endsAtMs = 0L;
        return out;
    }

    static void tickTelemetry(Context c) {
        if (activeMode == MODE_NONE) return;
        Trips.Reading r = NagService.live;
        if (r != null) {
            if (!Float.isNaN(r.speed) && r.speed > maxSpeedKmh) maxSpeedKmh = r.speed;
            if (r.odo > 0) {
                if (Float.isNaN(startOdoKm)) startOdoKm = (float) r.odo;
                float d = (float) r.odo - startOdoKm;
                if (d >= 0f && d < 5000f) distanceKm = d;
            }
        }
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null) {
            int newlyOpened = t.doorMask & ~lastDoorMask;
            if (newlyOpened != 0) doorsOpened += Integer.bitCount(newlyOpened);
            lastDoorMask = t.doorMask;
        }
    }

    static String remainingTimerText() {
        if (endsAtMs <= 0L) return "";
        long rem = endsAtMs - SystemClock.elapsedRealtime();
        if (rem <= 0L) return "Timer done";
        long mins = (rem + 59_999L) / 60_000L;
        if (mins < 60) return mins + " min left";
        return (mins / 60) + "h " + (mins % 60) + "m left";
    }

    static boolean isTimerExpired() {
        return endsAtMs > 0L && SystemClock.elapsedRealtime() >= endsAtMs;
    }

    /** Prompts for the 4-digit Owner PIN if set; runs onUnlocked immediately when no PIN is configured. */
    static void requirePin(Context c, String title, Runnable onUnlocked) {
        if (!hasPin(c)) {
            onUnlocked.run();
            return;
        }
        final EditText input = new EditText(c);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        input.setHint("Enter Owner PIN");
        input.setGravity(Gravity.CENTER);
        input.setTextSize(22);

        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(input)
                .setPositiveButton("Unlock", (d, w) -> {
                    if (checkPin(c, input.getText().toString().trim())) {
                        onUnlocked.run();
                    } else {
                        Toast.makeText(c, "Incorrect PIN", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Dialog to set, change, or clear the 4-digit Owner PIN. */
    static void showPinSetupDialog(Context c, Runnable onChanged) {
        final EditText input = new EditText(c);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        input.setHint("4–8 digits");
        input.setGravity(Gravity.CENTER);
        input.setTextSize(22);

        AlertDialog.Builder b = new AlertDialog.Builder(c)
                .setTitle(hasPin(c) ? "Change Owner PIN" : "Set Owner PIN")
                .setMessage("Protects exiting Valet, Kids, Guest, and Away modes.")
                .setView(input)
                .setPositiveButton("Save PIN", (d, w) -> {
                    String val = input.getText().toString().trim();
                    if (val.length() < 4) {
                        Toast.makeText(c, "PIN must be at least 4 digits", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    setPin(c, val);
                    Toast.makeText(c, "Owner PIN saved", Toast.LENGTH_SHORT).show();
                    if (onChanged != null) onChanged.run();
                })
                .setNegativeButton("Cancel", null);
        if (hasPin(c)) {
            b.setNeutralButton("Clear PIN", (d, w) -> {
                setPin(c, null);
                Toast.makeText(c, "Owner PIN cleared", Toast.LENGTH_SHORT).show();
                if (onChanged != null) onChanged.run();
            });
        }
        b.show();
    }
}
