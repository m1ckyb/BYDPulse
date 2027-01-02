package au.jaso.naglab;

import java.util.List;
import java.util.Locale;

/**
 * Pure-Java logic for BYD Pulse-exclusive in-car features:
 * - Regenerative braking level at car start (Off / Standard / High)
 * - Live telemetry formatting (TPMS tyre pressures, drive mode, regen, 12V)
 */
final class PulseFeatures {
    private PulseFeatures() {
    }

    /** Saved "Regen at start" choices: 0 = leave alone, 1 = Standard, 2 = High. */
    static final int REGEN_OFF = 0, REGEN_STANDARD = 1, REGEN_HIGH = 2;
    static final String[] REGEN_WORDS = {"Off", "Standard", "High"};

    /** Tailgate voiceCtlBackDoor codes (proven on Sealion 7 DiLink 5). */
    static final int TAILGATE_OPEN = 1, TAILGATE_STOP = 2, TAILGATE_CLOSE = 3;

    /** Sunshade quick actions. */
    static final int SHADE_OPEN = 1, SHADE_CLOSE = 2, SHADE_HALF = 3, SHADE_STOP = 4;

    /** Tailgate Open and Close wait for Park; Stop is always allowed in any gear. */
    static boolean parkOnlyTailgate(int code) {
        return code != TAILGATE_STOP;
    }

    /** What the car reads after a write, against what was asked. The car's reply to a write
     *  doesn't say whether it took it, so the reading is the only answer there is. */
    static final int UNREAD = -1, NOT_TAKEN = 0, TOOK = 1;

    /** Windows: asked for closed (0) or open (anything above), against the percent read back. */
    static int windowsTook(int askedPct, int readPct) {
        if (readPct < 0) return UNREAD;
        return (askedPct > 0) == (readPct > 0) ? TOOK : NOT_TAKEN;
    }

    /** Long-press target on the Launcher Windows tile: opens all 4 windows to 100% when closed
     *  or only vented (< 80%), and closes all 4 (0%) when already open (>= 80%). */
    static int windowHoldTargetPct(int curOpenPct) {
        return curOpenPct >= 80 ? 0 : 100;
    }

    /** Tailgate: Open or Close against the state read back (1 open, 0 closed, -1 unknown).
     *  Stop has no state to check. */
    static int tailgateTook(int code, int readState) {
        if (code == TAILGATE_STOP || readState < 0) return UNREAD;
        return (code == TAILGATE_OPEN) == (readState == 1) ? TOOK : NOT_TAKEN;
    }

    /** Drive mode (0 Normal .. 3 Snow) against the mode read back. */
    static int driveModeTook(int asked, int read) {
        if (read < 0) return UNREAD;
        return asked == read ? TOOK : NOT_TAKEN;
    }

    /** True when Park-only launcher controls (Windows, Tailgate Open/Close, Drive Mode) should
     *  appear active. Uses Seats.mayMove when gear is known; before the first gear reading
     *  (< 0), stays active only while stationary (NagService.pulseInPark still blocks any write
     *  when gear is unreadable). */
    static boolean parkControlsEnabled(int gear, float speed) {
        if (gear < 0) return Float.isNaN(speed) || speed <= 0.5f;
        return Seats.mayMove(gear, speed);
    }

    static boolean validRegen(int pick) {
        return pick >= REGEN_OFF && pick <= REGEN_HIGH;
    }

    static String regenLabel(int raw) {
        if (raw == 1) return "Standard";
        if (raw == 2) return "High";
        return "—";
    }

    static String driveModeLabel(int raw) {
        switch (raw) {
            case 0: return "Normal";
            case 1: return "Eco";
            case 2: return "Sport";
            case 3: return "Snow";
            default: return "—";
        }
    }

    /** Cycle Drive Mode: Normal (0) -> Eco (1) -> Sport (2) -> Snow (3) -> Normal (0). */
    static int nextDriveMode(int cur) {
        if (cur < 0 || cur > 3) return 0;
        return (cur + 1) % 4;
    }

    static final int TYRE_UNIT_AUTO = 0, TYRE_UNIT_PSI = 1, TYRE_UNIT_BAR = 2, TYRE_UNIT_KPA = 3;
    static final String[] TYRE_UNIT_WORDS = {"Auto", "PSI", "BAR", "kPa"};

