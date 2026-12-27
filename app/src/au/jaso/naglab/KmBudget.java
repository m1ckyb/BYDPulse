package au.jaso.naglab;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java Annual / Lease / FBT Kilometre Budget & Tax-Year Log calculator
 * (default: 15,000 km resetting 31 March, or 0 for pure FBT year odometer log).
 */
final class KmBudget {
    static final int STATUS_OK = 0;
    static final int STATUS_TIGHT = 1;
    static final int STATUS_OVER = 2;

    static final int DEFAULT_ANNUAL_KM = 15_000;
    static final int DEFAULT_RESET_MONTH = 3; // March (1..12)
    static final int DEFAULT_RESET_DAY = 31;

    private static final String[] MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    static final class Result {
        final double annualKm;        // 0 = pure FBT log (no cap)
        final int resetMonth;
        final int resetDay;
        final String periodRange;     // e.g. "1 Apr 2026 to 31 Mar 2027"
        final String periodSlug;      // e.g. "2026-27"
        final double startOdo;        // NaN if auto from trips
        final double currentOdo;      // NaN if unavailable
        final double usedKm;
        final double remainingKm;
        final int tripCount;
        final int daysElapsed;
        final int daysRemaining;
        final double monthsRemaining;
        final double kmPerMonthLeft;
        final double kmPerWeekLeft;
        final double kmPerDayLeft;
        final double actualKmPerMonth;
        final double projectedTotalKm;
        final int status;

        Result(double annualKm, int resetMonth, int resetDay,
               String periodRange, String periodSlug,
               double startOdo, double currentOdo,
               double usedKm, double remainingKm, int tripCount,
               int daysElapsed, int daysRemaining, double monthsRemaining,
               double kmPerMonthLeft, double kmPerWeekLeft, double kmPerDayLeft,
               double actualKmPerMonth, double projectedTotalKm, int status) {
            this.annualKm = annualKm;
            this.resetMonth = resetMonth;
            this.resetDay = resetDay;
            this.periodRange = periodRange;
            this.periodSlug = periodSlug;
            this.startOdo = startOdo;
            this.currentOdo = currentOdo;
            this.usedKm = usedKm;
            this.remainingKm = remainingKm;
            this.tripCount = tripCount;
            this.daysElapsed = daysElapsed;
            this.daysRemaining = daysRemaining;
            this.monthsRemaining = monthsRemaining;
            this.kmPerMonthLeft = kmPerMonthLeft;
            this.kmPerWeekLeft = kmPerWeekLeft;
            this.kmPerDayLeft = kmPerDayLeft;
            this.actualKmPerMonth = actualKmPerMonth;
            this.projectedTotalKm = projectedTotalKm;
            this.status = status;
        }

        boolean hasBudgetCap() {
            return annualKm > 0;
        }

        String resetLabel() {
            String m = (resetMonth >= 1 && resetMonth <= 12) ? MONTHS[resetMonth - 1] : "Mar";
            return resetDay + " " + m;
        }

        String statusLabel() {
            if (!hasBudgetCap()) return "FBT Log";
            return status == STATUS_OVER ? "Over Pace" : status == STATUS_TIGHT ? "Tight" : "On Track";
        }

        String headline() {
            return String.format(Locale.US, "~%,d km/mo", Math.round(kmPerMonthLeft));
        }

        String subline() {
            return String.format(Locale.US, "%,d km/wk · %dd left", Math.round(kmPerWeekLeft), daysRemaining);
        }

        String noteLine() {
            String odoPart = !Double.isNaN(startOdo) && startOdo > 0
                    ? String.format(Locale.US, "Start odo %,.0f km (you entered it).", startOdo)
                    : String.format(Locale.US, "From logged trips (%d trips).", tripCount);
            return periodRange + ".\n" + odoPart;
        }

        String exportText() {
            StringBuilder sb = new StringBuilder();
            sb.append("BYD Pulse — FBT / Annual Km Log (").append(periodSlug).append(")\n");
            sb.append("Period: ").append(periodRange).append("\n");
            if (!Double.isNaN(startOdo) && startOdo > 0) {
                sb.append(String.format(Locale.US, "Start odometer: %,.0f km (entered)\n", startOdo));
            } else {
                sb.append("Start odometer: auto (summed from logged trips)\n");
            }
            if (!Double.isNaN(currentOdo) && currentOdo > 0) {
                sb.append(String.format(Locale.US, "Current odometer: %,.0f km\n", currentOdo));
            }
            sb.append(String.format(Locale.US, "Driven so far: %,.1f km (%d trips)\n", usedKm, tripCount));
            sb.append(String.format(Locale.US, "Days remaining: %d\n", daysRemaining));
            if (hasBudgetCap()) {
                sb.append(String.format(Locale.US, "Annual allowance: %,.0f km\n", annualKm));
                sb.append(String.format(Locale.US, "Remaining: %,.0f km (~%,d km/mo · %,d km/wk)\n",
                        remainingKm, Math.round(kmPerMonthLeft), Math.round(kmPerWeekLeft)));
                sb.append(String.format(Locale.US, "Current pace: %,d km/mo (projected %,d km)\n",
                        Math.round(actualKmPerMonth), Math.round(projectedTotalKm)));
            }
            sb.append("\nA log from the car, not an official record. Your lease provider may still ask for a photo of the odometer.\n");
            return sb.toString();
        }
    }

