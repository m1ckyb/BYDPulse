package au.jaso.naglab;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class HomeGuardTest {
    private static int fails;

    public static void main(String[] args) {
        Set<String> oem = new HashSet<>();
        oem.add("com.android.launcher3");
        oem.add("com.byd.launcher");

        // Disabled -> never takes over
        HomeGuard g = new HomeGuard();
        eq(g.shouldTakeOver(10_000, false, false, false, "com.android.launcher3", oem), false);
        eq(g.shouldLaunchOnStart(10_000, false, false, false, false, null, oem), false);

        // Just updated or special mode active -> never takes over
        eq(g.shouldTakeOver(10_000, true, true, false, "com.android.launcher3", oem), false);
        eq(g.shouldTakeOver(10_000, true, false, true, "com.android.launcher3", oem), false);
        eq(g.shouldLaunchOnStart(10_000, true, true, false, false, null, oem), false);
        eq(g.shouldLaunchOnStart(10_000, true, false, true, false, null, oem), false);

        // Normal apps (Waze, 360 Camera, Pulse itself) -> never hijacked
        eq(g.shouldTakeOver(10_000, true, false, false, "com.waze", oem), false);
        eq(g.shouldTakeOver(10_000, true, false, false, "com.byd.avm", oem), false);
        eq(g.shouldTakeOver(10_000, true, false, false, "au.m1ckyb.bydpulse", oem), false);
        eq(g.shouldTakeOver(10_000, true, false, false, null, oem), false);
        eq(g.shouldLaunchOnStart(10_000, true, false, false, false, "com.waze", oem), false);

        // Open at start configured -> start launch suppressed, periodic OEM takeover still allowed
        eq(g.shouldLaunchOnStart(10_000, true, false, false, true, null, oem), false);
        eq(g.shouldLaunchOnStart(10_000, true, false, false, true, "com.android.launcher3", oem), false);
        eq(g.shouldTakeOver(10_000, true, false, false, "com.android.launcher3", oem), true);

        // Boot / wake with unknown foreground or OEM home -> allowed
        eq(g.shouldLaunchOnStart(10_000, true, false, false, false, null, oem), true);
        eq(g.shouldLaunchOnStart(10_000, true, false, false, false, "com.byd.launcher", oem), true);

        // Intentional "BYD Home" visit suppresses takeover while on OEM home
        g.allowOemHome(20_000);
        eq(g.isOemHomeAllowed(), true);
        eq(g.shouldTakeOver(21_000, true, false, false, "com.android.launcher3", oem), false);
        eq(g.shouldLaunchOnStart(22_000, true, false, false, false, "com.android.launcher3", oem), false);
        // Once user switches from BYD Home to another app, intentional visit clears
        eq(g.shouldTakeOver(25_000, true, false, false, "com.waze", oem), false);
        eq(g.isOemHomeAllowed(), false);
        // If OEM home later pops up unexpectedly, Pulse takes over again
        eq(g.shouldTakeOver(26_000, true, false, false, "com.android.launcher3", oem), true);

        // Returning to Pulse clears intentional BYD Home visit immediately
        g.allowOemHome(30_000);
        g.onPulseHomeResumed();
        eq(g.isOemHomeAllowed(), false);

        // Cooldown (4 s) and rolling window cap (6 per 2 min)
        HomeGuard cap = new HomeGuard();
        long t = 100_000;
        for (int i = 0; i < HomeGuard.MAX_PER_WINDOW; i++) {
            eq(cap.shouldTakeOver(t, true, false, false, "com.android.launcher3", oem), true);
            cap.recordTakeOver(t);
            // Immediately after -> blocked by 4 s cooldown
            eq(cap.shouldTakeOver(t + 1_000, true, false, false, "com.android.launcher3", oem), false);
            t += HomeGuard.COOLDOWN_MS + 100;
        }
        // 7th attempt within 2 min -> blocked by cap
        eq(cap.shouldTakeOver(t, true, false, false, "com.android.launcher3", oem), false);
        // Once rolling window expires -> allowed again
        eq(cap.shouldTakeOver(100_000 + HomeGuard.WINDOW_MS + 1, true, false, false, "com.android.launcher3", oem), true);

        // Empty OEM set never crashes or takes over
        eq(cap.shouldTakeOver(500_000, true, false, false, "com.android.launcher3", Collections.emptySet()), false);

        // Stock Home Shortcut Button visibility rules
        String me = "au.m1ckyb.bydpulse";
        Set<String> customOem = new HashSet<>(oem);
        customOem.add("com.byd.di.launcher");
        eq(HomeGuard.stockHomeButtonShouldShow(false, "com.android.launcher3", customOem, me), false);
        eq(HomeGuard.stockHomeButtonShouldShow(true, "com.android.launcher3", customOem, me), true);
        eq(HomeGuard.stockHomeButtonShouldShow(true, "com.byd.launcher", customOem, me), true);
        eq(HomeGuard.stockHomeButtonShouldShow(true, "com.byd.di.launcher", customOem, me), true);
        eq(HomeGuard.stockHomeButtonShouldShow(true, "com.ts.launcher", Collections.emptySet(), me), true);
        eq(HomeGuard.stockHomeButtonShouldShow(true, me, customOem, me), false);
        eq(HomeGuard.stockHomeButtonShouldShow(true, "com.spotify.music", customOem, me), false);
        eq(HomeGuard.stockHomeButtonShouldShow(true, null, customOem, me), false);

        if (fails > 0) {
            System.out.println("HomeGuardTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("HomeGuardTest: ok");
    }

    private static void eq(Object got, Object want) {
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }
}
