package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java registry and safety rules for the 6 customizable quick-action tiles (2x3 grid) on the
 * BYD Pulse Launcher home screen next to Sunshade.
 *
 * Each slot has two independent assignments:
 * - In Park: ANY action (Park-only hardware controls, Modes, or non-gated controls).
 * - While Driving: ONLY non-Park-gated controls (never seats/windows/mirrors/tailgate/modes).
 */
final class HomeTiles {
    static final int SLOT_COUNT = 6;

    // Non-gated (safe in Park AND while Driving)
    static final String ADAPTIVE = "adaptive";
    static final String SEMI_BEAM = "semi_beam";
    static final String REAR_DEF = "rear_def";
    static final String HILL_CTRL = "hill_ctrl";
    static final String FRONT_DEF = "front_def";
    static final String RECIRC = "recirc";
    static final String AC_POWER = "ac_power";
    static final String NIGHT_DIM = "night_dim";
    static final String WHEEL_HEAT = "wheel_heat";
    static final String LIVE_DASH = "live_dash";
    static final String CABIN_REFRESH = "cabin_refresh";
    static final String FAV_CONTACTS = "fav_contacts";
    static final String FAV_CALL_PREFIX = "fav_call:";

    // Optional hold-only special IDs
    static final String NONE = "none";
    static final String WINDOWS_FULL = "windows_full";

    // Park-only (hardware movement or parked Modes)
    static final String WINDOWS = "windows";
    static final String MIRRORS = "mirrors";
    static final String TAILGATE = "tailgate";
    static final String CAR_WASH = "car_wash";
    static final String PET_MODE = "pet_mode";
    static final String VALET_MODE = "valet_mode";
    static final String SCREEN_CLEAN = "screen_clean";

    static final class Item {
        final String id;
        final String shortLabel;
        final String pickerLabel;
        final boolean parkOnly;

        Item(String id, String shortLabel, String pickerLabel, boolean parkOnly) {
            this.id = id;
            this.shortLabel = shortLabel;
            this.pickerLabel = pickerLabel;
            this.parkOnly = parkOnly;
        }
    }

    static final Item[] ALL = {
            // Park-only hardware & modes first in Park picker
            new Item(WINDOWS, "Windows", "Windows (Vent 10% / Close)", true),
            new Item(MIRRORS, "Mirrors", "Side Mirrors (Fold / Unfold)", true),
            new Item(TAILGATE, "Tailgate", "Tailgate (Open / Close / Stop)", true),
            new Item(CAR_WASH, "Car Wash", "Mode: Car Wash", true),
            new Item(PET_MODE, "Pet Mode", "Mode: Pet / Away", true),
            new Item(VALET_MODE, "Valet", "Mode: Valet", true),
            new Item(SCREEN_CLEAN, "Clean", "Mode: Screen Clean", true),
            // Non-gated controls (available both in Park and while Driving)
            new Item(ADAPTIVE, "Adaptive", "Adaptive Lights (Auto High Beam)", false),
            new Item(REAR_DEF, "Rear Def", "Rear & Mirror Defrost", false),
            new Item(HILL_CTRL, "Hill Ctrl", "Hill Descent Control (HDC)", false),
            new Item(FRONT_DEF, "Front Def", "Front Windscreen Defrost", false),
            new Item(RECIRC, "Recirc", "Cabin Air (Recirculate / Fresh)", false),
            new Item(AC_POWER, "A/C", "Climate A/C Power", false),
            new Item(NIGHT_DIM, "Night 5%", "Night Highway Dim (5%)", false),
            new Item(WHEEL_HEAT, "Wheel", "Heated Steering Wheel", false),
            new Item(CABIN_REFRESH, "Defog", "Cabin Refresh / Rapid Defog (2 min)", false),
            new Item(FAV_CONTACTS, "Fav Call", "Quick Call Favourite Contacts", false),
            new Item(LIVE_DASH, "Live", "Live Monitor / Dash", false),
    };

