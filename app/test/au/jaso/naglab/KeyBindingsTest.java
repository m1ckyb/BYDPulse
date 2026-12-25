package au.jaso.naglab;

import java.util.Collections;
import java.util.List;

public class KeyBindingsTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        // Multi-button upsert (same button short vs long press + another button + scroll wheel)
        List<KeyBindings.Binding> list = Collections.emptyList();
        list = KeyBindings.upsert(list, 14, KeyBindings.CLICK_SHORT, KeyBindings.ACT_KILL_NAGS);
        list = KeyBindings.upsert(list, 14, KeyBindings.CLICK_LONG, KeyBindings.ACT_OPEN_HOME);
        list = KeyBindings.upsert(list, 22, KeyBindings.CLICK_ANY, KeyBindings.ACT_NIGHT_DIM);
        list = KeyBindings.upsert(list, KeyBindings.WHEEL_BASE + 1, KeyBindings.CLICK_WHEEL, KeyBindings.ACT_REAR_DEF);
        check(list.size() == 4, "4 distinct bindings stored");

        // Exact click match takes priority over CLICK_ANY
        list = KeyBindings.upsert(list, 22, KeyBindings.CLICK_LONG, KeyBindings.ACT_LIVE_DASH);
        check(list.size() == 5, "5 bindings");
        KeyBindings.Binding m1 = KeyBindings.match(list, 14, KeyBindings.CLICK_SHORT);
        check(m1 != null && KeyBindings.ACT_KILL_NAGS.equals(m1.actionId), "short press match");
        KeyBindings.Binding m2 = KeyBindings.match(list, 14, KeyBindings.CLICK_LONG);
        check(m2 != null && KeyBindings.ACT_OPEN_HOME.equals(m2.actionId), "long press match");
        KeyBindings.Binding m3 = KeyBindings.match(list, 22, KeyBindings.CLICK_LONG);
        check(m3 != null && KeyBindings.ACT_LIVE_DASH.equals(m3.actionId), "exact long beats any");
        KeyBindings.Binding m4 = KeyBindings.match(list, 22, KeyBindings.CLICK_SHORT);
        check(m4 != null && KeyBindings.ACT_NIGHT_DIM.equals(m4.actionId), "short falls back to any");
        KeyBindings.Binding m5 = KeyBindings.match(list, KeyBindings.WHEEL_BASE + 1, KeyBindings.CLICK_WHEEL);
        check(m5 != null && KeyBindings.ACT_REAR_DEF.equals(m5.actionId), "scroll wheel match");
        check(KeyBindings.match(list, 99, KeyBindings.CLICK_SHORT) == null, "unmapped key returns null");

        // Upsert replaces existing (keyCode, click) cleanly
        list = KeyBindings.upsert(list, 14, KeyBindings.CLICK_SHORT, KeyBindings.ACT_ADAPTIVE_LIGHTS);
        check(list.size() == 5, "upsert did not duplicate");
        check(KeyBindings.ACT_ADAPTIVE_LIGHTS.equals(KeyBindings.match(list, 14, KeyBindings.CLICK_SHORT).actionId),
                "upsert replaced action");

        // Encode / decode round-trip
        String enc = KeyBindings.encode(list);
        List<KeyBindings.Binding> dec = KeyBindings.decode(enc);
        check(dec.size() == 5, "round-trip size");
        check(KeyBindings.ACT_ADAPTIVE_LIGHTS.equals(KeyBindings.match(dec, 14, KeyBindings.CLICK_SHORT).actionId),
                "round-trip match 14 short");
        check(KeyBindings.ACT_REAR_DEF.equals(KeyBindings.match(dec, KeyBindings.WHEEL_BASE + 1, KeyBindings.CLICK_WHEEL).actionId),
                "round-trip wheel");

        // RemoveAt
        List<KeyBindings.Binding> after = KeyBindings.removeAt(dec, 0);
        check(after.size() == 4, "removeAt removed 1");

        // Park-only action flags
        check(KeyBindings.findAction(KeyBindings.ACT_CYCLE_DRIVE).parkOnly, "drive mode is park-only");
        check(KeyBindings.findAction(KeyBindings.ACT_DRIVE_SPORT).parkOnly, "drive sport is park-only");
        check(KeyBindings.findAction(KeyBindings.ACT_MIRRORS).parkOnly, "mirrors is park-only");
        check(!KeyBindings.findAction(KeyBindings.ACT_KILL_NAGS).parkOnly, "kill nags allowed driving");
        check(!KeyBindings.findAction(KeyBindings.ACT_NIGHT_DIM).parkOnly, "night dim allowed driving");
        check(!KeyBindings.findAction(KeyBindings.ACT_CABIN_REFRESH).parkOnly, "cabin refresh allowed driving");

        // Dynamic app launch bindings
        String wazeAct = KeyBindings.appActionId("com.waze");
        check("app:com.waze".equals(wazeAct), "app action id");
        check("com.waze".equals(KeyBindings.appPackageOf(wazeAct)), "app package parse");
        check(KeyBindings.appActionId("bad,pkg") == null, "reject comma in pkg");
        List<KeyBindings.Binding> appList = KeyBindings.upsert(dec, 31, KeyBindings.CLICK_LONG, wazeAct);
        List<KeyBindings.Binding> appDec = KeyBindings.decode(KeyBindings.encode(appList));
        KeyBindings.Binding mApp = KeyBindings.match(appDec, 31, KeyBindings.CLICK_LONG);
        check(mApp != null && wazeAct.equals(mApp.actionId), "app binding round-trip");

        System.out.println("KeyBindingsTest: ok");
    }
}
