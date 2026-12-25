package au.jaso.naglab;

/** Pure-Java unit tests for HudAuto (Automatic HUD Brightness + HUD labels/clamps). */
public class HudAutoTest {
    private static void eq(Object a, Object b, String msg) {
        if (a == null ? b != null : !a.equals(b)) {
            throw new AssertionError(msg + ": expected=" + a + " actual=" + b);
        }
    }

    public static void main(String[] args) {
        // Clamps & labels
        eq(1, HudAuto.clampBright(0), "bright min");
        eq(11, HudAuto.clampBright(99), "bright max");
        eq("-10", HudAuto.heightLabel(1), "height min");
        eq("0", HudAuto.heightLabel(11), "height mid");
        eq("+10", HudAuto.heightLabel(21), "height max");
        eq("—", HudAuto.heightLabel(0), "height invalid");
        eq("-5", HudAuto.angleLabel(1), "angle min");
        eq("0", HudAuto.angleLabel(6), "angle mid");
        eq("+5", HudAuto.angleLabel(11), "angle max");
        eq("Classic", HudAuto.modeLabel(HudAuto.MODE_CLASSIC), "classic");
        eq("Snow", HudAuto.modeLabel(HudAuto.MODE_SNOW), "snow");

        // Lux curve
        eq(3, HudAuto.targetForLux(0f, 3, 10), "dark -> min");
        eq(3, HudAuto.targetForLux(5f, 3, 10), "threshold dark -> min");
        eq(10, HudAuto.targetForLux(2000f, 3, 10), "bright -> max");
        eq(10, HudAuto.targetForLux(50000f, 3, 10), "sunlight -> max");
        int mid = HudAuto.targetForLux(100f, 3, 10);
        if (mid <= 3 || mid >= 10) throw new AssertionError("mid lux should be between 3 and 10, got " + mid);
        // Swapped min/max handled safely
        eq(3, HudAuto.targetForLux(2f, 10, 3), "swapped min/max dark");
        eq(10, HudAuto.targetForLux(5000f, 10, 3), "swapped min/max bright");
        eq(-1, HudAuto.targetForLux(Float.NaN, 3, 10), "NaN lux");

        // Rate-limited eval
        HudAuto h = new HudAuto();
        eq(-1, h.eval(1000, false, true, 500f, false, 3, 10, 5), "disabled");
        eq(-1, h.eval(1000, true, false, 500f, false, 3, 10, 5), "hud off");
        eq(10, h.eval(1000, true, true, 3000f, false, 3, 10, 5), "first bright write");
        eq(-1, h.eval(2000, true, true, 2f, false, 3, 10, 10), "rate-limited within 4s");
        eq(3, h.eval(5500, true, true, 2f, false, 3, 10, 10), "dark write after 4s");
        eq(-1, h.eval(12000, true, true, 2f, false, 3, 10, 3), "already at target");

        // Fallback to headlights when lux unavailable
        h.reset();
        eq(3, h.eval(20000, true, true, Float.NaN, true, 3, 10, 8), "lamps on fallback -> min");
        eq(10, h.eval(25000, true, true, -1f, false, 3, 10, 3), "lamps off fallback -> max");

        System.out.println("HudAutoTest: ok");
    }
}
