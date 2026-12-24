package au.jaso.naglab;

/**
 * Pure-Java decision logic for the BYD Pulse first-run onboarding wizard.
 *
 * Keeps mode selection, upgrade-safe fresh-install detection, and conflict messaging
 * deterministic and unit-testable outside Android.
 */
final class Onboarding {
    static final int MODE_FULL = 0;           // Launcher + Nag Killer
    static final int MODE_LAUNCHER_ONLY = 1;  // Launcher Only

    static final String NAG_KILLER_PKG = "au.jaso.naglab";
    static final int STEP_COUNT = 3;

    private Onboarding() {
    }

    /**
     * Pre-selected mode on first start:
     * - If standalone Nag Killer (au.jaso.naglab) is already installed, pre-select Launcher Only
     *   so the two apps don't fight over ADAS/comfort settings.
     * - Otherwise, pre-select Launcher + Nag Killer.
     */
    static int defaultMode(boolean nagKillerInstalled) {
        return nagKillerInstalled ? MODE_LAUNCHER_ONLY : MODE_FULL;
    }

    /**
     * Only auto-open onboarding on a genuinely fresh install.
     * Existing users upgrading from an earlier build already have saved preferences and are not
     * interrupted (they can still re-open the wizard anytime from Pulse -> System).
     */
    static boolean shouldAutoShow(boolean onboardingDone, boolean hasExistingSetup) {
        return !onboardingDone && !hasExistingSetup;
    }

    static boolean isLauncherOnlyMode(int mode) {
        return mode == MODE_LAUNCHER_ONLY;
    }

    static String modeLabel(int mode) {
        return mode == MODE_LAUNCHER_ONLY ? "Launcher Only" : "Launcher + Nag Killer";
    }

    /**
     * Helper banner shown on Step 1 when standalone Nag Killer is detected on the head unit.
     * Returns empty string when Nag Killer is not installed.
     */
    static String nagKillerNote(boolean nagKillerInstalled, int selectedMode) {
        if (!nagKillerInstalled) return "";
        if (selectedMode == MODE_LAUNCHER_ONLY) {
            return "Standalone Nag Killer detected — Launcher Only is pre-selected so both apps work side-by-side.";
        }
        return "Standalone Nag Killer is installed. Running both may cause them to fight over car settings — Launcher Only is recommended.";
    }

    static boolean isStandaloneNagKiller(String myPkg, boolean nagKillerPkgPresent) {
        if (!nagKillerPkgPresent) return false;
        return myPkg == null || !NAG_KILLER_PKG.equals(myPkg);
    }

    static int clampStep(int step) {
        if (step < 0) return 0;
        if (step >= STEP_COUNT) return STEP_COUNT - 1;
        return step;
    }
}
