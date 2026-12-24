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
                HomeTiles.NIGHT_DIM, HomeTiles.WHEEL_HEAT, HomeTiles.LIVE_DASH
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

        System.out.println("HomeTilesTest: ok");
    }
}
