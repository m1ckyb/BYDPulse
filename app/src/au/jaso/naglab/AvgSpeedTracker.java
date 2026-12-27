package au.jaso.naglab;

/**
 * Pure-Java live Average Speed Zone tracker with hybrid GPS + car speed/odometer distance
 * integration so tracking continues accurately inside tunnels (NorthConnex, M4, M5 East, M8)
 * when GPS signal drops out.
 */
final class AvgSpeedTracker {

    static final int STATUS_OK = 0;    // average <= limit - 2 km/h
    static final int STATUS_WARN = 1;  // within 2 km/h of limit
    static final int STATUS_OVER = 2;  // average > limit

    static final double ENTRY_RADIUS_M = 180.0;
    static final double EXIT_APPROACH_M = 150.0;
    static final double EXIT_PASS_RADIUS_M = 45.0;
    static final double MAX_BEARING_DIFF_DEG = 65.0;
    static final double MIN_ENTRY_SPEED_KMH = 15.0;
    static final double MAX_VALID_SPEED_KMH = 220.0;
    static final long IDLE_TIMEOUT_MS = 10 * 60_000L;
    static final long REENTRY_COOLDOWN_MS = 45_000L;

    static final class Snapshot {
        static final Snapshot INACTIVE = new Snapshot(
                false, false, "", false, 0, 0, 0, 0, 0, 0, 0, STATUS_OK);

        final boolean active;
        final boolean simulated;
        final String label;
        final boolean allVehicles;
        final int limitKmh;
        final double avgKmh;
        final double travelledKm;
        final double totalKm;
        final double remainingKm;
        final double targetMaxKmh;
        final long elapsedSec;
        final int status;

        Snapshot(boolean active, boolean simulated, String label, boolean allVehicles,
                 int limitKmh, double avgKmh, double travelledKm, double totalKm,
                 double remainingKm, double targetMaxKmh, long elapsedSec, int status) {
            this.active = active;
            this.simulated = simulated;
            this.label = label;
            this.allVehicles = allVehicles;
            this.limitKmh = limitKmh;
            this.avgKmh = avgKmh;
            this.travelledKm = travelledKm;
            this.totalKm = totalKm;
            this.remainingKm = remainingKm;
            this.targetMaxKmh = targetMaxKmh;
            this.elapsedSec = elapsedSec;
            this.status = status;
        }
    }

    private final AvgSpeedZones.Zone[] zones;
    private AvgSpeedZones.Zone activeZone;
    private boolean activeAToB;
    private boolean demoMode;
    private long startMs;
    private long lastTickMs;
    private long idleSinceMs;
    private double integratedKm;
    private double minExitDistM = Double.MAX_VALUE;
    private String lastExitedId;
    private long lastExitedMs;
    private Snapshot latest = Snapshot.INACTIVE;

    AvgSpeedTracker() {
        this(AvgSpeedZones.NSW);
    }

    AvgSpeedTracker(AvgSpeedZones.Zone[] zones) {
        this.zones = zones != null ? zones : AvgSpeedZones.NSW;
    }

    synchronized Snapshot snapshot() {
        return latest;
    }

    synchronized boolean isActive() {
        return activeZone != null;
    }

    synchronized boolean isDemo() {
        return demoMode && activeZone != null;
    }

    /** Manually dismiss / stop tracking the current zone (or demo). */
    synchronized void dismiss(long nowMs) {
        if (activeZone != null) {
            lastExitedId = activeZone.id;
            lastExitedMs = nowMs;
        }
        clearState();
    }

    /** Start a Park-safe live demo run through Hume Hwy: Gundagai -> Coolac (16 km, 110 km/h). */
    synchronized Snapshot startDemo(long nowMs) {
        activeZone = zones.length > 1 ? zones[1] : zones[0];
        activeAToB = true;
        demoMode = true;
        startMs = nowMs;
        lastTickMs = nowMs;
        idleSinceMs = 0L;
        integratedKm = 0.0;
        minExitDistM = Double.MAX_VALUE;
        latest = buildSnapshot(nowMs, 108.0);
        return latest;
    }