    /** Auto-detect BYD TPMS raw unit (car reports tenths of its own unit:
     *  8..65 = tenths of BAR (0.8..6.5 BAR), 150..650 = tenths of PSI (15..65 PSI),
     *  1000..6500 = tenths of kPa (100..650 kPa), 0.8..6.5 = direct BAR). */
    static int detectTyreUnit(float raw) {
        if (Float.isNaN(raw) || raw <= 0f || raw >= 6500f) return TYRE_UNIT_PSI;
        if (raw >= 1000f) return TYRE_UNIT_KPA;
        if (raw >= 150f) return TYRE_UNIT_PSI;
        if (raw >= 100f) return TYRE_UNIT_KPA;
        if (raw >= 8f && raw <= 65f) return TYRE_UNIT_BAR;
        if (raw >= 0.8f && raw <= 6.5f) return TYRE_UNIT_BAR;
        return TYRE_UNIT_PSI;
    }

    /** Resolve display unit suffix ("PSI", "BAR", or "kPa") from user pref + live tyre readings. */
    static String tyreUnitSuffix(float fl, float fr, float rl, float rr, int prefUnit) {
        int u = prefUnit;
        if (u == TYRE_UNIT_AUTO) {
            float sample = (!Float.isNaN(fl) && fl > 0f && fl < 6500f) ? fl
                    : (!Float.isNaN(fr) && fr > 0f && fr < 6500f) ? fr
                    : (!Float.isNaN(rl) && rl > 0f && rl < 6500f) ? rl
                    : (!Float.isNaN(rr) && rr > 0f && rr < 6500f) ? rr : Float.NaN;
            u = Float.isNaN(sample) ? TYRE_UNIT_PSI : detectTyreUnit(sample);
        }
        return (u == TYRE_UNIT_BAR) ? "BAR" : (u == TYRE_UNIT_KPA) ? "kPa" : "PSI";
    }

    /** Convert BYD TPMS raw float (tenths of BAR 8..65, tenths of PSI 150..650, tenths of kPa 1000..6500,
     *  or direct BAR 0.8..6.5) to PSI for consistent alert threshold checks. */
    static float tyrePsi(float raw) {
        if (Float.isNaN(raw) || raw <= 0f || raw >= 6500f) return Float.NaN;
        if (raw >= 1000f) return (raw / 10f) * 0.145038f;   // tenths of kPa (e.g. 2900 -> 290 kPa -> 42.1 PSI)
        if (raw >= 150f && raw <= 650f) return raw / 10f;   // tenths of PSI (e.g. 423 -> 42.3 PSI)
        if (raw >= 100f && raw < 150f) return raw * 0.145038f; // direct kPa fallback
        if (raw >= 8f && raw <= 65f) return (raw / 10f) * 14.5038f; // tenths of BAR (e.g. 29 -> 2.9 BAR -> 42.1 PSI)
        if (raw >= 0.8f && raw <= 6.5f) return raw * 14.5038f;      // direct BAR (e.g. 2.5 -> 36.3 PSI)
        return Float.NaN;
    }

    /** Format just the numeric value (e.g. "2.9", "42.3", "290", or "–") in the target unit (Auto/PSI/BAR/kPa). */
    static String tyreNumberText(float raw, int prefUnit) {
        float psi = tyrePsi(raw);
        if (Float.isNaN(psi)) return "–";
        int u = (prefUnit == TYRE_UNIT_AUTO) ? detectTyreUnit(raw) : prefUnit;
        if (u == TYRE_UNIT_BAR) return String.format(Locale.US, "%.1f", psi / 14.5038f);
        if (u == TYRE_UNIT_KPA) return String.valueOf(Math.round(psi / 0.145038f));
        return String.format(Locale.US, "%.1f", psi);
    }

    /** Format value + unit label (e.g. "2.9 BAR", "42.3 PSI", "290 kPa", or "—"). */
    static String tyreText(float raw, int prefUnit) {
        String num = tyreNumberText(raw, prefUnit);
        if ("–".equals(num)) return "—";
        int u = (prefUnit == TYRE_UNIT_AUTO) ? detectTyreUnit(raw) : prefUnit;
        String unit = (u == TYRE_UNIT_BAR) ? "BAR" : (u == TYRE_UNIT_KPA) ? "kPa" : "PSI";
        return num + " " + unit;
    }

