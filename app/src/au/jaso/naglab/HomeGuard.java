package au.jaso.naglab;

import java.util.Set;

/**
 * Pure-Java decision logic for keeping BYD Pulse in front instead of BYD's stock launcher
 * (e.g. com.android.launcher3) on cold reboot, ACC wake, or when DiLink drops back to OEM Home.
 *
 * Guardrails:
 * - Never acts when "Keep as Default Home" is off, right after an app update, or while a
 *   fullscreen mode (Valet / Car Wash / Screen Clean) is active.
 * - Never hijacks normal apps (Maps, Spotify, 360° Camera, Settings, Android Auto, etc.) —
 *   only takes over when the foreground app is an OEM CATEGORY_HOME launcher.
 * - Always respects intentional visits to "BYD Home" (allowOemHome) until the user leaves it
 *   for another app or returns to Pulse.
 * - Cooldown (4 s) + rolling cap (6 takeovers per 2 min) prevent any flicker/fighting loop.
 */
final class HomeGuard {
    static final long COOLDOWN_MS = 4_000L;
    static final long WINDOW_MS = 120_000L;
    static final int MAX_PER_WINDOW = 6;
    static final long ALLOW_OEM_GRACE_MS = 30_000L;

    private boolean oemHomeAllowed;
    private long oemHomeAllowedAtMs = Long.MIN_VALUE;
    private boolean sawOemAfterAllow;
    private long lastTakeOverMs = Long.MIN_VALUE;
    private final long[] history = new long[MAX_PER_WINDOW];
    private int historyCount;

    /** User intentionally tapped "BYD Home" in Pulse; leave them there until they leave it. */
    synchronized void allowOemHome(long nowMs) {
        oemHomeAllowed = true;
        oemHomeAllowedAtMs = nowMs;
        sawOemAfterAllow = false;
    }

    /** Pulse LauncherActivity resumed (e.g. user pressed Home); clear intentional BYD Home visit. */
    synchronized void onPulseHomeResumed() {
        oemHomeAllowed = false;
        sawOemAfterAllow = false;
    }

    synchronized boolean isOemHomeAllowed() {
        return oemHomeAllowed;
    }

    /** Update intentional-visit state based on the latest foreground package. */
    private void observeFront(long nowMs, String frontPkg, Set<String> oemHomePkgs) {
        if (!oemHomeAllowed) return;
        boolean isOem = frontPkg != null && oemHomePkgs != null && oemHomePkgs.contains(frontPkg);
        if (isOem) {
            sawOemAfterAllow = true;
            return;
        }
        if (frontPkg != null) {
            // Once we've seen OEM home (or after a short grace while it opens), moving to any
            // non-OEM app ends the intentional BYD Home visit.
            if (sawOemAfterAllow || (nowMs - oemHomeAllowedAtMs >= 3_000L)) {
                oemHomeAllowed = false;
                sawOemAfterAllow = false;
            }
        } else if (nowMs - oemHomeAllowedAtMs >= ALLOW_OEM_GRACE_MS) {
            oemHomeAllowed = false;
            sawOemAfterAllow = false;
        }
    }

    private boolean withinLimits(long nowMs) {
        if (lastTakeOverMs != Long.MIN_VALUE && nowMs - lastTakeOverMs < COOLDOWN_MS) {
            return false;
        }
        int recent = 0;
        for (int i = 0; i < historyCount; i++) {
            if (nowMs - history[i] < WINDOW_MS) recent++;
        }
        return recent < MAX_PER_WINDOW;
    }

    /** Record that Pulse was brought to the front by HomeGuard. */
    synchronized void recordTakeOver(long nowMs) {
        lastTakeOverMs = nowMs;
        // Compact expired timestamps
        int write = 0;
        for (int i = 0; i < historyCount; i++) {
            if (nowMs - history[i] < WINDOW_MS) {
                history[write++] = history[i];
            }
        }
        if (write < MAX_PER_WINDOW) {
            history[write++] = nowMs;
        } else {
            System.arraycopy(history, 1, history, 0, MAX_PER_WINDOW - 1);
            history[MAX_PER_WINDOW - 1] = nowMs;
            write = MAX_PER_WINDOW;
        }
        historyCount = write;
    }

    /**
     * Periodic check while running: take over ONLY if the OEM stock launcher is currently in the
     * foreground and the user did not intentionally open BYD Home.
     */
    synchronized boolean shouldTakeOver(long nowMs, boolean keepDefaultHome, boolean justUpdated,
                                        boolean specialModeActive, String frontPkg,
                                        Set<String> oemHomePkgs) {
        observeFront(nowMs, frontPkg, oemHomePkgs);
        if (!keepDefaultHome || justUpdated || specialModeActive || oemHomeAllowed) return false;
        if (frontPkg == null || oemHomePkgs == null || !oemHomePkgs.contains(frontPkg)) return false;
        return withinLimits(nowMs);
    }

    /**
     * Cold-boot / ACC-wake / screen-on check: bring Pulse to the front if OEM Home is showing OR
     * foreground is not yet known at boot, unless "Open at start" is configured.
     */
    synchronized boolean shouldLaunchOnStart(long nowMs, boolean keepDefaultHome, boolean justUpdated,
                                             boolean specialModeActive, boolean hasOpenAtStart,
                                             String frontPkg, Set<String> oemHomePkgs) {
        observeFront(nowMs, frontPkg, oemHomePkgs);
        if (!keepDefaultHome || justUpdated || specialModeActive || hasOpenAtStart || oemHomeAllowed) {
            return false;
        }
        boolean frontIsOemOrUnknown = (frontPkg == null)
                || (oemHomePkgs != null && oemHomePkgs.contains(frontPkg));
        if (!frontIsOemOrUnknown) return false;
        return withinLimits(nowMs);
    }

    /** Pure-Java visibility rule for the minimal Stock Home Shortcut Button:
     *  show whenever enabled and BYD's stock launcher is in the foreground (never in Pulse
     *  or other apps), regardless of whether Keep-as-Default-Home is toggled on. */
    static boolean stockHomeButtonShouldShow(boolean enabled, String frontPkg,
                                             Set<String> oemHomePkgs, String myPkg) {
        if (!enabled) return false;
        if (frontPkg == null || frontPkg.isEmpty()) return false;
        if (myPkg != null && myPkg.equals(frontPkg)) return false;
        if (oemHomePkgs != null && oemHomePkgs.contains(frontPkg)) return true;
        return "com.android.launcher3".equals(frontPkg)
                || "com.byd.launcher".equals(frontPkg)
                || "com.ts.launcher".equals(frontPkg);
    }
}
