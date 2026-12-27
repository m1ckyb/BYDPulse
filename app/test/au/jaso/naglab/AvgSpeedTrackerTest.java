package au.jaso.naglab;

/** Pure-Java unit tests for AvgSpeedZones and AvgSpeedTracker (including tunnel-safe tracking). */
public class AvgSpeedTrackerTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        // 1. Dataset sanity check
        check(AvgSpeedZones.NSW.length >= 20, "at least 20 NSW corridors");
        for (AvgSpeedZones.Zone z : AvgSpeedZones.NSW) {
            check(z.limitKmh >= 60 && z.limitKmh <= 110, "valid limit for " + z.id);
            check(z.distanceKm >= 2.0 && z.distanceKm <= 100.0, "valid length for " + z.id);
            double d = AvgSpeedZones.haversineMeters(z.latA, z.lonA, z.latB, z.lonB);
            check(d > 1000.0, "endpoints separated for " + z.id);
        }

        // 2. Bearing & angleDiff math
        check(Math.abs(AvgSpeedZones.angleDiffDeg(355, 5) - 10.0) < 0.01, "wrap-around angle diff");
        check(Math.abs(AvgSpeedZones.angleDiffDeg(10, 190) - 180.0) < 0.01, "opposite heading diff");

        // 3. Entry detection with bearing filter (Hume Hwy: Gundagai -> Coolac)
        AvgSpeedZones.Zone gundagaiCoolac = AvgSpeedZones.NSW[1];
        AvgSpeedTracker tr = new AvgSpeedTracker();
        double nbBearing = gundagaiCoolac.corridorBearing(true);
        double sbBearing = gundagaiCoolac.corridorBearing(false);

        // Opposite heading at Gundagai entry must NOT trigger A->B
        AvgSpeedTracker.Snapshot s = tr.tick(1000, true, 105, 5000.0,
                true, gundagaiCoolac.latA, gundagaiCoolac.lonA, true, sbBearing);
        check(!s.active, "wrong heading must not trigger entry");

        // Matching heading at Gundagai entry MUST trigger A->B
        s = tr.tick(2000, true, 105, 5000.0,
                true, gundagaiCoolac.latA, gundagaiCoolac.lonA, true, nbBearing);
        check(s.active, "matching heading triggers entry");
        check(s.limitKmh == 110, "limit 110");
        check(s.label.contains("Gundagai → Coolac"), "direction label");

        // 4. Tunnel-safe speed integration (GPS lost = false) for 60 seconds at 115 km/h -> OVER
        long t = 2000;
        for (int i = 0; i < 60; i++) {
            t += 1000;
            s = tr.tick(t, true, 115.0, Double.NaN, false, 0, 0, false, 0);
        }
        check(s.active, "still active with GPS lost");
        check(Math.abs(s.avgKmh - 115.0) < 1.0, "avg speed ~115 km/h (got " + s.avgKmh + ")");
        check(s.status == AvgSpeedTracker.STATUS_OVER, "status OVER at 115 in 110 zone");
        check(s.targetMaxKmh < 110.0, "target speed below limit when over (" + s.targetMaxKmh + ")");

        // 5. Slow down to 100 km/h for 120 seconds -> average drops below 108 -> OK
        for (int i = 0; i < 120; i++) {
            t += 1000;
            s = tr.tick(t, true, 100.0, Double.NaN, false, 0, 0, false, 0);
        }
        check(s.active, "still active after slowdown");
        check(s.avgKmh < 108.0, "avg dropped below 108 (got " + s.avgKmh + ")");
        check(s.status == AvgSpeedTracker.STATUS_OK, "status OK after slowdown");

        // 6. Exit gantry detection (Coolac)
        t += 1000;
        s = tr.tick(t, true, 100.0, Double.NaN, true, gundagaiCoolac.latB, gundagaiCoolac.lonB, true, nbBearing);
        check(!s.active, "exit gantry clears zone");

        // 7. Re-entry cooldown prevents immediate bounce at exit gantry
        t += 2000;
        s = tr.tick(t, true, 100.0, Double.NaN, true, gundagaiCoolac.latB, gundagaiCoolac.lonB, true, sbBearing);
        check(!s.active, "cooldown blocks immediate re-entry");

        // 8. Demo mode works while parked
        s = tr.startDemo(t + 10_000);
        check(s.active && s.simulated, "demo starts active");
        tr.dismiss(t + 11_000);
        check(!tr.isActive(), "dismiss stops demo");

        // 9. One-way zone (Federal Hwy: Goulburn -> Collector) must NOT trigger in reverse
        AvgSpeedZones.Zone fed = null;
        for (AvgSpeedZones.Zone z : AvgSpeedZones.NSW) {
            if ("federal_goulburn_collector".equals(z.id)) { fed = z; break; }
        }
        check(fed != null && !fed.bidirectional, "federal hwy one-way present");
        AvgSpeedTracker trFed = new AvgSpeedTracker(new AvgSpeedZones.Zone[]{ fed });
        s = trFed.tick(1000, true, 105, Double.NaN, true, fed.latB, fed.lonB, true, fed.corridorBearing(false));
        check(!s.active, "one-way zone must not trigger in reverse");
        s = trFed.tick(2000, true, 105, Double.NaN, true, fed.latA, fed.lonA, true, fed.corridorBearing(true));
        check(s.active, "one-way zone triggers in forward direction");

        // 10. Nearest summary diagnostic
        String near = AvgSpeedZones.nearestSummary(-34.272523, 150.714084);
        check(near.contains("Picton Rd"), "nearestSummary finds Picton Rd (got " + near + ")");

        System.out.println("AvgSpeedTrackerTest: ok");
    }
}
