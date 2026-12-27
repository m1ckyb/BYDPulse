package au.jaso.naglab;

import java.util.Calendar;
import java.util.Collections;

/** Pure-Java unit tests for KmBudget (annual / FBT kilometre budget calculator). */
public class KmBudgetTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        // 1. Dec 27, 2026 with 31 March reset -> 95 days remaining (~3.12 months)
        Calendar dec27 = Calendar.getInstance();
        dec27.set(2026, Calendar.DECEMBER, 27, 12, 0, 0);
        KmBudget.Result r = KmBudget.compute(dec27, 15_000, 3, 31, 10_000, 21_000, Collections.emptyList(), null);
        check(Math.abs(r.usedKm - 11_000) < 0.1, "usedKm=11000 (got " + r.usedKm + ")");
        check(Math.abs(r.remainingKm - 4_000) < 0.1, "remainingKm=4000");
        check(r.daysRemaining == 95, "95 days from Dec 27 to Mar 31 inclusive (got " + r.daysRemaining + ")");
        check(r.kmPerMonthLeft > 1200 && r.kmPerMonthLeft < 1350, "km/mo ~1281 (got " + r.kmPerMonthLeft + ")");
        check(r.status == KmBudget.STATUS_TIGHT, "98.8% projected -> Tight (got " + r.statusLabel() + ")");
        check("31 Mar".equals(r.resetLabel()), "resetLabel 31 Mar");

        // 1b. Comfortably on track: 9,500 km used by Dec 27 -> projected ~12,800 -> OK
        KmBudget.Result ok = KmBudget.compute(dec27, 15_000, 3, 31, 10_000, 19_500, Collections.emptyList(), null);
        check(ok.status == KmBudget.STATUS_OK, "on track (got " + ok.statusLabel() + ")");

        // 2. Over pace detection: 14,500 km used by Dec 27 on 15,000 km budget -> projected > 19,000 -> OVER
        KmBudget.Result over = KmBudget.compute(dec27, 15_000, 3, 31, 10_000, 24_500, Collections.emptyList(), null);
        check(over.status == KmBudget.STATUS_OVER, "over pace detected");
        check(over.kmPerMonthLeft < 200, "small monthly allowance left");

        // 3. Date before reset (Feb 15, 2027) -> period ends Mar 31, 2027 (45 days left)
        Calendar feb15 = Calendar.getInstance();
        feb15.set(2027, Calendar.FEBRUARY, 15, 12, 0, 0);
        KmBudget.Result r2 = KmBudget.compute(feb15, 15_000, 3, 31, 10_000, 23_000, Collections.emptyList(), null);
        check(r2.daysRemaining == 45, "45 days from Feb 15 to Mar 31 (got " + r2.daysRemaining + ")");

        // 4. Leap-day safety: reset Feb 29 in non-leap year 2027 clamps cleanly to Feb 28
        KmBudget.Result rLeap = KmBudget.compute(dec27, 12_000, 2, 29, 0, Double.NaN, Collections.emptyList(), null);
        check(rLeap.daysRemaining > 60 && rLeap.daysRemaining < 70, "clamped leap date works");

        // 5. Pure FBT log mode (annualKm == 0) + exportText
        KmBudget.Result fbt = KmBudget.compute(dec27, 0, 3, 31, 13_000, 23_306, Collections.emptyList(), null);
        check(!fbt.hasBudgetCap(), "FBT log mode has no cap");
        check(Math.abs(fbt.usedKm - 10_306) < 0.1, "FBT log usedKm=10306");
        check("2026-27".equals(fbt.periodSlug), "periodSlug 2026-27 (got " + fbt.periodSlug + ")");
        check(fbt.exportText().contains("10,306"), "exportText includes driven km");

        System.out.println("KmBudgetTest: ok");
    }
}