    /** Tyre alert level: 0 = normal, 1 = amber warning (<36 PSI or >3 PSI below highest tyre),
     *  2 = red critical (<32 PSI or >6 PSI below highest tyre). */
    static int tyreAlertLevel(float psi, float[] allPsi) {
        if (Float.isNaN(psi) || psi <= 0f) return 0;
        float maxOther = Float.NaN;
        if (allPsi != null) {
            for (float p : allPsi) {
                if (!Float.isNaN(p) && p > 0f && (Float.isNaN(maxOther) || p > maxOther)) {
                    maxOther = p;
                }
            }
        }
        float drop = Float.isNaN(maxOther) ? 0f : (maxOther - psi);
        if (psi < 32f || drop >= 6f) return 2;
        if (psi < 36f || drop >= 3f) return 1;
        return 0;
    }

    /** Format charging ETA minutes ("1h 25m", "38 min", or ""). */
    static String formatEta(int minutes) {
        if (minutes <= 0) return "";
        if (minutes < 60) return minutes + " min";
        int h = minutes / 60, m = minutes % 60;
        return m == 0 ? (h + "h") : (h + "h " + m + "m");
    }

    /** Compact single-line summary for the Launcher Current Trip strip. */
    static String formatTripStrip(Trips.Trip t) {
        if (t == null || t.km < 0.1f) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "TRIP  ·  %.1f km", t.km));
        if (t.kwh > 0.05f && t.km >= 0.5f) {
            float eff = t.kwh * 100f / t.km;
            if (eff > 3f && eff < 80f) {
                sb.append(String.format(Locale.US, "  ·  %.1f kWh/100km", eff));
            }
        }
        if (t.min > 0) sb.append("  ·  ").append(t.min).append(" min");
        return sb.toString();
    }

    /** Format a TPMS float reading using auto-detected unit (BAR / PSI / kPa). */
    static String tyreText(float raw) {
        return tyreText(raw, TYRE_UNIT_AUTO);
    }

    static String voltage12vLabel(int raw) {
        return voltage12vLabel(raw, 0);
    }

    static String voltage12vLabel(int raw, int undervoltage) {
        if (undervoltage == 2) return "Low";
        if (raw == 0) return "Low";
        if (raw == 1) return "Normal";
        if (raw == 2) return "High";
        return raw > 0 ? String.valueOf(raw) : "—";
    }

    /** Sanitize BYD ICarBodyService.getEnginePower raw kW (-250..+450); filler sentinels become NaN. */
    static float sanitizePowerKw(int raw) {
        if (raw < -250 || raw > 450) return Float.NaN;
        return raw;
    }

    /** Format live traction/regen kW for the cockpit meter (negative = regen, positive = usage). */
    static String powerKwText(float kw) {
        if (Float.isNaN(kw)) return "— kW";
        int r = Math.round(kw);
        if (r > 0) return "+" + r + " kW";
        if (r < 0) return r + " kW";
        return "0 kW";
    }

    /** Immutable-style snapshot of live DiLink 5 telemetry for the Pulse tab & Launcher. */
    static final class Telemetry {
        float fl = Float.NaN, fr = Float.NaN, rl = Float.NaN, rr = Float.NaN;
        float tyreTemp = Float.NaN; // °C from getTyreTemperatureValue (valid -40..150)
        int sunshadePct = -1;
        int regen = -1;
        int driveMode = -1;
        int battery12v = -1;
        int undervoltage12v = 0;
        int tailgateState = -1;   // 1 = open, 0 = closed, -1 = unknown
        int windowOpenPct = -1;   // 0..100 or -1 = unknown
        int gear = -1;            // 1 = P, 2 = R, 3 = N, 4 = D, -1 = unknown
        int adaptiveLights = -1;  // 1 = on, 0 = off, -1 = unknown
        int highBeam = -1;        // 1 = on, 0 = off, -1 = unknown
        int aiLight2B4 = -1;      // raw getAiDistanceLight2B4State
        int aiLight316 = -1;      // raw getAiDistanceLight316State
        int hillControl = -1;     // 1 = on, 0 = off, -1 = unknown
        int wirelessCharging = -1;// 1 = on, 0 = off, -1 = unknown
        int pm25In = -1, pm25Out = -1; // ug/m3, -1 = unknown
        int acOn = -1;            // 1 = on, 0 = off, -1 = unknown
        int defrostFront = -1, defrostRear = -1; // 1 = on, 0 = off, -1 = unknown
        int acCycleMode = -1;     // 1 = recirc (inloop), 0 = fresh (outloop), -1 = unknown
        int acWindLevel = -1;     // 0..7 or -1 = unknown
        int acWindMode = -1;      // 1=Face, 2=Face+Foot, 3=Foot, 4=Foot+Def, 5=Defrost
        int acSync = -1;          // 1=synced/unified, 0=dual/separate, -1=unknown
        int doorMask = 0;         // bit 0=FL, 1=FR, 2=RL, 3=RR, 4=Hood, 5=Tailgate
        boolean lampsOn = false;  // low beam / high beam / side lamps active
        boolean highBeamOn = false; // high beam active
        boolean brakeOn = false;  // brake lamp / pedal active
        int turnSignal = 0;       // 0=off, 1=left, 2=right, 3=hazard
        int lockCloseWindows = -1; // 1=on, 0=off, -1=unsupported
        int rainCloseWindows = -1; // 1=on, 0=off, -1=unsupported
        int autoWiper = -1;        // 1=on, 0=off, -1=unsupported
        int overspeedLock = -1;    // 1=on, 0=off, -1=unsupported
        int mirrorAutoFold = -1;   // 1=on, 0=off, -1=unsupported
        int mirrorsFolded = -1;   // 1=folded, 0=unfolded, -1=unknown
        int headlightLevel = -1;  // 1..11 (0..5 in 0.5 steps), -1=unknown
        int welcomeLights = -1;   // 1=on, 0=off, -1=unknown
        int ambientArea = -1;     // 1=front, 2=rear, 3=whole, -1=unknown
        int ambientColor = -1;    // 1..127 palette index, -1=unknown
        int ambientBrightness = -1; // 0..5 UI step, -1=unknown
        int ambientDynamic = -1;  // 1=on, 0=off, -1=unknown
        int ambientRhythm = -1;   // 1=on, 0=off, -1=unknown
        int hudState = -1;        // 1=on, 0=off, -1=unknown
        int hudHeight = -1;       // 1..21, -1=unknown
        int hudBrightness = -1;   // 1..11, -1=unknown
        int hudAngle = -1;        // 1..11, -1=unknown
        int hudMode = -1;         // 1=Classic, 2=Snow, -1=unknown
        int hudNav = -1;          // 1=on, 0=off, -1=unknown
        int hudDriver = -1;       // 1=on, 0=off, -1=unknown
        float outsideTemp = Float.NaN;
        float livePowerKw = Float.NaN;
        int mainTemp = -1, deputyTemp = -1;
    }

    /** Real-world range estimate computed from actual logged trips + live BMS remaining kWh. */
    static final class RealRange {
        int realKm = -1;       // remaining km at recent mixed efficiency
        int fullKm = -1;       // 100% charge km at recent mixed efficiency
        float recentEff = Float.NaN;   // kWh/100km
        int cityKm = -1;       // remaining km at city (<60 km/h) efficiency
        float cityEff = Float.NaN;
        int hwyKm = -1;        // remaining km at highway (>=80 km/h) efficiency
        float hwyEff = Float.NaN;
        float sampleKm;
    }

    /** Calculate real-world range from logged trips (oldest->newest) + current live reading. */
    static RealRange calcRealRange(List<Trips.Trip> trips, Trips.Reading live) {
        RealRange out = new RealRange();
        if (live == null) return out;

        // 1. Remaining & full-pack kWh from live BMS reading (or fallback from trips + SoC)
        float remKwh = Float.NaN;
        float fullKwh = Float.NaN;
        if (!Float.isNaN(live.bat) && live.bat > 0f) {
            remKwh = live.bat;
            if (live.soc >= 5) fullKwh = live.bat * 100f / live.soc;
        }
        if (Float.isNaN(fullKwh) && trips != null) {
            for (int i = trips.size() - 1; i >= 0; i--) {
                Trips.Trip t = trips.get(i);
                if (!Float.isNaN(t.batEnd) && t.batEnd > 0f && t.socEnd >= 10) {
                    fullKwh = t.batEnd * 100f / t.socEnd;
                    break;
                }
            }
        }
        if (Float.isNaN(remKwh) && !Float.isNaN(fullKwh) && live.soc >= 0) {
            remKwh = fullKwh * live.soc / 100f;
        }
        if (Float.isNaN(remKwh) || remKwh <= 0f) return out;

        // 2. Sample recent trips (newest -> oldest) up to 500 km each for mixed, city, and highway
        float recKm = 0f, recKwh = 0f;
        float cityKm = 0f, cityKwh = 0f;
        float hwyKm = 0f, hwyKwh = 0f;
        if (trips != null) {
            for (int i = trips.size() - 1; i >= 0; i--) {
                Trips.Trip t = trips.get(i);
                if (t == null || t.km < 1f || Float.isNaN(t.kwh) || t.kwh <= 0f) continue;
                float eff = t.kwh / t.km * 100f;
                if (eff < 5f || eff > 60f) continue;

                if (recKm < 500f) {
                    recKm += t.km;
                    recKwh += t.kwh;
                }
                if (t.min >= 3) {
                    float avgKmh = t.km / (t.min / 60f);
                    if (avgKmh < 60f && cityKm < 500f) {
                        cityKm += t.km;
                        cityKwh += t.kwh;
                    } else if (avgKmh >= 80f && hwyKm < 500f) {
                        hwyKm += t.km;
                        hwyKwh += t.kwh;
                    }
                }
                if (recKm >= 500f && cityKm >= 500f && hwyKm >= 500f) break;
            }
        }

        // 3. Recent mixed efficiency (fallback to car lifetime counter if < 10 km of logged trips)
        if (recKm >= 10f && recKwh > 0f) {
            out.recentEff = recKwh / recKm * 100f;
            out.sampleKm = recKm;
        } else if (!Float.isNaN(live.life) && !Float.isNaN(live.odo) && live.odo >= 100f && live.life > 0f) {
            float lifeEff = live.life / live.odo * 100f;
            if (lifeEff >= 8f && lifeEff <= 45f) {
                out.recentEff = lifeEff;
                out.sampleKm = live.odo;
            }
        }

        if (!Float.isNaN(out.recentEff) && out.recentEff > 0f) {
            out.realKm = Math.round(remKwh / out.recentEff * 100f);
            if (!Float.isNaN(fullKwh) && fullKwh > 0f) {
                out.fullKm = Math.round(fullKwh / out.recentEff * 100f);
            }
        }
        if (cityKm >= 10f && cityKwh > 0f) {
            out.cityEff = cityKwh / cityKm * 100f;
            out.cityKm = Math.round(remKwh / out.cityEff * 100f);
        }
        if (hwyKm >= 10f && hwyKwh > 0f) {
            out.hwyEff = hwyKwh / hwyKm * 100f;
            out.hwyKm = Math.round(remKwh / out.hwyEff * 100f);
        }
        return out;
    }

    /** Format BYD radio band + raw frequency into a clean display string (FM MHz, AM kHz, DAB).
     *  Handles FM in kHz (87500..108000), 10-kHz units (8750..10800), or tenths of MHz (875..1080),
     *  and AM in kHz (520..1710). */
    static String formatRadioFreq(int band, int freqRaw) {
        if (band == 2) return "DAB Radio";
        if (freqRaw >= 87500 && freqRaw <= 108000) {
            return String.format(Locale.US, "FM %.1f MHz", freqRaw / 1000f);
        }
        if (freqRaw >= 8750 && freqRaw <= 10800) {
            return String.format(Locale.US, "FM %.1f MHz", freqRaw / 100f);
        }
        if (band == 0 && freqRaw >= 875 && freqRaw <= 1080) {
            return String.format(Locale.US, "FM %.1f MHz", freqRaw / 10f);
        }
        if (freqRaw >= 520 && freqRaw <= 1710) {
            return "AM " + freqRaw + " kHz";
        }
        if (band == 0) return "FM Radio";
        if (band == 1) return "AM Radio";
        return "BYD Radio";
    }

    /** Extract [title, artist] from the TextViews of BYD's MusicWidgetProvider RemoteViews,
     *  ignoring empty strings, timestamps ("01:23", "--:--"), and generic placeholder labels. */
    static String[] pickWidgetText(List<String> rawTexts) {
        String title = "";
        String artist = "";
        if (rawTexts != null) {
            for (String s : rawTexts) {
                if (s == null) continue;
                String t = s.trim();
                if (t.isEmpty()) continue;
                // Skip time counters like "00:00", "3:45", "--:--"
                if (t.matches("^[0-9\\-]{1,2}:[0-9\\-]{2}(:[0-9\\-]{2})?$")) continue;
                if (title.isEmpty()) {
                    title = t;
                } else if (artist.isEmpty() && !t.equalsIgnoreCase(title)) {
                    artist = t;
                    break;
                }
            }
        }
        return new String[]{title, artist};
    }

    static final String DEFAULT_PET_MESSAGE =
            "I'll be right back.\nThe A/C is on and the cabin is comfortable.";

    /** Pet / Camp Mode display message: uses custom text when set, otherwise the default message. */
    static String petModeMessage(String custom) {
        if (custom == null) return DEFAULT_PET_MESSAGE;
        String t = custom.trim();
        return t.isEmpty() ? DEFAULT_PET_MESSAGE : t;
    }

    /** Door bitmask flags for Telemetry.doorMask (Car Comes Alive visualizer). */
    static final int DOOR_FL = 1, DOOR_FR = 2, DOOR_RL = 4, DOOR_RR = 8, DOOR_HOOD = 16, DOOR_BOOT = 32;

    /** Normalize body:getTurnLightState (1/0=off, 2=left, 4=right, 6=hazard) to 0..3. */
    static int normalizeTurnSignal(int raw) {
        if (raw == 2) return 1;
        if (raw == 4) return 2;
        if (raw == 6) return 3;
        return 0;
    }

    /** Normalize DiLink 5 ISettingService boolean toggle (1=on, 2/0=off, else -1 unsupported). */
    static int normalizeSettingToggle(int raw) {
        if (raw == 1) return 1;
        if (raw == 2 || raw == 0) return 0;
        return -1;
    }

    /** Launcher dynamic accent modes: 0 = Default Cyan, 1 = Driver / Ambient colour, 2 = Pace (power). */
    static final int ACCENT_DEFAULT = 0, ACCENT_DRIVER = 1, ACCENT_PACE = 2;
    static final String[] ACCENT_WORDS = {"Default", "Driver", "Pace"};

    /** App theme modes: 0 = Dark (Cyber-Obsidian), 1 = Light (Clean Daylight), 2 = Auto (follows BYD Day/Night). */
    static final int THEME_DARK = 0, THEME_LIGHT = 1, THEME_AUTO = 2;
    static final String[] THEME_WORDS = {"Dark", "Light", "Auto (Car)"};

    static boolean isLightTheme(int mode, boolean carDay) {
        if (mode == THEME_LIGHT) return true;
        if (mode == THEME_AUTO) return carDay;
        return false;
    }

    static int clampAcTemp(int temp) {
        return Math.max(17, Math.min(33, temp));
    }

    /** Formats whole-degree BYD A/C setpoint with LO (<=17) and HI (>=33) endpoints. */
    static String acTempLabel(int temp) {
        if (temp <= 0) return "—";
        if (temp <= 17) return "LO";
        if (temp >= 33) return "HI";
        return temp + "°C";
    }

    /** Computes dynamic Pace accent colour from live traction power & charging state. */
    static int paceAccentColor(float powerKw, boolean charging) {
        if (charging) return BrandConfig.GREEN;
        if (Float.isNaN(powerKw) || powerKw <= 15f) return BrandConfig.ACCENT;
        if (powerKw < 45f) return 0xFF38BDF8;   // brisk cruise sky blue
        if (powerKw < 90f) return BrandConfig.WARN; // amber acceleration
        return 0xFFEF4444;                      // hard acceleration red
    }

    static String effText(float kwhPer100) {
        if (Float.isNaN(kwhPer100) || kwhPer100 <= 0f) return "—";
        return String.format(Locale.US, "%.1f kWh/100km", kwhPer100);
    }
}
