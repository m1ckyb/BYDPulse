package au.jaso.naglab;

/** Pure-Java unit tests for SelfTest (Safe "Check Settings" Self-Test Panel). */
public class SelfTestTest {
    private static void eq(Object a, Object b, String msg) {
        if (a == null ? b != null : !a.equals(b)) {
            throw new AssertionError(msg + ": expected=" + a + " actual=" + b);
        }
    }

    public static void main(String[] args) {
        // Park-only safety gate
        eq(true, SelfTest.mayRun(Trips.GEAR_P, 0f), "Park + 0 km/h allowed");
        eq(false, SelfTest.mayRun(4, 0f), "Drive blocked");
        eq(false, SelfTest.mayRun(Trips.GEAR_P, 3.0f), "Moving blocked");
        eq(false, SelfTest.mayRun(-1, 0f), "Unknown gear blocked");

        // Alternate value selection
        SelfTest.Check toggle = SelfTest.CHECKS[0];
        eq(1, SelfTest.alternateValue(toggle, 0), "toggle 0 -> 1");
        eq(0, SelfTest.alternateValue(toggle, 1), "toggle 1 -> 0");
        eq(-1, SelfTest.alternateValue(toggle, -1), "toggle invalid");

        SelfTest.Check hl = SelfTest.CHECKS[1]; // 1..11
        eq(2, SelfTest.alternateValue(hl, 1), "range min -> min+1");
        eq(6, SelfTest.alternateValue(hl, 5), "range mid -> mid+1");
        eq(10, SelfTest.alternateValue(hl, 11), "range max -> max-1");
        eq(-1, SelfTest.alternateValue(hl, 0), "range below min");

        SelfTest.Check hudMode = SelfTest.CHECKS[2]; // 1..2
        eq(2, SelfTest.alternateValue(hudMode, 1), "hud mode 1 -> 2");
        eq(1, SelfTest.alternateValue(hudMode, 2), "hud mode 2 -> 1");

        // Evaluation verdicts
        eq(SelfTest.PASS, SelfTest.evaluate(5, 6, 6, 5), "pass");
        eq(SelfTest.WRITE_IGNORED, SelfTest.evaluate(5, 6, 5, 5), "write ignored");
        eq(SelfTest.RESTORE_DIFF, SelfTest.evaluate(5, 6, 6, 6), "restore diff");
        eq(SelfTest.UNSUPPORTED, SelfTest.evaluate(-1, -1, -1, -1), "unsupported");

        System.out.println("SelfTestTest: ok");
    }
}