    /**
     * Periodic tick (call ~every 1 s from NagService).
     *
     * @param nowMs      monotonic elapsedRealtime ms
     * @param enabled    user toggle for Average Speed Tracker
     * @param speedKmh   car's native speed in km/h (NaN if unknown)
     * @param odoKm      car's native odometer in km (NaN if unknown)
     * @param hasGps     true if a recent (< 15 s) GPS fix is available
     * @param lat        GPS latitude
     * @param lon        GPS longitude
     * @param hasBearing true if GPS bearing is valid
     * @param bearingDeg GPS heading in degrees (0..360)
     */
    synchronized Snapshot tick(long nowMs, boolean enabled, double speedKmh, double odoKm,
                               boolean hasGps, double lat, double lon,
                               boolean hasBearing, double bearingDeg) {
        if (demoMode && activeZone != null) {
            long dtMs = Math.max(0L, Math.min(5_000L, nowMs - lastTickMs));
            lastTickMs = nowMs;
            double sec = (nowMs - startMs) / 1000.0;
            // Realistic demo profile: starts 108 km/h, creeps to 114 km/h (over!), then settles to 105 km/h
            double simSpeed = sec < 8.0 ? 108.0 : (sec < 18.0 ? 114.5 : 104.0);
            // Accelerate distance 12x in demo so progress bar visibly advances in ~30 s
            integratedKm += (simSpeed * (dtMs / 3_600_000.0)) * 12.0;
            if (integratedKm >= activeZone.distanceKm) {
                clearState();
                return latest;
            }
            latest = buildSnapshot(nowMs, simSpeed);
            return latest;
        }

        if (!enabled) {
            if (activeZone != null) clearState();
            return latest;
        }

        double spd = (Double.isNaN(speedKmh) || speedKmh < 0) ? 0.0 : Math.min(MAX_VALID_SPEED_KMH, speedKmh);

        // 1. Not currently in a zone: check GPS against all NSW entry gantries
        if (activeZone == null) {
            if (!hasGps || spd < MIN_ENTRY_SPEED_KMH) {
                latest = Snapshot.INACTIVE;
                return latest;
            }
            for (AvgSpeedZones.Zone z : zones) {
                if (z.id.equals(lastExitedId) && (nowMs - lastExitedMs) < REENTRY_COOLDOWN_MS) {
                    continue;
                }
                if (matchesEntry(z, true, lat, lon, hasBearing, bearingDeg)) {
                    enterZone(z, true, nowMs, odoKm, spd);
                    return latest;
                }
                if (z.bidirectional && matchesEntry(z, false, lat, lon, hasBearing, bearingDeg)) {
                    enterZone(z, false, nowMs, odoKm, spd);
                    return latest;
                }
            }
            latest = Snapshot.INACTIVE;
            return latest;
        }

        // 2. Active in a zone: integrate distance smoothly from 1 s speed (tunnel-safe; avoids 1 km integer odo spikes)
        long dtMs = Math.max(0L, Math.min(10_000L, nowMs - lastTickMs));
        lastTickMs = nowMs;
        integratedKm += spd * (dtMs / 3_600_000.0);

        // Idle / parked timeout
        if (spd < 1.0) {
            if (idleSinceMs == 0L) idleSinceMs = nowMs;
            else if (nowMs - idleSinceMs >= IDLE_TIMEOUT_MS) {
                dismiss(nowMs);
                return latest;
            }
        } else {
            idleSinceMs = 0L;
        }

        // Exit condition A: GPS physically passed exit gantry (<= 45 m, or passed closest approach within 150 m)
        double minExitKm = Math.min(1.0, activeZone.distanceKm * 0.35);
        if (hasGps && integratedKm >= minExitKm) {
            double distToExit = AvgSpeedZones.haversineMeters(
                    lat, lon, activeZone.exitLat(activeAToB), activeZone.exitLon(activeAToB));
            if (distToExit <= EXIT_PASS_RADIUS_M) {
                dismiss(nowMs);
                return latest;
            }
            if (distToExit <= EXIT_APPROACH_M) {
                if (distToExit < minExitDistM) {
                    minExitDistM = distToExit;
                } else if (distToExit > minExitDistM + 15.0) {
                    dismiss(nowMs);
                    return latest;
                }
            } else if (minExitDistM <= EXIT_APPROACH_M) {
                dismiss(nowMs);
                return latest;
            }
        }

        // Exit condition B: Tunnel / GPS-loss fallback once distance exceeds corridor length + 0.4 km
        if (integratedKm >= activeZone.distanceKm + 0.4) {
            dismiss(nowMs);
            return latest;
        }

        latest = buildSnapshot(nowMs, spd);
        return latest;
    }

