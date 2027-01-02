package au.jaso.naglab;

public final class PulseFeaturesTest {
    private static int fails;

    public static void main(String[] a) {
        eq(PulseFeatures.validRegen(PulseFeatures.REGEN_OFF), true);
        eq(PulseFeatures.validRegen(PulseFeatures.REGEN_STANDARD), true);
        eq(PulseFeatures.validRegen(PulseFeatures.REGEN_HIGH), true);
        eq(PulseFeatures.validRegen(-1), false);
        eq(PulseFeatures.validRegen(3), false);

        eq(PulseFeatures.regenLabel(1), "Standard");
        eq(PulseFeatures.regenLabel(2), "High");
        eq(PulseFeatures.regenLabel(0), "—");

        eq(PulseFeatures.driveModeLabel(0), "Normal");
        eq(PulseFeatures.driveModeLabel(1), "Eco");
        eq(PulseFeatures.driveModeLabel(2), "Sport");
        eq(PulseFeatures.driveModeLabel(3), "Snow");
        eq(PulseFeatures.driveModeLabel(-1), "—");

        eq(PulseFeatures.nextDriveMode(0), 1);
        eq(PulseFeatures.nextDriveMode(1), 2);
        eq(PulseFeatures.nextDriveMode(2), 3);
        eq(PulseFeatures.nextDriveMode(3), 0);
        eq(PulseFeatures.nextDriveMode(-1), 0);

        // Park only: tailgate Open and Close wait for Park; Stop is always allowed in any gear
        eq(PulseFeatures.parkOnlyTailgate(PulseFeatures.TAILGATE_OPEN), true);
        eq(PulseFeatures.parkOnlyTailgate(PulseFeatures.TAILGATE_CLOSE), true);
        eq(PulseFeatures.parkOnlyTailgate(PulseFeatures.TAILGATE_STOP), false);

        // Read back: what the car reads after a write, against what was asked
        eq(PulseFeatures.windowsTook(10, 10), PulseFeatures.TOOK);
        eq(PulseFeatures.windowsTook(10, 8), PulseFeatures.TOOK);       // open is open
        eq(PulseFeatures.windowsTook(10, 0), PulseFeatures.NOT_TAKEN);  // asked to vent, still shut
        eq(PulseFeatures.windowsTook(0, 0), PulseFeatures.TOOK);
        eq(PulseFeatures.windowsTook(0, 10), PulseFeatures.NOT_TAKEN);  // asked to close, still open
        eq(PulseFeatures.windowsTook(0, -1), PulseFeatures.UNREAD);     // no reading is not a "closed"
        eq(PulseFeatures.windowHoldTargetPct(-1), 100);
        eq(PulseFeatures.windowHoldTargetPct(0), 100);
        eq(PulseFeatures.windowHoldTargetPct(10), 100);
        eq(PulseFeatures.windowHoldTargetPct(80), 0);
        eq(PulseFeatures.windowHoldTargetPct(100), 0);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_OPEN, 1), PulseFeatures.TOOK);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_OPEN, 0), PulseFeatures.NOT_TAKEN);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_CLOSE, 0), PulseFeatures.TOOK);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_CLOSE, 1), PulseFeatures.NOT_TAKEN);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_CLOSE, -1), PulseFeatures.UNREAD);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_STOP, 1), PulseFeatures.UNREAD);
        eq(PulseFeatures.driveModeTook(2, 2), PulseFeatures.TOOK);
        eq(PulseFeatures.driveModeTook(2, 0), PulseFeatures.NOT_TAKEN);
        eq(PulseFeatures.driveModeTook(0, -1), PulseFeatures.UNREAD);

        // Launcher Park-only visual enablement (greyed out when driving / not in Park)
        eq(PulseFeatures.parkControlsEnabled(Trips.GEAR_P, 0f), true);
        eq(PulseFeatures.parkControlsEnabled(Trips.GEAR_P, 5f), false);
        eq(PulseFeatures.parkControlsEnabled(4, 0f), false);  // D
        eq(PulseFeatures.parkControlsEnabled(2, 0f), false);  // R
        eq(PulseFeatures.parkControlsEnabled(3, 0f), false);  // N
        eq(PulseFeatures.parkControlsEnabled(-1, 0f), true);
        eq(PulseFeatures.parkControlsEnabled(-1, Float.NaN), true);
        eq(PulseFeatures.parkControlsEnabled(-1, 12f), false);

        // BYD Radio frequency formatting
        eq(PulseFeatures.formatRadioFreq(0, 104300), "FM 104.3 MHz");
        eq(PulseFeatures.formatRadioFreq(0, 10430), "FM 104.3 MHz");
        eq(PulseFeatures.formatRadioFreq(0, 1043), "FM 104.3 MHz");
        eq(PulseFeatures.formatRadioFreq(1, 774), "AM 774 kHz");
        eq(PulseFeatures.formatRadioFreq(2, 0), "DAB Radio");
        eq(PulseFeatures.formatRadioFreq(0, 0), "FM Radio");

        // BYD MusicWidgetProvider text extraction (skips timestamps)
        String[] w1 = PulseFeatures.pickWidgetText(java.util.Arrays.asList("00:00", "--:--", "FM 104.3 MHz", "Triple M"));
        eq(w1[0], "FM 104.3 MHz");
        eq(w1[1], "Triple M");
        String[] w2 = PulseFeatures.pickWidgetText(java.util.Arrays.asList("3:21", "Smooth 95.3", "Smooth 95.3", "DAB+"));
        eq(w2[0], "Smooth 95.3");
        eq(w2[1], "DAB+");

        // Pet / Camp Mode message fallback
        eq(PulseFeatures.petModeMessage(null), PulseFeatures.DEFAULT_PET_MESSAGE);
        eq(PulseFeatures.petModeMessage("   "), PulseFeatures.DEFAULT_PET_MESSAGE);
        eq(PulseFeatures.petModeMessage("Back in 5 mins!"), "Back in 5 mins!");

        // TPMS Auto / PSI / BAR / kPa parsing, conversion & formatting
        eq(PulseFeatures.tyreText(423f), "42.3 PSI");
        eq(PulseFeatures.tyreText(435f), "43.5 PSI");
        eq(PulseFeatures.tyreText(29f), "2.9 BAR");       // tenths of BAR (EU car)
        eq(PulseFeatures.tyreText(24f), "2.4 BAR");
        eq(PulseFeatures.tyreText(2.5f), "2.5 BAR");      // direct BAR
        eq(PulseFeatures.tyreText(2900f), "290 kPa");     // tenths of kPa
        eq(PulseFeatures.tyreText(423f, PulseFeatures.TYRE_UNIT_BAR), "2.9 BAR");
        eq(PulseFeatures.tyreText(29f, PulseFeatures.TYRE_UNIT_PSI), "42.1 PSI");
        eq(PulseFeatures.tyreText(29f, PulseFeatures.TYRE_UNIT_KPA), "290 kPa");
        eq(PulseFeatures.tyreAlertLevel(PulseFeatures.tyrePsi(29f), new float[]{PulseFeatures.tyrePsi(29f)}), 0); // 2.9 BAR = 42.1 PSI -> normal!
        eq(PulseFeatures.tyreText(0f), "—");
        eq(PulseFeatures.tyreText(Float.NaN), "—");
        eq(PulseFeatures.tyreText(9999f), "—");

        eq(PulseFeatures.voltage12vLabel(1), "Normal");
        eq(PulseFeatures.voltage12vLabel(0), "Low");
        eq(PulseFeatures.voltage12vLabel(1, 1), "Normal");
        eq(PulseFeatures.voltage12vLabel(1, 2), "Low");
        eq(PulseFeatures.voltage12vLabel(-1), "—");

        eq(PulseFeatures.sanitizePowerKw(-45), -45f);
        eq(PulseFeatures.sanitizePowerKw(0), 0f);
        eq(PulseFeatures.sanitizePowerKw(120), 120f);
        eq(Float.isNaN(PulseFeatures.sanitizePowerKw(Integer.MIN_VALUE)), true);
        eq(Float.isNaN(PulseFeatures.sanitizePowerKw(65535)), true);
        eq(PulseFeatures.powerKwText(-24.4f), "-24 kW");
        eq(PulseFeatures.powerKwText(48.2f), "+48 kW");
        eq(PulseFeatures.powerKwText(0f), "0 kW");
        eq(PulseFeatures.powerKwText(Float.NaN), "— kW");

        // TPMS alert thresholds, charging ETA, and current trip strip
        float[] normalTyres = {41f, 41f, 41.5f, 41f};
        eq(PulseFeatures.tyreAlertLevel(41f, normalTyres), 0);
        eq(PulseFeatures.tyreAlertLevel(35.5f, normalTyres), 2);  // >6 PSI below 41.5 -> critical
        eq(PulseFeatures.tyreAlertLevel(37.5f, normalTyres), 1);  // 4 PSI drop -> amber warning
        eq(PulseFeatures.tyreAlertLevel(35.0f, new float[]{35f, 35f, 35f, 35f}), 1); // <36 PSI -> amber
        eq(PulseFeatures.tyreAlertLevel(31.0f, new float[]{31f, 31f, 31f, 31f}), 2); // <32 PSI -> red
        eq(PulseFeatures.formatEta(42), "42 min");
        eq(PulseFeatures.formatEta(85), "1h 25m");
        eq(PulseFeatures.formatEta(60), "1h");
        eq(PulseFeatures.formatEta(-1), "");
        Trips.Trip curTrip = new Trips.Trip();
        curTrip.km = 14.2f; curTrip.kwh = 2.3856f; curTrip.min = 18;
        eq(PulseFeatures.formatTripStrip(curTrip), "TRIP  ·  14.2 km  ·  16.8 kWh/100km  ·  18 min");

        // Real-world range tests
        java.util.List<Trips.Trip> trips = new java.util.ArrayList<>();
        Trips.Trip city = new Trips.Trip();
        city.km = 20f; city.kwh = 3.2f; city.min = 30; // 40 km/h, 16.0 kWh/100km
        Trips.Trip hwy = new Trips.Trip();
        hwy.km = 100f; hwy.kwh = 22.0f; hwy.min = 60; // 100 km/h, 22.0 kWh/100km
        trips.add(city);
        trips.add(hwy);

        Trips.Reading live = new Trips.Reading();
        live.bat = 42.0f; live.soc = 50; // 84.0 kWh full pack
        PulseFeatures.RealRange rr = PulseFeatures.calcRealRange(trips, live);
        // Combined: 25.2 kWh / 120 km = 21.0 kWh/100km -> 42.0 / 21.0 * 100 = 200 km, full = 400 km
        eq(rr.realKm, 200);
        eq(rr.fullKm, 400);
        eq(rr.cityKm, 263); // 42.0 / 16.0 * 100 = 262.5 -> 263
        eq(rr.hwyKm, 191);  // 42.0 / 22.0 * 100 = 190.9 -> 191
        eq(PulseFeatures.effText(rr.recentEff), "21.0 kWh/100km");

        // Climate LO/HI labels & bounds + Pace accent
        eq(PulseFeatures.clampAcTemp(10), 17);
        eq(PulseFeatures.clampAcTemp(22), 22);
        eq(PulseFeatures.clampAcTemp(40), 33);
        eq(PulseFeatures.acTempLabel(-1), "—");
        eq(PulseFeatures.acTempLabel(17), "LO");
        eq(PulseFeatures.acTempLabel(21), "21°C");
        eq(PulseFeatures.acTempLabel(33), "HI");
        eq(PulseFeatures.paceAccentColor(0f, true), BrandConfig.GREEN);
        eq(PulseFeatures.paceAccentColor(5f, false), BrandConfig.ACCENT);
        eq(PulseFeatures.paceAccentColor(60f, false), BrandConfig.WARN);
        eq(PulseFeatures.paceAccentColor(120f, false), 0xFFEF4444);

        if (fails > 0) {
            System.out.println("PulseFeaturesTest: " + fails + " FAILED");
            System.exit(1);
        }
        // App Theme (Dark / Light / Auto Car Day-Night) + BrandConfig palette switch
        eq(PulseFeatures.isLightTheme(PulseFeatures.THEME_DARK, true), false);
        eq(PulseFeatures.isLightTheme(PulseFeatures.THEME_DARK, false), false);
        eq(PulseFeatures.isLightTheme(PulseFeatures.THEME_LIGHT, true), true);
        eq(PulseFeatures.isLightTheme(PulseFeatures.THEME_LIGHT, false), true);
        eq(PulseFeatures.isLightTheme(PulseFeatures.THEME_AUTO, true), true);
        eq(PulseFeatures.isLightTheme(PulseFeatures.THEME_AUTO, false), false);
        eq(BrandConfig.applyPalette(true), true);
        eq(BrandConfig.isLight, true);
        eq(BrandConfig.applyPalette(false), true);
        eq(BrandConfig.isLight, false);

        // #21: turn signal & DiLink 5 setting toggle normalization
        eq(PulseFeatures.normalizeTurnSignal(0), 0);
        eq(PulseFeatures.normalizeTurnSignal(1), 0);
        eq(PulseFeatures.normalizeTurnSignal(2), 1);
        eq(PulseFeatures.normalizeTurnSignal(4), 2);
        eq(PulseFeatures.normalizeTurnSignal(6), 3);
        eq(PulseFeatures.normalizeTurnSignal(-1), 0);
        eq(PulseFeatures.normalizeSettingToggle(1), 1);
        eq(PulseFeatures.normalizeSettingToggle(2), 0);
        eq(PulseFeatures.normalizeSettingToggle(0), 0);
        eq(PulseFeatures.normalizeSettingToggle(-1), -1);
        eq(PulseFeatures.normalizeSettingToggle(99), -1);

        System.out.println("PulseFeaturesTest: ok");
    }

    private static void eq(Object got, Object want) {
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }
}
