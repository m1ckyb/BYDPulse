package au.jaso.naglab;

/**
 * Single-file branding & distribution config for BYD Pulse.
 * Keeping all brand-specific constants here lets upstream Nag Killer merges
 * and cherry-picks back to m1ckyb/byd-nag-killer stay conflict-free.
 */
final class BrandConfig {
    static final String APP_NAME = "BYD Pulse";
    static final String NAG_KILLER_BASE = "0.10.28-exp6";
    static final String PACKAGE_ID = "au.m1ckyb.bydpulse";
    static final String REPO_URL = "https://github.com/m1ckyb/BYDPulse";
    static final String REPO_DISPLAY = "github.com/m1ckyb/BYDPulse";
    static final String REPORT_COLLECTOR_URL = "https://pulse.m1ckyb.com";
    static final String APK_NAME = "bydpulse.apk";
    static final String USER_AGENT = "BYDPulse";
    static final String WATCHDOG_PREFIX = "bydpulse_watchdog";
    static final String WATCHDOG_ASSET = WATCHDOG_PREFIX + ".sh";
    static final String UPDATE_TMP = "/data/local/tmp/bydpulse-update.apk";
    static final String UPDATE_LOG = "/data/local/tmp/bydpulse-update.log";

    // Dynamic theme state (Dark "Cyber-Obsidian" vs Light "Clean Daylight" automotive palette)
    static boolean isLight = false;
    static int BG = 0xFF050812;             // --bs-body-bg
    static int CARD = 0xFF0F172A;           // .card (Slate-900)
    static int CARD_ALT = 0xFF0D162B;       // elevated launcher card
    static int CARD_BORDER = 0xFF24344F;    // crisp launcher card border
    static int SHEET = 0xFF0D1526;          // modal surface
    static int LINE = 0xFF1E293B;           // card border & dividers (Slate-800)
    static int RAISED = 0xFF1A253A;         // controls / tracks on navy cards
    static int PILL_BG = 0xFF101B2E;        // compact status/control pills
    static int DOCK_BG = 0xFF0B1326;        // bottom dock bar surface
    static int TEXT = 0xFFF1F5F9;           // --bs-body-color (Slate-100)
    static int SUB = 0xFF94A3B8;            // secondary text (Slate-400)
    static int DIM = 0xFF475569;            // muted outlines / tracks (Slate-600)
    static int ACCENT = 0xFF00F0FF;         // --accent-cyan
    static int ACCENT_PRIMARY = 0xFF0EA5E9; // --accent-primary (Sky-500)
    static int ACCENT_TEXT = 0xFF38BDF8;    // --accent-blue (readable cyan text)
    static int ACCENT_DEEP = 0xFF0C2D42;    // cyan-tinted active surface
    static int GREEN = 0xFF10B981;          // --accent-emerald
    static int GREEN_DEEP = 0xFF0A261C;     // emerald-tinted active surface
    static int ORANGE = 0xFFF97316;         // --accent-orange (plugged in, not charging)
    static int ORANGE_DEEP = 0xFF2D1808;    // orange-tinted active surface
    static int WARN = 0xFFF59E0B;           // --accent-amber

    /** Switch active palette between Dark (Cyber-Obsidian) and Light (Clean Daylight). Returns true if changed. */
    static boolean applyPalette(boolean light) {
        if (isLight == light) return false;
        isLight = light;
        if (light) {
            BG = 0xFFEEF2F7;
            CARD = 0xFFFFFFFF;
            CARD_ALT = 0xFFFFFFFF;
            CARD_BORDER = 0xFFCBD5E1;
            SHEET = 0xFFF8FAFC;
            LINE = 0xFFCBD5E1;
            RAISED = 0xFFE2E8F0;
            PILL_BG = 0xFFE2E8F0;
            DOCK_BG = 0xFFFFFFFF;
            TEXT = 0xFF0F172A;
            SUB = 0xFF475569;
            DIM = 0xFF94A3B8;
            ACCENT = 0xFF0284C7;
            ACCENT_PRIMARY = 0xFF0369A1;
            ACCENT_TEXT = 0xFF0369A1;
            ACCENT_DEEP = 0xFFE0F2FE;
            GREEN = 0xFF059669;
            GREEN_DEEP = 0xFFD1FAE5;
            ORANGE = 0xFFEA580C;
            ORANGE_DEEP = 0xFFFFEDD5;
            WARN = 0xFFD97706;
        } else {
            BG = 0xFF050812;
            CARD = 0xFF0F172A;
            CARD_ALT = 0xFF0D162B;
            CARD_BORDER = 0xFF24344F;
            SHEET = 0xFF0D1526;
            LINE = 0xFF1E293B;
            RAISED = 0xFF1A253A;
            PILL_BG = 0xFF101B2E;
            DOCK_BG = 0xFF0B1326;
            TEXT = 0xFFF1F5F9;
            SUB = 0xFF94A3B8;
            DIM = 0xFF475569;
            ACCENT = 0xFF00F0FF;
            ACCENT_PRIMARY = 0xFF0EA5E9;
            ACCENT_TEXT = 0xFF38BDF8;
            ACCENT_DEEP = 0xFF0C2D42;
            GREEN = 0xFF10B981;
            GREEN_DEEP = 0xFF0A261C;
            ORANGE = 0xFFF97316;
            ORANGE_DEEP = 0xFF2D1808;
            WARN = 0xFFF59E0B;
        }
        return true;
    }

    private BrandConfig() {
    }
}