    private boolean matchesEntry(AvgSpeedZones.Zone z, boolean aToB,
                                 double lat, double lon, boolean hasBearing, double bearingDeg) {
        double distM = AvgSpeedZones.haversineMeters(lat, lon, z.entryLat(aToB), z.entryLon(aToB));
        if (distM > ENTRY_RADIUS_M) return false;
        if (hasBearing) {
            double diff = AvgSpeedZones.angleDiffDeg(bearingDeg, z.corridorBearing(aToB));
            return diff <= MAX_BEARING_DIFF_DEG;
        }
        return true;
    }

    private void enterZone(AvgSpeedZones.Zone z, boolean aToB, long nowMs, double odoKm, double spd) {
        activeZone = z;
        activeAToB = aToB;
        demoMode = false;
        startMs = nowMs;
        lastTickMs = nowMs;
        idleSinceMs = 0L;
        integratedKm = 0.0;
        minExitDistM = Double.MAX_VALUE;
        latest = buildSnapshot(nowMs, spd);
    }

    private void clearState() {
        activeZone = null;
        demoMode = false;
        startMs = 0L;
        lastTickMs = 0L;
        idleSinceMs = 0L;
        integratedKm = 0.0;
        minExitDistM = Double.MAX_VALUE;
        latest = Snapshot.INACTIVE;
    }

    private Snapshot buildSnapshot(long nowMs, double currentSpeedKmh) {
        long elapsedMs = Math.max(0L, nowMs - startMs);
        double elapsedHr = elapsedMs / 3_600_000.0;
        double avgKmh = (demoMode)
                ? (elapsedHr > 0.0005 ? (integratedKm / 12.0) / elapsedHr : currentSpeedKmh)
                : (elapsedMs >= 5_000L && integratedKm > 0.02 ? integratedKm / elapsedHr : currentSpeedKmh);
        double remainingKm = Math.max(0.0, activeZone.distanceKm - integratedKm);

        // Max speed allowed over the remaining distance to finish at exactly limitKmh:
        // totalAllowedHr = totalKm / limitKmh; remainingHr = totalAllowedHr - elapsedHr_effective
        double effectiveElapsedHr = demoMode ? (integratedKm / Math.max(1.0, avgKmh)) : elapsedHr;
        double totalAllowedHr = activeZone.distanceKm / (double) activeZone.limitKmh;
        double remHr = totalAllowedHr - effectiveElapsedHr;
        double targetMax;
        if (remainingKm <= 0.05) {
            targetMax = activeZone.limitKmh;
        } else if (remHr <= 0.001) {
            targetMax = Math.max(40.0, activeZone.limitKmh - 20.0);
        } else {
            targetMax = Math.max(40.0, Math.min(activeZone.limitKmh + 5.0, remainingKm / remHr));
        }

        int status;
        if (avgKmh > activeZone.limitKmh + 0.3) status = STATUS_OVER;
        else if (avgKmh >= activeZone.limitKmh - 2.0) status = STATUS_WARN;
        else status = STATUS_OK;

        return new Snapshot(
                true,
                demoMode,
                activeZone.label(activeAToB),
                activeZone.allVehicles,
                activeZone.limitKmh,
                avgKmh,
                integratedKm,
                activeZone.distanceKm,
                remainingKm,
                targetMax,
                elapsedMs / 1000L,
                status);
    }
}
