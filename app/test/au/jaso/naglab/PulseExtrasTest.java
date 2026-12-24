package au.jaso.naglab;

public final class PulseExtrasTest {
    private static int fails;

    public static void main(String[] args) {
        // Screen brightness: 5..100% <-> 0..255, never below 5%
        eq(PulseExtras.brightnessPctOf(-1), -1);
        eq(PulseExtras.brightnessPctOf(256), -1);
        eq(PulseExtras.brightnessPctOf(0), 5);
        eq(PulseExtras.brightnessPctOf(255), 100);
        eq(PulseExtras.brightnessPctOf(213), 83);
        eq(PulseExtras.brightnessRawOf(0), 13);
        eq(PulseExtras.brightnessRawOf(5), 13);
        eq(PulseExtras.brightnessRawOf(100), 255);
        for (int p = 5; p <= 100; p += 5) {
            eq(PulseExtras.brightnessPctOf(PulseExtras.brightnessRawOf(p)), p);
        }

        // Headlight height: 1..11 -> 0 to 5 in 0.5 steps
        eq(PulseExtras.clampHeadlightLevel(0), 1);
        eq(PulseExtras.clampHeadlightLevel(12), 11);
        eq(PulseExtras.headlightLabel(1), "0");
        eq(PulseExtras.headlightLabel(2), "0.5");
        eq(PulseExtras.headlightLabel(3), "1");
        eq(PulseExtras.headlightLabel(11), "5");
        eq(PulseExtras.headlightLabel(0), "—");

        // Seat & mirror movement gate: Park + 0 km/h + front doors closed (0)
        eq(PulseExtras.mayMoveSeatOrMirror(Trips.GEAR_P, 0f, 0), true);
        eq(PulseExtras.mayMoveSeatOrMirror(Trips.GEAR_P, 0f, 1), false);   // door open
        eq(PulseExtras.mayMoveSeatOrMirror(Trips.GEAR_P, 0f, -1), false);  // unreadable door = unsafe
        eq(PulseExtras.mayMoveSeatOrMirror(Trips.GEAR_P, 3f, 0), false);   // moving
        eq(PulseExtras.mayMoveSeatOrMirror(4, 0f, 0), false);              // Drive

        // Ambient lighting helpers
        eq(PulseExtras.clampAmbientArea(1), 1);
        eq(PulseExtras.clampAmbientArea(2), 2);
        eq(PulseExtras.clampAmbientArea(3), 3);
        eq(PulseExtras.clampAmbientArea(99), 3);
        eq(PulseExtras.ambientAreaLabel(1), "Front");
        eq(PulseExtras.ambientAreaLabel(2), "Rear");
        eq(PulseExtras.ambientAreaLabel(3), "Whole");
        eq(PulseExtras.ambientBrightnessToWire(0), 1);
        eq(PulseExtras.ambientBrightnessToWire(5), 6);
        eq(PulseExtras.ambientBrightnessFromWire(1), 0);
        eq(PulseExtras.ambientBrightnessFromWire(6), 5);
        eq(PulseExtras.ambientBrightnessFromWire(0), -1);

        // Spoken alerts whitelist & command builder
        eq(PulseExtras.spokenAlertPutCommand("byd_seatbelt_toggle", false), "settings put system byd_seatbelt_toggle 0");
        eq(PulseExtras.spokenAlertPutCommand("dms_waring_tips", true), "settings put system dms_waring_tips 1");
        eq(PulseExtras.spokenAlertPutCommand("arbitrary; rm -rf /", false), null);
        eq(PulseExtras.findSpokenAlert("byd_report_toggle").safety, true);
        eq(PulseExtras.findSpokenAlert("dms_waring_tips").safety, false);

        // Media volume helpers
        eq(PulseExtras.volumePct(15, 30), 50);
        eq(PulseExtras.volumePct(0, 30), 0);
        eq(PulseExtras.volumePct(30, 30), 100);
        eq(PulseExtras.volumeStep(50, 30), 15);
        eq(PulseExtras.volumeStep(100, 30), 30);

        if (fails > 0) {
            System.out.println("PulseExtrasTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("PulseExtrasTest: ok");
    }

    private static void eq(Object got, Object want) {
        if (want == null ? got != null : !want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }
}