    private KmBudget() {
    }

    private static Calendar startOfDay(int year, int month1Based, int day) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, Math.max(0, Math.min(11, month1Based - 1)));
        int maxD = c.getActualMaximum(Calendar.DAY_OF_MONTH);
        c.set(Calendar.DAY_OF_MONTH, Math.max(1, Math.min(maxD, day)));
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c;
    }

    private static String fmtDate(Calendar c) {
        return c.get(Calendar.DAY_OF_MONTH) + " " + MONTHS[c.get(Calendar.MONTH)] + " " + c.get(Calendar.YEAR);
    }

    private static int daysBetweenInclusive(Calendar a, Calendar b) {
        long diffMs = b.getTimeInMillis() - a.getTimeInMillis();
        return Math.max(1, (int) Math.round(diffMs / 86_400_000.0) + 1);
    }

    static Result compute(Calendar todayCal, double annualKm, int resetMonth, int resetDay,
                          double manualStartOdo, double currentOdo,
                          List<Trips.Trip> doneTrips, Trips.Trip curTrip) {
        double budget = annualKm > 0 ? Math.max(100.0, annualKm) : 0.0;
        int rm = Math.max(1, Math.min(12, resetMonth));
        int rd = Math.max(1, Math.min(31, resetDay));

        Calendar today = startOfDay(todayCal.get(Calendar.YEAR), todayCal.get(Calendar.MONTH) + 1,
                todayCal.get(Calendar.DAY_OF_MONTH));
        Calendar thisYearReset = startOfDay(today.get(Calendar.YEAR), rm, rd);

        Calendar periodEnd;
        Calendar prevReset;
        if (!today.after(thisYearReset)) {
            periodEnd = thisYearReset;
            prevReset = startOfDay(today.get(Calendar.YEAR) - 1, rm, rd);
        } else {
            periodEnd = startOfDay(today.get(Calendar.YEAR) + 1, rm, rd);
            prevReset = thisYearReset;
        }
        Calendar periodStart = (Calendar) prevReset.clone();
        periodStart.add(Calendar.DAY_OF_MONTH, 1);

        String periodRange = fmtDate(periodStart) + " to " + fmtDate(periodEnd);
        int y1 = periodStart.get(Calendar.YEAR);
        int y2 = periodEnd.get(Calendar.YEAR);
        String periodSlug = y1 == y2 ? String.valueOf(y1) : String.format(Locale.US, "%d-%02d", y1, y2 % 100);

        int totalDays = daysBetweenInclusive(periodStart, periodEnd);
        int daysElapsed = daysBetweenInclusive(periodStart, today);
        int daysRemaining = daysBetweenInclusive(today, periodEnd);
        double monthsRemaining = daysRemaining / 30.4375;
        double monthsElapsed = daysElapsed / 30.4375;

        long startMs = periodStart.getTimeInMillis();
        int tripCount = 0;
        double tripSum = 0.0;
        if (doneTrips != null) {
            for (Trips.Trip t : doneTrips) {
                if (t != null && t.start >= startMs && t.km > 0) {
                    tripSum += t.km;
                    tripCount++;
                }
            }
        }
        if (curTrip != null && curTrip.start >= startMs && curTrip.km > 0) {
            tripSum += curTrip.km;
            tripCount++;
        }

        double usedKm;
        double effectiveStartOdo = Double.NaN;
        if (manualStartOdo > 0 && !Double.isNaN(currentOdo) && currentOdo >= manualStartOdo) {
            usedKm = currentOdo - manualStartOdo;
            effectiveStartOdo = manualStartOdo;
        } else {
            usedKm = tripSum;
        }

        double remainingKm = budget > 0 ? (budget - usedKm) : 0.0;
        double availKm = Math.max(0.0, remainingKm);
        double kmPerMonthLeft = budget > 0 ? (availKm / monthsRemaining) : 0.0;
        double kmPerWeekLeft = budget > 0 ? (availKm / (daysRemaining / 7.0)) : 0.0;
        double kmPerDayLeft = budget > 0 ? (availKm / daysRemaining) : 0.0;
        double actualKmPerMonth = usedKm / monthsElapsed;
        double projectedTotalKm = (usedKm / daysElapsed) * totalDays;

        int status = STATUS_OK;
        if (budget > 0) {
            if (remainingKm < 0 || projectedTotalKm > budget * 1.05) status = STATUS_OVER;
            else if (projectedTotalKm > budget * 0.95) status = STATUS_TIGHT;
        }

        return new Result(budget, rm, rd, periodRange, periodSlug,
                effectiveStartOdo, currentOdo, usedKm, remainingKm, tripCount,
                daysElapsed, daysRemaining, monthsRemaining,
                kmPerMonthLeft, kmPerWeekLeft, kmPerDayLeft,
                actualKmPerMonth, projectedTotalKm, status);
    }
}