    private static final String[] PARK_DEFAULTS = {
            WINDOWS, MIRRORS, TAILGATE,
            CAR_WASH, PET_MODE, SCREEN_CLEAN
    };
    private static final String[] DRIVE_DEFAULTS = {
            ADAPTIVE, REAR_DEF, HILL_CTRL,
            FRONT_DEF, RECIRC, NIGHT_DIM
    };

    private HomeTiles() {
    }

    static int clampSlot(int slot) {
        if (slot < 0) return 0;
        if (slot >= SLOT_COUNT) return SLOT_COUNT - 1;
        return slot;
    }

    static String defaultFor(int slot, boolean driving) {
        int s = clampSlot(slot);
        return driving ? DRIVE_DEFAULTS[s] : PARK_DEFAULTS[s];
    }

    static Item find(String id) {
        if (id == null) return null;
        for (Item it : ALL) {
            if (it.id.equals(id)) return it;
        }
        return null;
    }

    static boolean isDirectCall(String id) {
        return id != null && id.startsWith(FAV_CALL_PREFIX) && id.length() > FAV_CALL_PREFIX.length();
    }

    static String directCallId(String cleanNumber) {
        return FAV_CALL_PREFIX + (cleanNumber == null ? "" : cleanNumber);
    }

    static String directCallNumber(String id) {
        return isDirectCall(id) ? id.substring(FAV_CALL_PREFIX.length()) : "";
    }

    static boolean isAllowedWhileDriving(String id) {
        if (isDirectCall(id)) return true;
        Item it = find(id);
        return it != null && !it.parkOnly;
    }

    /**
     * Resolves a saved slot ID to a guaranteed-valid action ID for the current state.
     * Enforces that Park-only items can never be active while Driving.
     */
    static String resolve(int slot, boolean driving, String savedId) {
        if (isDirectCall(savedId)) return savedId;
        Item it = find(savedId);
        if (it == null) return defaultFor(slot, driving);
        if (driving && it.parkOnly) return defaultFor(slot, true);
        return it.id;
    }

    /** Returns the list of selectable actions for the picker in Park or while Driving. */
    static List<Item> optionsFor(boolean driving) {
        List<Item> out = new ArrayList<>();
        for (Item it : ALL) {
            if (!driving || !it.parkOnly) out.add(it);
        }
        return out;
    }

    static final Item ITEM_NONE = new Item(NONE, "None", "None (No Hold Action)", false);
    static final Item ITEM_WINDOWS_FULL = new Item(WINDOWS_FULL, "Win 100%", "Windows 100% (Open / Close All)", true);

    static String defaultHoldFor(int slot, boolean driving) {
        if (!driving && clampSlot(slot) == 0) return WINDOWS_FULL;
        return NONE;
    }

    static Item findHold(String id) {
        if (id == null || NONE.equals(id)) return ITEM_NONE;
        if (WINDOWS_FULL.equals(id)) return ITEM_WINDOWS_FULL;
        return find(id);
    }

    static String resolveHold(int slot, boolean driving, String savedId) {
        if (savedId == null) return defaultHoldFor(slot, driving);
        if (NONE.equals(savedId)) return NONE;
        if (isDirectCall(savedId)) return savedId;
        Item it = findHold(savedId);
        if (it == null) return defaultHoldFor(slot, driving);
        if (driving && it.parkOnly) return NONE;
        return it.id;
    }

    static List<Item> holdOptionsFor(boolean driving) {
        List<Item> out = new ArrayList<>();
        out.add(ITEM_NONE);
        if (!driving) out.add(ITEM_WINDOWS_FULL);
        for (Item it : ALL) {
            if (!driving || !it.parkOnly) out.add(it);
        }
        return out;
    }

    static String holdPrefKey(int slot, boolean driving) {
        return (driving ? "home_tile_hold_drive_" : "home_tile_hold_park_") + clampSlot(slot);
    }

    static String prefKey(int slot, boolean driving) {
        return (driving ? "home_tile_drive_" : "home_tile_park_") + clampSlot(slot);
    }
}
