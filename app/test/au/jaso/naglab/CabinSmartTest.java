package au.jaso.naglab;

public final class CabinSmartTest {
    private static int fails;

    public static void main(String[] args) {
        // 1. Auto-Recirculate on high outside PM2.5
        CabinSmart cs = new CabinSmart();
        // Disabled -> no-op
        eq(cs.evalPm25Recirc(1_000, false, 1, 0, 80), CabinSmart.RECIRC_NOOP);
        // Enabled, A/C on, Fresh Air (0), PM2.5 >= 50 -> RECIRC_ON
        eq(cs.evalPm25Recirc(1_000, true, 1, 0, 55), CabinSmart.RECIRC_ON);
        eq(cs.isAutoRecircActive(), true);
        // Still high -> no-op
        eq(cs.evalPm25Recirc(20_000, true, 1, 1, 60), CabinSmart.RECIRC_NOOP);
        // Drops to 40 (still above clear threshold 35) -> stays recirc
        eq(cs.evalPm25Recirc(40_000, true, 1, 1, 40), CabinSmart.RECIRC_NOOP);
        // Drops to 30 -> starts 30 s hold timer
        eq(cs.evalPm25Recirc(50_000, true, 1, 1, 30), CabinSmart.RECIRC_NOOP);
        eq(cs.evalPm25Recirc(75_000, true, 1, 1, 30), CabinSmart.RECIRC_NOOP);
        // After 30 s clear -> switches back to Fresh Air (RECIRC_OFF)
        eq(cs.evalPm25Recirc(81_000, true, 1, 1, 28), CabinSmart.RECIRC_OFF);
        eq(cs.isAutoRecircActive(), false);
        // Already manually on Recirc (1) when PM2.5 is high -> does NOT auto-switch off later
        eq(cs.evalPm25Recirc(100_000, true, 1, 1, 60), CabinSmart.RECIRC_NOOP);
        eq(cs.evalPm25Recirc(150_000, true, 1, 1, 10), CabinSmart.RECIRC_NOOP);

        // 2. Live TPMS Puncture / Drop Alert (BYD tenths-of-PSI: 410f..412f = 41.0..41.2 PSI; tenths-of-BAR: 29f = 2.9 BAR)
        eq(cs.checkTpmsAlert(10_000, 410f, 412f, 408f, 410f), null);
        // Normal BAR car (2.9 BAR = 42.1 PSI) must NOT false-alert!
        eq(cs.checkTpmsAlert(12_000, 29f, 29f, 29f, 29f), null);
        // Drop FL to 31.8 PSI (318 tenths-of-PSI) -> immediate alert
        eq(cs.checkTpmsAlert(15_000, 318f, 412f, 408f, 410f), "Low Tyre: Front Left 31.8 PSI");
        // Within 5 min cooldown at same pressure -> suppressed
        eq(cs.checkTpmsAlert(30_000, 315f, 412f, 408f, 410f), null);
        // Drops another >= 2.0 PSI -> alerts immediately even inside cooldown!
        eq(cs.checkTpmsAlert(40_000, 295f, 412f, 408f, 410f), "Low Tyre: Front Left 29.5 PSI");
        // >4 PSI spread (RR at 36.0 vs 41.2) -> alerts
        eq(cs.checkTpmsAlert(50_000, 412f, 412f, 410f, 360f), "Low Tyre: Rear Right 36.0 PSI");
        // BAR car low tyre (2.1 BAR = 30.5 PSI) -> alerts in BAR
        CabinSmart csBar = new CabinSmart();
        eq(csBar.checkTpmsAlert(60_000, 21f, 29f, 29f, 29f), "Low Tyre: Front Left 2.1 BAR");

        // 3. Arrival Trip Summary Pill
        eq(cs.checkArrivalSummary(Trips.GEAR_P, 12.0f, 2.0f, 15), null); // first reading in Park -> no-op
        eq(cs.checkArrivalSummary(4, 12.0f, 2.0f, 15), null);            // driving in D
        eq(cs.checkArrivalSummary(Trips.GEAR_P, 18.4f, 2.7968f, 22),
                "Trip complete · 18.4 km · 15.2 kWh/100km · 22 min");
        eq(cs.checkArrivalSummary(Trips.GEAR_P, 18.4f, 2.7968f, 22), null); // doesn't repeat in Park
        eq(cs.checkArrivalSummary(4, 0.4f, 0.1f, 1), null);
        eq(cs.checkArrivalSummary(Trips.GEAR_P, 0.4f, 0.1f, 1), null);   // < 1.0 km skipped

        // 4. Headlight-Linked Dimming + Manual Night Highway Dim
        eq(cs.evalHeadlightDim(10_000, false, true, 80), -1); // disabled
        eq(cs.evalHeadlightDim(10_000, true, true, 80), CabinSmart.HEADLIGHT_DIM_PCT);
        eq(cs.evalHeadlightDim(12_000, true, true, 25), -1);  // already dimmed
        eq(cs.evalHeadlightDim(15_000, true, false, 25), -1); // debounce start
        eq(cs.evalHeadlightDim(18_000, true, false, 25), -1); // < 5 s
        eq(cs.evalHeadlightDim(21_000, true, false, 25), 80); // restored to 80%

        // Manual Night Highway Dim (5%) + restore
        eq(cs.toggleManualNightDim(75), 5);
        eq(cs.isManualNightDim(), true);
        // Headlight dim must NOT override manual 5%
        eq(cs.evalHeadlightDim(30_000, true, true, 5), -1);
        eq(cs.toggleManualNightDim(5), 75);
        eq(cs.isManualNightDim(), false);

        // 5. Cabin Refresh / Rapid Defog 2-min routine
        CabinSmart.CabinRefreshSnapshot prior = new CabinSmart.CabinRefreshSnapshot(0, 0, 0, 2, 1);
        eq(cs.isCabinRefreshActive(), false);
        eq(cs.startCabinRefresh(100_000, prior), true);
        eq(cs.isCabinRefreshActive(), true);
        eq(cs.startCabinRefresh(101_000, prior), false); // already active
        eq(cs.cabinRefreshRemainingSec(160_000), 60);
        eq(cs.checkCabinRefreshExpiry(219_999), null);
        CabinSmart.CabinRefreshSnapshot restored = cs.checkCabinRefreshExpiry(220_000);
        eq(restored != null && restored.acOn == 0 && restored.windLevel == 2 && restored.cycleMode == 1, true);
        eq(cs.isCabinRefreshActive(), false);

        if (fails > 0) {
            System.out.println("CabinSmartTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("CabinSmartTest: ok");
    }

    private static void eq(Object got, Object want) {
        if (want == null ? got != null : !want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }
}
