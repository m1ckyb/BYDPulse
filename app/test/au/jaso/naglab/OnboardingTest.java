package au.jaso.naglab;

public class OnboardingTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        // Default mode pre-selection
        check(Onboarding.defaultMode(true) == Onboarding.MODE_LAUNCHER_ONLY,
                "nag-killer installed -> pre-select Launcher Only");
        check(Onboarding.defaultMode(false) == Onboarding.MODE_FULL,
                "no nag-killer installed -> pre-select Launcher + Nag Killer");

        // Fresh install vs upgrade detection
        check(Onboarding.shouldAutoShow(false, false),
                "fresh install shows onboarding");
        check(!Onboarding.shouldAutoShow(true, false),
                "already completed onboarding does not re-show");
        check(!Onboarding.shouldAutoShow(false, true),
                "existing user upgrading does not get interrupted");
        check(!Onboarding.shouldAutoShow(true, true),
                "completed + existing does not show");

        // Standalone package check (never treat ourselves as standalone Nag Killer)
        check(Onboarding.isStandaloneNagKiller("au.m1ckyb.bydpulse", true),
                "Pulse sees standalone au.jaso.naglab");
        check(!Onboarding.isStandaloneNagKiller("au.m1ckyb.bydpulse", false),
                "absent au.jaso.naglab -> false");
        check(!Onboarding.isStandaloneNagKiller("au.jaso.naglab", true),
                "same package -> never self-detect as standalone");

        // Mode labels & conflict notes
        check(Onboarding.isLauncherOnlyMode(Onboarding.MODE_LAUNCHER_ONLY), "launcher only flag");
        check(!Onboarding.isLauncherOnlyMode(Onboarding.MODE_FULL), "full mode flag");
        check("Launcher Only".equals(Onboarding.modeLabel(Onboarding.MODE_LAUNCHER_ONLY)), "label launcher only");
        check("Launcher + Nag Killer".equals(Onboarding.modeLabel(Onboarding.MODE_FULL)), "label full");
        check(Onboarding.nagKillerNote(false, Onboarding.MODE_FULL).isEmpty(), "no note when not installed");
        check(Onboarding.nagKillerNote(true, Onboarding.MODE_LAUNCHER_ONLY).contains("side-by-side"),
                "reassuring note when launcher only picked");
        check(Onboarding.nagKillerNote(true, Onboarding.MODE_FULL).contains("fight"),
                "warning note when full mode picked alongside standalone nag-killer");

        // Step clamping
        check(Onboarding.clampStep(-1) == 0, "clamp low");
        check(Onboarding.clampStep(0) == 0, "step 0");
        check(Onboarding.clampStep(2) == 2, "step 2");
        check(Onboarding.clampStep(99) == Onboarding.STEP_COUNT - 1, "clamp high");

        System.out.println("OnboardingTest: ok");
    }
}
