package au.jaso.naglab;

import java.util.Locale;

/**
 * Pure-Java state machines for BYD Pulse smart cabin & driving helpers:
 * - Auto-Recirculate on high outside PM2.5 (>= 50 -> Recirc, <= 35 for 30 s -> Fresh Air)
 * - Live TPMS puncture / drop alert (< 34 PSI or > 4 PSI below highest tyre, 5 min cooldown)
 * - Arrival trip summary trigger (non-Park -> Park after >= 1.0 km)
 * - Headlight-linked screen dimming (with 5 s bright-restore debounce + manual Night Dim priority)
 */
final class CabinSmart {
    // ---- 1. Auto-Recirculate on High Outside PM2.5 ----
    static final int PM25_HIGH = 50;
    static final int PM25_CLEAR = 35;
    static final long PM25_CLEAR_HOLD_MS = 30_000L;
    static final long PM25_MIN_GAP_MS = 15_000L;

    static final int RECIRC_NOOP = 0, RECIRC_ON = 1, RECIRC_OFF = 2;

    private boolean autoRecircActive;
    private long clearSinceMs = Long.MIN_VALUE;
    private long lastRecircCmdMs = Long.MIN_VALUE;

    synchronized int evalPm25Recirc(long nowMs, boolean enabled, int acOn, int curCycleMode, int pm25Out) {
        if (!enabled) {
            autoRecircActive = false;
            clearSinceMs = Long.MIN_VALUE;
            return RECIRC_NOOP;
        }
        if (acOn != 1 || pm25Out < 0) return RECIRC_NOOP;
        if (lastRecircCmdMs != Long.MIN_VALUE && nowMs - lastRecircCmdMs < PM25_MIN_GAP_MS) {
            return RECIRC_NOOP;
        }
        if (pm25Out >= PM25_HIGH) {
            clearSinceMs = Long.MIN_VALUE;
            if (curCycleMode == 0) { // currently Fresh Air -> switch to Recirc
                autoRecircActive = true;
                lastRecircCmdMs = nowMs;
                return RECIRC_ON;
            }
            return RECIRC_NOOP;
        }
        if (autoRecircActive) {
            if (curCycleMode == 0) {
                // Driver manually switched back to Fresh Air
                autoRecircActive = false;
                clearSinceMs = Long.MIN_VALUE;
                return RECIRC_NOOP;
            }
            if (pm25Out <= PM25_CLEAR) {
                if (clearSinceMs == Long.MIN_VALUE) {
                    clearSinceMs = nowMs;
                    return RECIRC_NOOP;
                }
                if (nowMs - clearSinceMs >= PM25_CLEAR_HOLD_MS) {
                    autoRecircActive = false;
                    clearSinceMs = Long.MIN_VALUE;
                    lastRecircCmdMs = nowMs;
                    return RECIRC_OFF;
                }
            } else {
                clearSinceMs = Long.MIN_VALUE;
            }
        }
        return RECIRC_NOOP;
    }

    synchronized boolean isAutoRecircActive() {
        return autoRecircActive;
    }

    // ---- 2. Live TPMS Puncture / Drop Alert ----
    static final float TPMS_LOW_PSI = 34.0f;
    static final float TPMS_DROP_PSI = 4.0f;
    static final long TPMS_COOLDOWN_MS = 5 * 60_000L;
    private static final String[] TYRE_NAMES = {"Front Left", "Front Right", "Rear Left", "Rear Right"};

