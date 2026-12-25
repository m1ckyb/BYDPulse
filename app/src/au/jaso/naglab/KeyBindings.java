package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java multi-button steering-wheel key binding model, matcher, and compact line serializer.
 *
 * Supports mapping ANY number of DiLink 5 steering-wheel buttons (short press, long press, or
 * scroll-wheel ticks) to BYD Pulse actions.
 */
final class KeyBindings {
    static final int CLICK_ANY = 0;
    static final int CLICK_SHORT = 1;
    static final int CLICK_LONG = 2;
    static final int CLICK_WHEEL = 3;

    /** Scroll wheel values are offset above regular key codes so they never collide. */
    static final int WHEEL_BASE = 0x20000;

    static final String ACT_KILL_NAGS = "kill_nags";
    static final String ACT_OPEN_HOME = "open_home";
    static final String ACT_LIVE_DASH = "live_dash";
    static final String ACT_SWITCH_DRIVER = "switch_driver";
    static final String ACT_ADAPTIVE_LIGHTS = "adaptive_lights";
    static final String ACT_REAR_DEF = "rear_def";
    static final String ACT_FRONT_DEF = "front_def";
    static final String ACT_RECIRC = "recirc";
    static final String ACT_AC_POWER = "ac_power";
    static final String ACT_HILL_CTRL = "hill_ctrl";
    static final String ACT_NIGHT_DIM = "night_dim";
    static final String ACT_WHEEL_HEAT = "wheel_heat";
    static final String ACT_DRIVER_SEAT = "driver_seat";
    static final String ACT_COMFORT_OFF = "comfort_off";
    static final String ACT_CABIN_REFRESH = "cabin_refresh";
    static final String ACT_SEAT_HEAT_HIGH = "seat_heat_high";
    static final String ACT_SEAT_COOL_HIGH = "seat_cool_high";
    static final String ACT_SUNSHADE = "sunshade";
    static final String ACT_CYCLE_DRIVE = "cycle_drive";
    static final String ACT_DRIVE_ECO = "drive_eco";
    static final String ACT_DRIVE_NORMAL = "drive_normal";
    static final String ACT_DRIVE_SPORT = "drive_sport";
    static final String ACT_DRIVE_SNOW = "drive_snow";
    static final String ACT_MIRRORS = "mirrors";
    static final String ACT_WINDOWS = "windows";
    static final String ACT_TAILGATE = "tailgate";

    /** Prefix for dynamic "launch any installed app" bindings: "app:<packageName>". */
    static final String ACT_APP_PREFIX = "app:";

    static final class Action {
        final String id;
        final String label;
        final boolean parkOnly;

        Action(String id, String label, boolean parkOnly) {
            this.id = id;
            this.label = label;
            this.parkOnly = parkOnly;
        }
    }

    static final Action[] ACTIONS = {
            new Action(ACT_KILL_NAGS, "Kill All Nags Now", false),
            new Action(ACT_OPEN_HOME, "Open BYD Pulse Home", false),
            new Action(ACT_LIVE_DASH, "Open Live Monitor / Dash", false),
            new Action(ACT_SWITCH_DRIVER, "Switch Driver (1 ↔ 2)", false),
            new Action(ACT_ADAPTIVE_LIGHTS, "Toggle Adaptive Lights (Auto High Beam)", false),
            new Action(ACT_REAR_DEF, "Toggle Rear & Mirror Defrost", false),
            new Action(ACT_FRONT_DEF, "Toggle Front Defrost", false),
            new Action(ACT_RECIRC, "Toggle Cabin Air (Recirc / Fresh)", false),
            new Action(ACT_AC_POWER, "Toggle Climate A/C Power", false),
            new Action(ACT_HILL_CTRL, "Toggle Hill Descent Control", false),
            new Action(ACT_NIGHT_DIM, "Toggle Night Highway Dim (5%)", false),
            new Action(ACT_WHEEL_HEAT, "Cycle Steering Wheel Heat", false),
            new Action(ACT_DRIVER_SEAT, "Cycle Driver Seat Comfort", false),
            new Action(ACT_SEAT_HEAT_HIGH, "Preset: Driver Seat Heat High", false),
            new Action(ACT_SEAT_COOL_HIGH, "Preset: Driver Seat Cool High", false),
            new Action(ACT_COMFORT_OFF, "All Seat & Wheel Comfort Off", false),
            new Action(ACT_CABIN_REFRESH, "Routine: Cabin Refresh / Rapid Defog (2 min)", false),
            new Action(ACT_SUNSHADE, "Toggle Sunshade (Open / Close / Stop)", false),
            new Action(ACT_CYCLE_DRIVE, "Cycle Drive Mode (Park only)", true),
            new Action(ACT_DRIVE_ECO, "Drive Mode: Eco (Park only)", true),
            new Action(ACT_DRIVE_NORMAL, "Drive Mode: Normal (Park only)", true),
            new Action(ACT_DRIVE_SPORT, "Drive Mode: Sport (Park only)", true),
            new Action(ACT_DRIVE_SNOW, "Drive Mode: Snow (Park only)", true),
            new Action(ACT_MIRRORS, "Fold / Unfold Mirrors (Park only)", true),
            new Action(ACT_WINDOWS, "Vent / Close Windows (Park only)", true),
            new Action(ACT_TAILGATE, "Tailgate Open / Close / Stop (Park only)", true),
    };

