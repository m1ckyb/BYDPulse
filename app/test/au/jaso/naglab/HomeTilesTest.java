package au.jaso.naglab;

import java.util.List;

public class HomeTilesTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        // Defaults for all 6 slots (2x3 grid beside Sunshade)
        check(HomeTiles.SLOT_COUNT == 6, "6 slots");
        check(HomeTiles.WINDOWS.equals(HomeTiles.defaultFor(0, false)), "park default 0");
        check(HomeTiles.MIRRORS.equals(HomeTiles.defaultFor(1, false)), "park default 1");
        check(HomeTiles.TAILGATE.equals(HomeTiles.defaultFor(2, false)), "park default 2");
        check(HomeTiles.CAR_WASH.equals(HomeTiles.defaultFor(3, false)), "park default 3");
        check(HomeTiles.PET_MODE.equals(HomeTiles.defaultFor(4, false)), "park default 4");
        check(HomeTiles.SCREEN_CLEAN.equals(HomeTiles.defaultFor(5, false)), "park default 5");
        check(HomeTiles.ADAPTIVE.equals(HomeTiles.defaultFor(0, true)), "drive default 0");
        check(HomeTiles.REAR_DEF.equals(HomeTiles.defaultFor(1, true)), "drive default 1");
        check(HomeTiles.HILL_CTRL.equals(HomeTiles.defaultFor(2, true)), "drive default 2");
        check(HomeTiles.FRONT_DEF.equals(HomeTiles.defaultFor(3, true)), "drive default 3");
        check(HomeTiles.RECIRC.equals(HomeTiles.defaultFor(4, true)), "drive default 4");
        check(HomeTiles.NIGHT_DIM.equals(HomeTiles.defaultFor(5, true)), "drive default 5");

        // Park-only items are strictly blocked while driving
        String[] parkOnlyIds = {
                HomeTiles.WINDOWS, HomeTiles.MIRRORS, HomeTiles.TAILGATE,
                HomeTiles.CAR_WASH, HomeTiles.PET_MODE, HomeTiles.VALET_MODE, HomeTiles.SCREEN_CLEAN
        };
        for (String id : parkOnlyIds) {
            check(!HomeTiles.isAllowedWhileDriving(id), id + " must be blocked while driving");
            check(HomeTiles.ADAPTIVE.equals(HomeTiles.resolve(0, true, id)),
                    "driving resolve falls back to safe default for " + id);
            check(id.equals(HomeTiles.resolve(0, false, id)),
                    "park resolve allows " + id);
        }

        // Non-gated items allowed in both Park and Driving
        String[] nonGatedIds = {
                HomeTiles.ADAPTIVE, HomeTiles.REAR_DEF, HomeTiles.HILL_CTRL,
                HomeTiles.FRONT_DEF, HomeTiles.RECIRC, HomeTiles.AC_POWER,
                HomeTiles.NIGHT_DIM, HomeTiles.WHEEL_HEAT, HomeTiles.CABIN_REFRESH,
                HomeTiles.FAV_CONTACTS, HomeTiles.LIVE_DASH
        };
        for (String id : nonGatedIds) {
            check(HomeTiles.isAllowedWhileDriving(id), id + " allowed while driving");
            check(id.equals(HomeTiles.resolve(1, true, id)), "driving resolve keeps " + id);
            check(id.equals(HomeTiles.resolve(1, false, id)), "park resolve keeps " + id);
        }

        // Picker options filtering
        List<HomeTiles.Item> driveOpts = HomeTiles.optionsFor(true);
        List<HomeTiles.Item> parkOpts = HomeTiles.optionsFor(false);
        check(driveOpts.size() == nonGatedIds.length, "drive options count");
        check(parkOpts.size() == HomeTiles.ALL.length, "park options count");
        for (HomeTiles.Item it : driveOpts) {
            check(!it.parkOnly, "no parkOnly item in driving picker: " + it.id);
        }

        // Unknown / null saved IDs fall back safely
        check(HomeTiles.MIRRORS.equals(HomeTiles.resolve(1, false, null)), "null park fallback");
        check(HomeTiles.REAR_DEF.equals(HomeTiles.resolve(1, true, "bogus")), "unknown drive fallback");

        // Hold (long-press) actions: defaults, safety gating, and options
        check(HomeTiles.WINDOWS_FULL.equals(HomeTiles.defaultHoldFor(0, false)), "park slot 0 default hold is Win 100%");
        check(HomeTiles.NONE.equals(HomeTiles.defaultHoldFor(1, false)), "park slot 1 default hold is None");
        check(HomeTiles.NONE.equals(HomeTiles.defaultHoldFor(0, true)), "drive slot 0 default hold is None");
        check(HomeTiles.NONE.equals(HomeTiles.resolveHold(0, true, HomeTiles.WINDOWS_FULL)),
                "park-only hold Win 100% blocked while driving");
        check(HomeTiles.NONE.equals(HomeTiles.resolveHold(1, true, HomeTiles.CAR_WASH)),
                "park-only hold Car Wash blocked while driving");
        check(HomeTiles.NIGHT_DIM.equals(HomeTiles.resolveHold(1, true, HomeTiles.NIGHT_DIM)),
                "non-gated hold allowed while driving");
        check(HomeTiles.VALET_MODE.equals(HomeTiles.resolveHold(2, false, HomeTiles.VALET_MODE)),
                "park-only hold allowed in park");
        check(HomeTiles.NONE.equals(HomeTiles.resolveHold(0, false, HomeTiles.NONE)),
                "explicit None clears default hold");
        List<HomeTiles.Item> driveHoldOpts = HomeTiles.holdOptionsFor(true);
        for (HomeTiles.Item it : driveHoldOpts) {
            check(!it.parkOnly, "no parkOnly item in driving hold picker: " + it.id);
        }
        check(HomeTiles.NONE.equals(driveHoldOpts.get(0).id), "None is first hold option");

        // Direct-call favourite person tiles are allowed in both Park and Driving
        String callSarah = HomeTiles.directCallId("0412345678");
        check(HomeTiles.isDirectCall(callSarah), "isDirectCall true");
        check(!HomeTiles.isDirectCall(HomeTiles.FAV_CALL_PREFIX), "empty number not direct call");
        check("0412345678".equals(HomeTiles.directCallNumber(callSarah)), "directCallNumber extracted");
        check(HomeTiles.isAllowedWhileDriving(callSarah), "direct call allowed while driving");
        check(callSarah.equals(HomeTiles.resolve(2, true, callSarah)), "driving resolve keeps direct call");
        check(callSarah.equals(HomeTiles.resolve(2, false, callSarah)), "park resolve keeps direct call");
        check(callSarah.equals(HomeTiles.resolveHold(2, true, callSarah)), "driving hold resolve keeps direct call");

        System.out.println("HomeTilesTest: ok");
    }
}