    private final long[] lastAlertMs = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
    private final float[] lastAlertPsi = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};

    /** Returns an alert message when any tyre drops below 34 PSI or >4 PSI below the highest tyre, else null. */
    synchronized String checkTpmsAlert(long nowMs, float rawFl, float rawFr, float rawRl, float rawRr) {
        return checkTpmsAlert(nowMs, rawFl, rawFr, rawRl, rawRr, PulseFeatures.TYRE_UNIT_AUTO);
    }

    /** Returns an alert message formatted in the car's/user's tyre unit (Auto / PSI / BAR / kPa). */
    synchronized String checkTpmsAlert(long nowMs, float rawFl, float rawFr, float rawRl, float rawRr, int prefUnit) {
        float[] raws = {rawFl, rawFr, rawRl, rawRr};
        float[] psi = {
                PulseFeatures.tyrePsi(rawFl), PulseFeatures.tyrePsi(rawFr),
                PulseFeatures.tyrePsi(rawRl), PulseFeatures.tyrePsi(rawRr)
        };
        float maxPsi = Float.NaN;
        for (float p : psi) {
            if (!Float.isNaN(p) && p > 0f && (Float.isNaN(maxPsi) || p > maxPsi)) maxPsi = p;
        }
        if (Float.isNaN(maxPsi)) return null;

        int worstIdx = -1;
        float worstPsi = Float.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            float p = psi[i];
            if (Float.isNaN(p) || p <= 0f) continue;
            boolean low = p < TPMS_LOW_PSI;
            boolean drop = (maxPsi - p) > TPMS_DROP_PSI;
            if (low || drop) {
                boolean cooledDown = lastAlertMs[i] == Long.MIN_VALUE || (nowMs - lastAlertMs[i] >= TPMS_COOLDOWN_MS);
                boolean droppedFurther = !Float.isNaN(lastAlertPsi[i]) && (lastAlertPsi[i] - p >= 2.0f);
                if ((cooledDown || droppedFurther) && p < worstPsi) {
                    worstPsi = p;
                    worstIdx = i;
                }
            }
        }
        if (worstIdx < 0) return null;
        lastAlertMs[worstIdx] = nowMs;
        lastAlertPsi[worstIdx] = worstPsi;
        return "Low Tyre: " + TYRE_NAMES[worstIdx] + " " + PulseFeatures.tyreText(raws[worstIdx], prefUnit);
    }

    // ---- 3. Arrival Trip Summary Pill ----
    private int lastGear = -1;

    /** Returns a formatted arrival summary ONCE when transitioning from non-Park to Park after >= 1.0 km. */
    synchronized String checkArrivalSummary(int gear, float tripKm, float tripKwh, int tripMin) {
        int prev = lastGear;
        if (gear >= 0) lastGear = gear;
        if (prev < 0 || prev == Trips.GEAR_P || gear != Trips.GEAR_P) return null;
        if (Float.isNaN(tripKm) || tripKm < 1.0f) return null;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "Trip complete · %.1f km", tripKm));
        if (!Float.isNaN(tripKwh) && tripKwh > 0.05f) {
            float eff = tripKwh * 100f / tripKm;
            if (eff > 3f && eff < 80f) {
                sb.append(String.format(Locale.US, " · %.1f kWh/100km", eff));
            }
        }
        if (tripMin > 0) sb.append(" · ").append(tripMin).append(" min");
        return sb.toString();
    }

    // ---- 4. Headlight-Linked Screen Dimming + Manual Night Highway Dim (5%) ----
    static final int NIGHT_HIGHWAY_PCT = 5;
    static final int HEADLIGHT_DIM_PCT = 25;
    static final long LAMP_OFF_DEBOUNCE_MS = 5_000L;

    private boolean manualNightDim;
    private int priorManualPct = 70;
    private boolean headlightDimActive;
    private int priorDayPct = 75;
    private long lampsOffSinceMs = Long.MIN_VALUE;

    /** Toggle manual Night Highway Dim (5%). Returns target screen brightness percent (5..100). */
    synchronized int toggleManualNightDim(int curPct) {
        if (!manualNightDim) {
            if (curPct > NIGHT_HIGHWAY_PCT && curPct <= 100) priorManualPct = curPct;
            manualNightDim = true;
            return NIGHT_HIGHWAY_PCT;
        }
        manualNightDim = false;
        return Math.max(PulseExtras.MIN_BRIGHTNESS_PCT, Math.min(100, priorManualPct));
    }

    synchronized boolean isManualNightDim() {
        return manualNightDim;
    }

    synchronized int priorManualPct() {
        return priorManualPct;
    }

    /**
     * Evaluate headlight-linked screen dimming. Returns target brightness percent (5..100), or -1 if no change.
     * Respects manual Night Highway Dim so it never overrides an explicit 5% dim.
     */
    synchronized int evalHeadlightDim(long nowMs, boolean enabled, boolean lampsOn, int curPct) {
        if (!enabled || manualNightDim) {
            lampsOffSinceMs = Long.MIN_VALUE;
            return -1;
        }
        if (lampsOn) {
            lampsOffSinceMs = Long.MIN_VALUE;
            if (!headlightDimActive) {
                if (curPct > HEADLIGHT_DIM_PCT && curPct <= 100) priorDayPct = curPct;
                headlightDimActive = true;
                return (curPct < 0 || curPct > HEADLIGHT_DIM_PCT) ? HEADLIGHT_DIM_PCT : -1;
            }
            return -1;
        }
        if (headlightDimActive) {
            if (lampsOffSinceMs == Long.MIN_VALUE) {
                lampsOffSinceMs = nowMs;
                return -1;
            }
            if (nowMs - lampsOffSinceMs >= LAMP_OFF_DEBOUNCE_MS) {
                headlightDimActive = false;
                lampsOffSinceMs = Long.MIN_VALUE;
                return Math.max(PulseExtras.MIN_BRIGHTNESS_PCT, Math.min(100, priorDayPct));
            }
        }
        return -1;
    }

    // ---- 5. Quick "Cabin Refresh" / Rapid Defog Routine (2-min auto-restore) ----
    static final long CABIN_REFRESH_MS = 120_000L;
    static final int CABIN_REFRESH_FAN = 6;

    static final class CabinRefreshSnapshot {
        final int acOn;        // 1=on, 0=off, -1=unknown
        final int frontDef;    // 1=on, 0=off, -1=unknown
        final int rearDef;     // 1=on, 0=off, -1=unknown
        final int windLevel;   // 0..7 or -1=unknown
        final int cycleMode;   // 1=recirc, 0=fresh, -1=unknown

        CabinRefreshSnapshot(int acOn, int frontDef, int rearDef, int windLevel, int cycleMode) {
            this.acOn = acOn;
            this.frontDef = frontDef;
            this.rearDef = rearDef;
            this.windLevel = windLevel;
            this.cycleMode = cycleMode;
        }
    }

    private boolean cabinRefreshActive;
    private long cabinRefreshUntilMs = Long.MIN_VALUE;
    private CabinRefreshSnapshot cabinRefreshPrior;

    synchronized boolean isCabinRefreshActive() {
        return cabinRefreshActive;
    }

    synchronized int cabinRefreshRemainingSec(long nowMs) {
        if (!cabinRefreshActive || cabinRefreshUntilMs == Long.MIN_VALUE) return 0;
        long rem = cabinRefreshUntilMs - nowMs;
        return rem > 0 ? (int) ((rem + 999L) / 1000L) : 0;
    }

    /** Starts Cabin Refresh and saves the prior state. Returns true if started (false if already active). */
    synchronized boolean startCabinRefresh(long nowMs, CabinRefreshSnapshot prior) {
        if (cabinRefreshActive) return false;
        cabinRefreshActive = true;
        cabinRefreshUntilMs = nowMs + CABIN_REFRESH_MS;
        cabinRefreshPrior = prior != null ? prior : new CabinRefreshSnapshot(1, 0, 0, 2, 0);
        return true;
    }

    /** Cancels Cabin Refresh early and returns the saved snapshot to restore, or null if not active. */
    synchronized CabinRefreshSnapshot stopCabinRefresh() {
        if (!cabinRefreshActive) return null;
        cabinRefreshActive = false;
        cabinRefreshUntilMs = Long.MIN_VALUE;
        CabinRefreshSnapshot snap = cabinRefreshPrior;
        cabinRefreshPrior = null;
        return snap;
    }

    /** Returns the saved snapshot to restore once the 2-min timer expires, else null. */
    synchronized CabinRefreshSnapshot checkCabinRefreshExpiry(long nowMs) {
        if (!cabinRefreshActive || cabinRefreshUntilMs == Long.MIN_VALUE) return null;
        if (nowMs < cabinRefreshUntilMs) return null;
        return stopCabinRefresh();
    }
}