    static final class Binding {
        final int keyCode;
        final int click;
        final String actionId;

        Binding(int keyCode, int click, String actionId) {
            this.keyCode = keyCode;
            this.click = click;
            this.actionId = actionId;
        }

        boolean matches(int inKey, int inClick) {
            if (keyCode < 0 || inKey != keyCode) return false;
            return click == CLICK_ANY || click == inClick;
        }

        String describeKey() {
            if (click == CLICK_WHEEL || keyCode >= WHEEL_BASE) {
                int w = keyCode >= WHEEL_BASE ? (keyCode - WHEEL_BASE) : keyCode;
                return "Wheel " + w;
            }
            return "Key " + keyCode + " · " + clickLabel(click);
        }

        String describe() {
            return describeKey() + " → " + actionLabel(actionId);
        }
    }

    private KeyBindings() {
    }

    static String clickLabel(int click) {
        if (click == CLICK_SHORT) return "Short press";
        if (click == CLICK_LONG) return "Long press";
        if (click == CLICK_WHEEL) return "Scroll wheel";
        return "Any press";
    }

    static String appActionId(String pkg) {
        if (pkg == null) return null;
        String clean = pkg.trim();
        if (clean.isEmpty() || clean.indexOf(',') >= 0 || clean.indexOf('\n') >= 0 || clean.indexOf('\r') >= 0) {
            return null;
        }
        return ACT_APP_PREFIX + clean;
    }

    static String appPackageOf(String actionId) {
        if (actionId == null || !actionId.startsWith(ACT_APP_PREFIX)) return null;
        String pkg = actionId.substring(ACT_APP_PREFIX.length()).trim();
        return pkg.isEmpty() ? null : pkg;
    }

    static boolean isValidAction(String id) {
        return findAction(id) != null || appPackageOf(id) != null;
    }

    static Action findAction(String id) {
        if (id == null) return null;
        for (Action a : ACTIONS) {
            if (a.id.equals(id)) return a;
        }
        return null;
    }

    static String actionLabel(String id) {
        Action a = findAction(id);
        if (a != null) return a.label;
        String pkg = appPackageOf(id);
        if (pkg != null) return "Launch App: " + pkg;
        return "Unknown";
    }

    static String[] actionLabels() {
        String[] out = new String[ACTIONS.length];
        for (int i = 0; i < ACTIONS.length; i++) out[i] = ACTIONS[i].label;
        return out;
    }

    /** Match exact (keyCode + click) first, then fall back to CLICK_ANY on the same keyCode. */
    static Binding match(List<Binding> list, int keyCode, int click) {
        if (list == null || keyCode < 0) return null;
        Binding fallback = null;
        for (Binding b : list) {
            if (b.keyCode == keyCode && b.click == click) return b;
            if (b.keyCode == keyCode && b.click == CLICK_ANY && fallback == null) fallback = b;
        }
        return fallback;
    }

    /** Adds or replaces a binding with the same (keyCode, click). */
    static List<Binding> upsert(List<Binding> list, int keyCode, int click, String actionId) {
        List<Binding> out = new ArrayList<>();
        if (list != null) {
            for (Binding b : list) {
                if (b.keyCode == keyCode && b.click == click) continue;
                out.add(b);
            }
        }
        if (keyCode >= 0 && isValidAction(actionId)) {
            out.add(new Binding(keyCode, click, actionId));
        }
        return out;
    }

    static List<Binding> removeAt(List<Binding> list, int index) {
        List<Binding> out = new ArrayList<>();
        if (list == null) return out;
        for (int i = 0; i < list.size(); i++) {
            if (i != index) out.add(list.get(i));
        }
        return out;
    }

    /** Compact line format: "keyCode,click,actionId\n..." (safe in SharedPreferences, zero deps). */
    static String encode(List<Binding> list) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Binding b : list) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(b.keyCode).append(',').append(b.click).append(',').append(b.actionId);
        }
        return sb.toString();
    }

    static List<Binding> decode(String raw) {
        List<Binding> out = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            String[] parts = t.split(",");
            if (parts.length < 3) continue;
            try {
                int k = Integer.parseInt(parts[0].trim());
                int cl = Integer.parseInt(parts[1].trim());
                String act = parts[2].trim();
                if (k >= 0 && isValidAction(act)) {
                    out = upsert(out, k, cl, act);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }
}
