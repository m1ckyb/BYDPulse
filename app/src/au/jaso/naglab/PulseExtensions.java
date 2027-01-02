package au.jaso.naglab;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;
import java.util.List;

/**
 * Extension point for BYD Pulse-exclusive menu pages and features.
 * Lives cleanly outside Nag Killer's core screens so upstream updates merge without conflicts.
 */
final class PulseExtensions {
    static final int TAB_PULSE = 5;
    static final int TAB_PULSE_TELE = 6;
    static final int TAB_PULSE_SYS = 7;
    static final int TAB_PULSE_TILES = 8;
    static final int TAB_PULSE_TOOLS = 9;

    static boolean isPulseTab(int id) {
        return id == TAB_PULSE || id == TAB_PULSE_TELE || id == TAB_PULSE_SYS
                || id == TAB_PULSE_TILES || id == TAB_PULSE_TOOLS;
    }

    interface Tab {
        int id();
        String label();
        int glyph();
        View view();
        default boolean isLive() { return false; }
        default void selectSubTab(int idx) {}
        default void selectControlsTab(int idx) {}
        default int activeControlsTab() { return 0; }
        default void onEnter() {}
        default void onRender() {}
    }

    private PulseExtensions() {
    }

    static List<Tab> extraTabs(final MainActivity a) {
        return Collections.<Tab>singletonList(new PulseTab(a));
    }

    private static final class PulseTab implements Tab {
        private final MainActivity a;
        private final View root;
        private final ScrollView scroller;
        private final TextView pageTitle;
        private final TextView[] subTabBtns = new TextView[5];
        private final LinearLayout[] subTabPanes = new LinearLayout[5];
        private final TextView[] ctrlTabBtns = new TextView[3];
        private final LinearLayout[] ctrlTabPanes = new LinearLayout[3];
        private final TextView[] parkTileBtns = new TextView[HomeTiles.SLOT_COUNT];
        private final TextView[] driveTileBtns = new TextView[HomeTiles.SLOT_COUNT];
        private int activeSubTab = 0;
        private int activeCtrlTab = 0;
        private final TextView flVal, frVal, rlVal, rrVal;
        private final TextView modeVal, regenVal, shadeVal, v12Val, tempVal;
        private final TextView realRangeVal, cityRangeVal, hwyRangeVal;
        private final TextView adbStdVal, adbWireVal, adbPermVal, adbDiag, backupStatus;
        private final TextView keyStatusVal;
        private final LinearLayout keyBindingsBox;
        private final LinearLayout wifiRow;
        private final Toggle adbToggle, homeKeepToggle, keepWifiToggle, keyToggle;
        private TextView hlVal, welcomeBtn, lockWinBtn, rainWinBtn, autoWiperBtn, speedLockBtn, mirrorFoldBtn, ambDynBtn, ambRhyBtn, btPhoneBtn, moveProjBtn, pm25AutoBtn, hlDimBtn, appModeBtn, cabinRefreshBtn, avgSpeedBtn, avgSpeedDemoBtn, avgSpeedGrantBtn, avgSpeedStatusView;
        private TextView hudPowerBtn, hudModeBtn, hudHeightVal, hudAngleVal, hudBrightVal, hudNavBtn, hudDriverBtn;
        private TextView hudAutoBtn, hudAutoRangeVal, favContactsStatus;
        private Toggle abrpToggle;
        private TextView abrpStatusVal;
        private final TextView[] ambAreaBtns = new TextView[3];
        private final TextView[] ambBrightBtns = new TextView[6];
        private List<Trips.Trip> cachedTrips;
        private int cachedTripsVer = -1;

        PulseTab(final MainActivity a) {
            this.a = a;
            LinearLayout pg = new LinearLayout(a);
            pg.setOrientation(LinearLayout.VERTICAL);
            pg.setPadding(0, 0, 0, a.dp(28));

            pageTitle = a.text(Words.t("pulse_dock_controls"), 32, MainActivity.TEXT, false);
            pageTitle.setVisibility(View.GONE);

            // Sub-tab bar kept hidden because System/Telemetry/Controls are driven from MainActivity
            LinearLayout subBar = new LinearLayout(a);
            subBar.setVisibility(View.GONE);
            String[] subLabels = {"Controls", "Telemetry", "General", "Home Tiles", Words.t("pulse_sub_tools")};
            for (int i = 0; i < subLabels.length; i++) {
                final int idx = i;
                TextView tb = a.text(subLabels[i], 15, MainActivity.TEXT, true);
                tb.setGravity(Gravity.CENTER);
                tb.setSingleLine(true);
                tb.setClickable(true);
                subTabBtns[i] = tb;
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
                if (i > 0) tlp.leftMargin = a.dp(8);
                subBar.addView(tb, tlp);
                tb.setOnClickListener(v -> selectSubTab(idx));
            }
            pg.addView(subBar, new LinearLayout.LayoutParams(-1, -2));

            // ---- Card 3: Live Vehicle Telemetry (2-column: Tyre Pressures + Vehicle Status side-by-side) ----
            LinearLayout tele = a.card();
            tele.setPadding(a.dp(20), a.dp(14), a.dp(20), a.dp(14));
            tele.addView(a.text(Words.t("pulse_sys_live_tele"), 20, MainActivity.TEXT, true));

            flVal = a.text("—", 16, MainActivity.TEXT, true);
            frVal = a.text("—", 16, MainActivity.TEXT, true);
            rlVal = a.text("—", 16, MainActivity.TEXT, true);
            rrVal = a.text("—", 16, MainActivity.TEXT, true);

            LinearLayout tpCol = new LinearLayout(a);
            tpCol.setOrientation(LinearLayout.VERTICAL);
            TextView tpLbl = a.eyebrow("TYRE PRESSURES");
            tpLbl.setPadding(0, a.dp(8), 0, a.dp(6));
            tpCol.addView(tpLbl);

            LinearLayout tpTop = new LinearLayout(a);
            tpTop.addView(metricTile("FRONT LEFT", flVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(0, -2, 1f);
            trp.leftMargin = a.dp(8);
            tpTop.addView(metricTile("FRONT RIGHT", frVal), trp);
            tpCol.addView(tpTop, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout tpBot = new LinearLayout(a);
            tpBot.addView(metricTile("REAR LEFT", rlVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(0, -2, 1f);
            brp.leftMargin = a.dp(8);
            tpBot.addView(metricTile("REAR RIGHT", rrVal), brp);
            LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(-1, -2);
            tbp.topMargin = a.dp(8);
            tpCol.addView(tpBot, tbp);

            modeVal = a.text("—", 15, BrandConfig.ACCENT, true);
            regenVal = a.text("—", 15, BrandConfig.ACCENT, true);
            shadeVal = a.text("—", 15, MainActivity.TEXT, true);
            v12Val = a.text("—", 15, BrandConfig.GREEN, true);
            tempVal = a.text("—", 15, MainActivity.TEXT, true);

            LinearLayout stCol = new LinearLayout(a);
            stCol.setOrientation(LinearLayout.VERTICAL);
            TextView stLbl = a.eyebrow("VEHICLE STATUS");
            stLbl.setPadding(0, a.dp(8), 0, a.dp(6));
            stCol.addView(stLbl);

            LinearLayout sRow1 = new LinearLayout(a);
            sRow1.addView(metricTile("DRIVE MODE", modeVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(0, -2, 1f);
            sp2.leftMargin = a.dp(8);
            sRow1.addView(metricTile("REGEN", regenVal), sp2);
            LinearLayout.LayoutParams sp3 = new LinearLayout.LayoutParams(0, -2, 1f);
            sp3.leftMargin = a.dp(8);
            sRow1.addView(metricTile("SUNSHADE", shadeVal), sp3);
            stCol.addView(sRow1, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout sRow2 = new LinearLayout(a);
            sRow2.addView(metricTile("12V BATTERY", v12Val), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams sp4 = new LinearLayout.LayoutParams(0, -2, 2f);
            sp4.leftMargin = a.dp(8);
            sRow2.addView(metricTile("OUTSIDE / CABIN SET", tempVal), sp4);
            LinearLayout.LayoutParams sr2p = new LinearLayout.LayoutParams(-1, -2);
            sr2p.topMargin = a.dp(8);
            stCol.addView(sRow2, sr2p);

            LinearLayout teleCols = new LinearLayout(a);
            teleCols.setOrientation(a.portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            if (a.portrait) {
                teleCols.addView(tpCol, new LinearLayout.LayoutParams(-1, -2));
                LinearLayout.LayoutParams stP = new LinearLayout.LayoutParams(-1, -2);
                stP.topMargin = a.dp(10);
                teleCols.addView(stCol, stP);
            } else {
                teleCols.addView(tpCol, new LinearLayout.LayoutParams(0, -2, 1f));
                LinearLayout.LayoutParams stP = new LinearLayout.LayoutParams(0, -2, 1.35f);
                stP.leftMargin = a.dp(14);
                teleCols.addView(stCol, stP);
            }
            tele.addView(teleCols, new LinearLayout.LayoutParams(-1, -2));

            TextView rrLbl = a.eyebrow("REAL-WORLD RANGE (FROM YOUR TRIPS)");
            rrLbl.setPadding(0, a.dp(12), 0, a.dp(6));
            tele.addView(rrLbl);

            realRangeVal = a.text("—", 15, BrandConfig.ACCENT, true);
            cityRangeVal = a.text("—", 15, MainActivity.TEXT, true);
            hwyRangeVal = a.text("—", 15, MainActivity.TEXT, true);

            LinearLayout rrRow = new LinearLayout(a);
            rrRow.addView(metricTile("REAL MIXED", realRangeVal), new LinearLayout.LayoutParams(0, -2, 1.2f));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
            cp.leftMargin = a.dp(8);
            rrRow.addView(metricTile("CITY (<60)", cityRangeVal), cp);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, -2, 1f);
            hp.leftMargin = a.dp(8);
            rrRow.addView(metricTile("HIGHWAY (80+)", hwyRangeVal), hp);
            tele.addView(rrRow, new LinearLayout.LayoutParams(-1, -2));

            // ---- Card 4: BYD ADB Rescue (DottoreTozzi/BYD-ADB-Unlock, MIT) ----
            LinearLayout adbContent = new LinearLayout(a);
            adbContent.setOrientation(LinearLayout.VERTICAL);
            LinearLayout adbHead = new LinearLayout(a);
            adbHead.setGravity(Gravity.CENTER_VERTICAL);
            adbHead.addView(a.text("Auto-restore ADB on boot", 16, MainActivity.TEXT, true),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            adbToggle = new Toggle(a);
            adbToggle.setLabel("Auto-restore ADB on boot");
            adbToggle.setOn(AdbRescue.isEnabled(a), false);
            adbToggle.setOnChange(on -> AdbRescue.setEnabled(a, on));
            adbHead.addView(adbToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
            adbContent.addView(adbHead, new LinearLayout.LayoutParams(-1, -2));

            adbStdVal = a.text("—", 16, MainActivity.TEXT, true);
            adbWireVal = a.text("—", 16, MainActivity.TEXT, true);
            adbPermVal = a.text("—", 16, MainActivity.TEXT, true);
            LinearLayout adbRow = new LinearLayout(a);
            adbRow.addView(metricTile("STANDARD ADB", adbStdVal), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams awp = new LinearLayout.LayoutParams(0, -2, 1f);
            awp.leftMargin = a.dp(8);
            adbRow.addView(metricTile("WIRELESS ADB", adbWireVal), awp);
            LinearLayout.LayoutParams app = new LinearLayout.LayoutParams(0, -2, 1f);
            app.leftMargin = a.dp(8);
            adbRow.addView(metricTile("PERMISSION", adbPermVal), app);
            LinearLayout.LayoutParams arp = new LinearLayout.LayoutParams(-1, -2);
            arp.topMargin = a.dp(12);
            adbContent.addView(adbRow, arp);

            adbDiag = a.text("", 13, MainActivity.SUB, false);
            adbDiag.setPadding(0, a.dp(10), 0, a.dp(10));
            adbContent.addView(adbDiag);

            LinearLayout adbBtns = new LinearLayout(a);
            addActionBtn(adbBtns, "Enable both ADB modes", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                toast("Restoring ADB modes...");
                AdbRescue.grantAndEnableViaLocalAdb(a, () -> a.runOnUiThread(() -> {
                    onRender();
                    toast("ADB Rescue complete");
                }));
            }, false);
            addActionBtn(adbBtns, "Refresh", MainActivity.RAISED, MainActivity.TEXT, this::onRender, true);
            adbContent.addView(adbBtns, new LinearLayout.LayoutParams(-1, -2));

            // Keep Wi-Fi ON while CarPlay / Android Auto is connected (shown in Launcher-Only mode;
            // in full mode this already lives in Start-up so we avoid duplicating it)
            wifiRow = new LinearLayout(a);
            wifiRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
            wlp.topMargin = a.dp(14);
            LinearLayout wifiTxt = new LinearLayout(a);
            wifiTxt.setOrientation(LinearLayout.VERTICAL);
            wifiTxt.addView(a.text("Keep Wi-Fi ON with CarPlay / Android Auto", 16, MainActivity.TEXT, true));
            wifiTxt.addView(a.text("Turns Wi-Fi back on whenever it goes off while CarPlay or Android Auto is on.", 13, MainActivity.SUB, false));
            wifiRow.addView(wifiTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            keepWifiToggle = new Toggle(a);
            keepWifiToggle.setLabel("Keep Wi-Fi ON");
            keepWifiToggle.setOn(AdbRescue.isKeepWifiEnabled(a), false);
            keepWifiToggle.setOnChange(on -> {
                AdbRescue.setKeepWifiEnabled(a, on);
                if (on) {
                    NagService.send(a, NagService.ACTION_SYNC);
                    AdbRescue.ensureWifiEnabledIfNeeded(a, "toggle");
                }
                toast(on ? "Keep Wi-Fi ON enabled" : "Keep Wi-Fi ON disabled");
            });
            wifiRow.addView(keepWifiToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
            adbContent.addView(wifiRow, wlp);
            LinearLayout adbCard = collapsibleCard("ADB Rescue",
                    "Restores standard & BYD wireless ADB after reboots (BYD-ADB-Unlock, MIT).", adbContent);

            // ---- Card 5: General Settings — 2-column Nags-style layout (fits without scrolling) ----
            LinearLayout lnCard = a.card();
            lnCard.setPadding(a.dp(18), a.dp(14), a.dp(18), a.dp(14));
            LinearLayout lnHead = new LinearLayout(a);
            lnHead.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout lnTitles = new LinearLayout(a);
            lnTitles.setOrientation(LinearLayout.VERTICAL);
            lnTitles.addView(a.text(Words.t("pulse_sys_launcher"), 18, MainActivity.TEXT, true));
            lnTitles.addView(a.text(Words.t("pulse_sys_launcher_sub"), 12, MainActivity.SUB, false));
            lnHead.addView(lnTitles, new LinearLayout.LayoutParams(0, -2, 1f));
            homeKeepToggle = new Toggle(a);
            homeKeepToggle.setLabel("Keep as Default Home on reboot");
            homeKeepToggle.setOn(LauncherStore.isKeepDefaultHome(a), false);
            homeKeepToggle.setOnChange(on -> {
                LauncherStore.setKeepDefaultHome(a, on);
                if (on) {
                    toast("Setting BYD Pulse as Default Home (auto-restores on reboot)...");
                    LauncherStore.applyDefaultHomeViaLocalAdb(a, false, 0, () -> a.runOnUiThread(() ->
                            toast(LauncherStore.isDefaultLauncher(a) ? "Default Home set ✓" : "Open Default Launcher Settings to confirm")));
                } else {
                    toast("Auto-restore Default Home disabled");
                }
            });
            lnHead.addView(homeKeepToggle, new LinearLayout.LayoutParams(a.dp(64), a.dp(34)));
            lnCard.addView(lnHead, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout lnRow = new LinearLayout(a);
            LinearLayout.LayoutParams lrp = new LinearLayout.LayoutParams(-1, -2);
            lrp.topMargin = a.dp(10);
            addActionBtn(lnRow, Words.t("pulse_sys_open_home"), BrandConfig.ACCENT, BrandConfig.BG, () -> {
                a.startActivity(new android.content.Intent(a, LauncherActivity.class));
            }, false);
            addActionBtn(lnRow, Words.t("pulse_sys_default_home"), MainActivity.RAISED, MainActivity.TEXT, () -> {
                LauncherStore.openDefaultLauncherSettings(a);
            }, true);
            lnCard.addView(lnRow, lrp);

            // 24-Hour Time toggle
            LinearLayout timeRow = new LinearLayout(a);
            timeRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
            tlp.topMargin = a.dp(12);
            LinearLayout timeTxt = new LinearLayout(a);
            timeTxt.setOrientation(LinearLayout.VERTICAL);
            timeTxt.addView(a.text(Words.t("pulse_sys_time24"), 15, MainActivity.TEXT, true));
            timeTxt.addView(a.text(Words.t("pulse_sys_time24_sub"), 12, MainActivity.SUB, false));
            timeRow.addView(timeTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            Toggle time24Toggle = new Toggle(a);
            time24Toggle.setLabel("24-Hour Time");
            time24Toggle.setOn(NagService.isTime24h(a), false);
            time24Toggle.setOnChange(on -> {
                NagService.setTime24h(a, on);
                toast(on ? "24-hour time ON" : "12-hour time ON");
            });
            timeRow.addView(time24Toggle, new LinearLayout.LayoutParams(a.dp(64), a.dp(34)));
            lnCard.addView(timeRow, tlp);

            // Swap Launcher Columns toggle (explicit dp size fixes invisible/gap bug!)
            LinearLayout swRow = new LinearLayout(a);
            swRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(-1, -2);
            swlp.topMargin = a.dp(10);
            LinearLayout swTxt = new LinearLayout(a);
            swTxt.setOrientation(LinearLayout.VERTICAL);
            swTxt.addView(a.text(Words.t("pulse_sys_swap_sides"), 15, MainActivity.TEXT, true));
            swTxt.addView(a.text(Words.t("pulse_sys_swap_sides_sub"), 12, MainActivity.SUB, false));
            swRow.addView(swTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            Toggle swapSidesToggle = new Toggle(a);
            swapSidesToggle.setLabel(Words.t("pulse_sys_swap_sides"));
            swapSidesToggle.setOn(NagService.launcherSwapSides(a), false);
            swapSidesToggle.setOnChange(on -> {
                NagService.setLauncherSwapSides(a, on);
                toast(Words.t("pulse_sys_swap_sides") + " → " + (on ? "ON" : "OFF"));
            });
            swRow.addView(swapSidesToggle, new LinearLayout.LayoutParams(a.dp(64), a.dp(34)));
            lnCard.addView(swRow, swlp);

            // Stock Home Shortcut Button toggle
            LinearLayout shRow = new LinearLayout(a);
            shRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(-1, -2);
            shlp.topMargin = a.dp(10);
            LinearLayout shTxt = new LinearLayout(a);
            shTxt.setOrientation(LinearLayout.VERTICAL);
            shTxt.addView(a.text(Words.t("pulse_sys_stock_home_btn"), 15, MainActivity.TEXT, true));
            shTxt.addView(a.text(Words.t("pulse_sys_stock_home_btn_sub"), 12, MainActivity.SUB, false));
            shRow.addView(shTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            Toggle stockHomeBtnToggle = new Toggle(a);
            stockHomeBtnToggle.setLabel(Words.t("pulse_sys_stock_home_btn"));
            stockHomeBtnToggle.setOn(PulseHomeButton.isEnabled(a), false);
            stockHomeBtnToggle.setOnChange(on -> {
                PulseHomeButton.setEnabled(a, on);
                NagService.syncPulseHomeButton(a);
                toast(Words.t("pulse_sys_stock_home_btn") + " → " + (on ? "ON" : "OFF"));
            });
            shRow.addView(stockHomeBtnToggle, new LinearLayout.LayoutParams(a.dp(64), a.dp(34)));
            lnCard.addView(shRow, shlp);

            // Zero-key Live Weather (Open-Meteo) toggle
            LinearLayout wxRow = new LinearLayout(a);
            wxRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams wxLp = new LinearLayout.LayoutParams(-1, -2);
            wxLp.topMargin = a.dp(10);
            LinearLayout wxTxt = new LinearLayout(a);
            wxTxt.setOrientation(LinearLayout.VERTICAL);
            wxTxt.addView(a.text(Words.t("pulse_weather_title"), 15, MainActivity.TEXT, true));
            wxTxt.addView(a.text(Words.t("pulse_weather_sub"), 12, MainActivity.SUB, false));
            wxRow.addView(wxTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            Toggle wxToggle = new Toggle(a);
            wxToggle.setLabel(Words.t("pulse_weather_title"));
            wxToggle.setOn(NagService.weatherEnabled(a), false);
            wxToggle.setOnChange(on -> {
                NagService.setWeatherEnabled(a, on);
                if (on) OpenMeteoWeather.refreshNow(a, null);
                toast(Words.t("pulse_weather_title") + " → " + (on ? Words.t("pulse_common_on") : Words.t("pulse_common_off")));
            });
            wxRow.addView(wxToggle, new LinearLayout.LayoutParams(a.dp(64), a.dp(34)));
            lnCard.addView(wxRow, wxLp);

            // Top bar pills configurator (choose which pills appear in Cockpit Hub header)
            LinearLayout pillsRow = new LinearLayout(a);
            pillsRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams pillsLp = new LinearLayout.LayoutParams(-1, -2);
            pillsLp.topMargin = a.dp(10);
            LinearLayout pillsTxt = new LinearLayout(a);
            pillsTxt.setOrientation(LinearLayout.VERTICAL);
            pillsTxt.addView(a.text(Words.t("pulse_pills_title"), 15, MainActivity.TEXT, true));
            pillsTxt.addView(a.text(Words.t("pulse_pills_sub"), 12, MainActivity.SUB, false));
            pillsRow.addView(pillsTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            addActionBtn(pillsRow, Words.t("pulse_pills_btn"),
                    BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT,
                    () -> {
                        String[] labels = {
                                Words.t("pulse_pill_weather"),
                                Words.t("pulse_pill_tow"),
                                Words.t("pulse_pill_mode"),
                                Words.t("pulse_pill_regen"),
                                Words.t("pulse_pill_12v"),
                                Words.t("pulse_pill_out_temp"),
                                Words.t("pulse_pill_favs")
                        };
                        String[] keys = {
                                NagService.KEY_PILL_WEATHER,
                                NagService.KEY_SHOW_TOW_PILL,
                                NagService.KEY_PILL_MODE,
                                NagService.KEY_PILL_REGEN,
                                NagService.KEY_PILL_12V,
                                NagService.KEY_PILL_OUT_TEMP,
                                NagService.KEY_PILL_FAVS
                        };
                        boolean[] checked = {
                                NagService.showPill(a, NagService.KEY_PILL_WEATHER, true),
                                NagService.showTowPill(a),
                                NagService.showPill(a, NagService.KEY_PILL_MODE, true),
                                NagService.showPill(a, NagService.KEY_PILL_REGEN, true),
                                NagService.showPill(a, NagService.KEY_PILL_12V, true),
                                NagService.showPill(a, NagService.KEY_PILL_OUT_TEMP, true),
                                NagService.showPill(a, NagService.KEY_PILL_FAVS, true)
                        };
                        new android.app.AlertDialog.Builder(a)
                                .setTitle(Words.t("pulse_pills_title"))
                                .setMultiChoiceItems(labels, checked, (dlg, which, isChecked) -> checked[which] = isChecked)
                                .setPositiveButton(Words.t("pulse_common_save"), (dlg, w) -> {
                                    for (int i = 0; i < keys.length; i++) {
                                        if (keys[i].equals(NagService.KEY_SHOW_TOW_PILL)) {
                                            NagService.setShowTowPill(a, checked[i]);
                                        } else {
                                            NagService.setShowPill(a, keys[i], checked[i]);
                                        }
                                    }
                                    toast(Words.t("pulse_pills_title") + " ✓");
                                })
                                .setNegativeButton(Words.t("pulse_common_cancel"), null)
                                .show();
                    }, true);
            lnCard.addView(pillsRow, pillsLp);

            // Classic UI (Nag Killer layout) toggle — retiring Feb 2027
            LinearLayout betaRow = new LinearLayout(a);
            betaRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = a.dp(10);
            LinearLayout betaTxt = new LinearLayout(a);
            betaTxt.setOrientation(LinearLayout.VERTICAL);
            betaTxt.addView(a.text(Words.t("pulse_sys_classic_ui"), 15, MainActivity.TEXT, true));
            betaTxt.addView(a.text(Words.t("pulse_sys_classic_ui_sub"), 12, MainActivity.SUB, false));
            betaRow.addView(betaTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            Toggle classicUiToggle = new Toggle(a);
            classicUiToggle.setLabel("Use Classic UI (Nag Killer layout — retiring Feb 2027)");
            classicUiToggle.setOn(!NagService.isBetaUi(a), false);
            classicUiToggle.setOnChange(useClassic -> {
                NagService.setBetaUi(a, !useClassic);
                toast(useClassic ? "Switching to Classic UI (Nag Killer layout)…" : "Switching to Cockpit Hub UI…");
                a.recreate();
            });
            betaRow.addView(classicUiToggle, new LinearLayout.LayoutParams(a.dp(64), a.dp(34)));
            lnCard.addView(betaRow, blp);

            // Right column Card: Preferences (dropdown selectors so restarting options never trigger accidentally)
            LinearLayout prefCard = a.card();
            prefCard.setPadding(a.dp(18), a.dp(14), a.dp(18), a.dp(14));
            prefCard.addView(a.text("Display & Preferences", 18, MainActivity.TEXT, true));

            // App Theme dropdown
            LinearLayout thRow = new LinearLayout(a);
            thRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams thlp = new LinearLayout.LayoutParams(-1, -2);
            thlp.topMargin = a.dp(10);
            LinearLayout thTxt = new LinearLayout(a);
            thTxt.setOrientation(LinearLayout.VERTICAL);
            thTxt.addView(a.text(Words.t("pulse_sys_theme"), 15, MainActivity.TEXT, true));
            thTxt.addView(a.text(Words.t("pulse_sys_theme_sub"), 12, MainActivity.SUB, false));
            thRow.addView(thTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView thBtn = dropdownBtn(PulseFeatures.THEME_WORDS[NagService.themeMode(a)]);
            thBtn.setOnClickListener(v -> showDropdownPicker(Words.t("pulse_sys_theme"),
                    PulseFeatures.THEME_WORDS, NagService.themeMode(a), which -> {
                        if (which == NagService.themeMode(a)) return;
                        NagService.setThemeMode(a, which);
                        MainActivity.applyTheme(a);
                        thBtn.setText(PulseFeatures.THEME_WORDS[which] + "  \u25BE");
                        toast("Theme → " + PulseFeatures.THEME_WORDS[which]);
                        a.recreate();
                    }));
            thRow.addView(thBtn, new LinearLayout.LayoutParams(-2, -2));
            prefCard.addView(thRow, thlp);

            // Driver Side (Auto / Left LHD / Right RHD) dropdown
            LinearLayout dsRow = new LinearLayout(a);
            dsRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams dslp = new LinearLayout.LayoutParams(-1, -2);
            dslp.topMargin = a.dp(10);
            LinearLayout dsTxt = new LinearLayout(a);
            dsTxt.setOrientation(LinearLayout.VERTICAL);
            dsTxt.addView(a.text(Words.t("pulse_sys_driver_side"), 15, MainActivity.TEXT, true));
            dsTxt.addView(a.text(Words.t("pulse_sys_driver_side_sub"), 12, MainActivity.SUB, false));
            dsRow.addView(dsTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            final String[] sideWords = {
                    Words.t("pulse_sys_side_auto"),
                    Words.t("pulse_sys_side_lhd"),
                    Words.t("pulse_sys_side_rhd")
            };
            int curSide = a.getSharedPreferences(NagService.PREFS, android.content.Context.MODE_PRIVATE)
                    .getInt(Live.KEY_DRIVER_SIDE, Live.SIDE_AUTO);
            if (curSide < 0 || curSide > 2) curSide = Live.SIDE_AUTO;
            final TextView dsBtn = dropdownBtn(sideWords[curSide]);
            dsBtn.setOnClickListener(v -> {
                int now = a.getSharedPreferences(NagService.PREFS, android.content.Context.MODE_PRIVATE)
                        .getInt(Live.KEY_DRIVER_SIDE, Live.SIDE_AUTO);
                if (now < 0 || now > 2) now = Live.SIDE_AUTO;
                showDropdownPicker(Words.t("pulse_sys_driver_side"), sideWords, now, which -> {
                    int prev = a.getSharedPreferences(NagService.PREFS, android.content.Context.MODE_PRIVATE)
                            .getInt(Live.KEY_DRIVER_SIDE, Live.SIDE_AUTO);
                    if (which == prev) return;
                    a.getSharedPreferences(NagService.PREFS, android.content.Context.MODE_PRIVATE).edit()
                            .putInt(Live.KEY_DRIVER_SIDE, which).apply();
                    dsBtn.setText(sideWords[which] + "  \u25BE");
                    toast(Words.t("pulse_sys_driver_side") + " → " + sideWords[which]);
                    a.recreate();
                });
            });
            dsRow.addView(dsBtn, new LinearLayout.LayoutParams(-2, -2));
            prefCard.addView(dsRow, dslp);

            // Dynamic Launcher Accent dropdown
            LinearLayout accRow = new LinearLayout(a);
            accRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
            alp.topMargin = a.dp(10);
            LinearLayout accTxt = new LinearLayout(a);
            accTxt.setOrientation(LinearLayout.VERTICAL);
            accTxt.addView(a.text(Words.t("pulse_sys_accent"), 15, MainActivity.TEXT, true));
            accTxt.addView(a.text(Words.t("pulse_sys_accent_sub"), 12, MainActivity.SUB, false));
            accRow.addView(accTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView accBtn = dropdownBtn(PulseFeatures.ACCENT_WORDS[NagService.launcherAccentMode(a)]);
            accBtn.setOnClickListener(v -> showDropdownPicker(Words.t("pulse_sys_accent"),
                    PulseFeatures.ACCENT_WORDS, NagService.launcherAccentMode(a), which -> {
                        NagService.setLauncherAccentMode(a, which);
                        accBtn.setText(PulseFeatures.ACCENT_WORDS[which] + "  \u25BE");
                        toast("Launcher Accent → " + PulseFeatures.ACCENT_WORDS[which]);
                    }));
            accRow.addView(accBtn, new LinearLayout.LayoutParams(-2, -2));
            prefCard.addView(accRow, alp);

            // Tyre Pressure Unit dropdown
            LinearLayout tpRow = new LinearLayout(a);
            tpRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams tplp = new LinearLayout.LayoutParams(-1, -2);
            tplp.topMargin = a.dp(10);
            LinearLayout tpTxt = new LinearLayout(a);
            tpTxt.setOrientation(LinearLayout.VERTICAL);
            tpTxt.addView(a.text(Words.t("pulse_sys_tyre_unit"), 15, MainActivity.TEXT, true));
            tpTxt.addView(a.text(Words.t("pulse_sys_tyre_unit_sub"), 12, MainActivity.SUB, false));
            tpRow.addView(tpTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView tpBtn = dropdownBtn(PulseFeatures.TYRE_UNIT_WORDS[NagService.tyreUnitPref(a)]);
            tpBtn.setOnClickListener(v -> showDropdownPicker(Words.t("pulse_sys_tyre_unit"),
                    PulseFeatures.TYRE_UNIT_WORDS, NagService.tyreUnitPref(a), which -> {
                        NagService.setTyreUnitPref(a, which);
                        tpBtn.setText(PulseFeatures.TYRE_UNIT_WORDS[which] + "  \u25BE");
                        toast("Tyre Pressure Unit → " + PulseFeatures.TYRE_UNIT_WORDS[which]);
                    }));
            tpRow.addView(tpBtn, new LinearLayout.LayoutParams(-2, -2));
            prefCard.addView(tpRow, tplp);

            // App Mode dropdown
            LinearLayout modeRow = new LinearLayout(a);
            modeRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
            mlp.topMargin = a.dp(10);
            LinearLayout modeTxt = new LinearLayout(a);
            modeTxt.setOrientation(LinearLayout.VERTICAL);
            modeTxt.addView(a.text(Words.t("pulse_sys_app_mode"), 15, MainActivity.TEXT, true));
            modeTxt.addView(a.text(Words.t("pulse_sys_app_mode_sub"), 12, MainActivity.SUB, false));
            modeRow.addView(modeTxt, new LinearLayout.LayoutParams(0, -2, 1f));
            final String[] appModeWords = {
                    Onboarding.modeLabel(Onboarding.MODE_FULL),
                    Onboarding.modeLabel(Onboarding.MODE_LAUNCHER_ONLY)
            };
            appModeBtn = dropdownBtn(appModeWords[NagService.isLauncherOnly(a) ? 1 : 0]);
            appModeBtn.setOnClickListener(v -> showDropdownPicker(Words.t("pulse_sys_app_mode"),
                    appModeWords, NagService.isLauncherOnly(a) ? 1 : 0, which -> {
                        boolean next = (which == 1);
                        NagService.setLauncherOnly(a, next);
                        a.applyAppModeUi();
                        onRender();
                        toast("App Mode → " + appModeWords[which]);
                    }));
            modeRow.addView(appModeBtn, new LinearLayout.LayoutParams(-2, -2));
            prefCard.addView(modeRow, mlp);

            // Compact bottom action row: Setup Wizard + Dock Shortcut side by side
            LinearLayout wizRow = new LinearLayout(a);
            LinearLayout.LayoutParams wizLp = new LinearLayout.LayoutParams(-1, -2);
            wizLp.topMargin = a.dp(12);
            addActionBtn(wizRow, "Setup Wizard…", MainActivity.RAISED, MainActivity.TEXT, () -> {
                OnboardingSheet.show(a, () -> {
                    a.applyAppModeUi();
                    onRender();
                });
            }, false);
            addActionBtn(wizRow,
                    DriverShortcutInstaller.isInstalled(a) ? "Dock Shortcut ✓" : "Install Dock Shortcut",
                    BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT,
                    () -> DriverShortcutInstaller.install(a, () -> onRender()), true);
            prefCard.addView(wizRow, wizLp);

            LinearLayout pinRow = new LinearLayout(a);
            pinRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams pinLp = new LinearLayout.LayoutParams(-1, -2);
            pinLp.topMargin = a.dp(8);
            TextView pinHint = a.text("Permanent stock dock icon (stays pinned across updates)", 14, MainActivity.SUB, false);
            LinearLayout.LayoutParams pinHintLp = new LinearLayout.LayoutParams(0, -2, 1f);
            pinHintLp.gravity = Gravity.CENTER_VERTICAL;
            pinRow.addView(pinHint, pinHintLp);
            addActionBtn(pinRow,
                    DockShortcutInstaller.isInstalled(a) ? "Pulse Pin ✓" : "Install Pulse Pin",
                    BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT,
                    () -> DockShortcutInstaller.install(a, () -> onRender()), true);
            prefCard.addView(pinRow, pinLp);

            // ---- Card 5b: Steering-Wheel Key Mapping (DiLink 5 — Multi-Button) ----
            LinearLayout keyCard = a.card();
            keyCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            LinearLayout keyHead = new LinearLayout(a);
            keyHead.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout keyTitles = new LinearLayout(a);
            keyTitles.setOrientation(LinearLayout.VERTICAL);
            keyTitles.addView(a.text(Words.t("pulse_sys_keys"), 21, MainActivity.TEXT, true));
            keyTitles.addView(a.text(Words.t("pulse_sys_keys_sub"),
                    14, MainActivity.SUB, false));
            keyHead.addView(keyTitles, new LinearLayout.LayoutParams(0, -2, 1f));
            keyToggle = new Toggle(a);
            keyToggle.setLabel("Enable steering-wheel key mapping");
            keyToggle.setOn(SteeringKeys.isEnabled(a), false);
            keyToggle.setOnChange(on -> {
                SteeringKeys.setEnabled(a, on);
                onRender();
                toast(on ? "Steering-wheel key mapping enabled" : "Steering-wheel key mapping off");
            });
            keyHead.addView(keyToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
            keyCard.addView(keyHead, new LinearLayout.LayoutParams(-1, -2));

            keyStatusVal = a.text("", 13, MainActivity.SUB, false);
            keyStatusVal.setPadding(0, a.dp(8), 0, a.dp(8));
            keyCard.addView(keyStatusVal);

            keyBindingsBox = new LinearLayout(a);
            keyBindingsBox.setOrientation(LinearLayout.VERTICAL);
            keyCard.addView(keyBindingsBox, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout keyBtns = new LinearLayout(a);
            LinearLayout.LayoutParams kbp = new LinearLayout.LayoutParams(-1, -2);
            kbp.topMargin = a.dp(10);
            addActionBtn(keyBtns, "+ Learn & Map Button", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                toast("Press any steering-wheel button (short/long/wheel) within 15 s…");
                SteeringKeys.beginLearn(a, new SteeringKeys.LearnCallback() {
                    @Override
                    public void onLearned(int keyValue, int click) {
                        onRender();
                        String desc = new KeyBindings.Binding(keyValue, click, KeyBindings.ACT_KILL_NAGS).describeKey();
                        showKeyActionPicker(desc, keyValue, click, -1);
                    }

                    @Override
                    public void onTimeout() {
                        onRender();
                        toast("No steering-wheel button pressed");
                    }
                });
                onRender();
            }, false);
            addActionBtn(keyBtns, "Clear All", MainActivity.RAISED, BrandConfig.WARN, () -> {
                SteeringKeys.cancelLearn();
                SteeringKeys.clearAllBindings(a);
                onRender();
                toast("All key mappings cleared");
            }, true);
            keyCard.addView(keyBtns, kbp);

            // ---- Card 6: Backup & Restore (local + 28-day encrypted Online Backup) ----
            LinearLayout bkInner = new LinearLayout(a);
            bkInner.setOrientation(LinearLayout.VERTICAL);

            backupStatus = a.text("", 13, MainActivity.SUB, false);
            backupStatus.setPadding(0, a.dp(4), 0, a.dp(12));
            bkInner.addView(backupStatus);
            LinearLayout bkRow1 = new LinearLayout(a);
            addActionBtn(bkRow1, "Save Local Backup", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                PulseBackup.Summary res = PulseBackup.backup(a);
                refreshBackupStatus();
                toast(res.message);
            }, false);
            addActionBtn(bkRow1, "Restore Local", MainActivity.RAISED, MainActivity.TEXT, () -> {
                java.io.File src = PulseBackup.findExisting(a);
                if (src == null) {
                    toast("No local backup file found");
                    return;
                }
                new android.app.AlertDialog.Builder(a)
                        .setTitle("Restore Local Backup?")
                        .setMessage("Overwrite current settings, launcher dock, and trips from:\n\n" + src.getAbsolutePath())
                        .setPositiveButton("Restore", (d, w) -> {
                            PulseBackup.Summary res = PulseBackup.restore(a);
                            refreshBackupStatus();
                            onRender();
                            toast(res.message);
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }, true);
            bkInner.addView(bkRow1, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout bkRow2 = new LinearLayout(a);
            LinearLayout.LayoutParams bk2p = new LinearLayout.LayoutParams(-1, -2);
            bk2p.topMargin = a.dp(8);
            addActionBtn(bkRow2, "Online Backup (16-Letter Code)", BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT,
                    () -> new BackupBox(a).open(), false);
            bkInner.addView(bkRow2, bk2p);

            LinearLayout bkCard = collapsibleCard("Backup & Restore",
                    "Local JSON backup & 28-day encrypted daily Online Backup.", bkInner);

            // ---- Card 7: Uninstall / Dealer Prep (collapsible maintenance card) ----
            LinearLayout unRow = new LinearLayout(a);
            addActionBtn(unRow, "Backup & Uninstall " + BrandConfig.APP_NAME, 0xFF7F1D1D, 0xFFFEE2E2,
                    () -> PulseUninstaller.show(a), false);
            LinearLayout unCard = collapsibleCard("Uninstall " + BrandConfig.APP_NAME + " (Dealer Prep)",
                    "Backs up settings, driver profiles, dock & trips, removes the background helper, and uninstalls the app.",
                    unRow);

            // Group cards into clean sub-tab panes: Controls (2 focused tabs) | Telemetry | General | Tiles & Keys
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
            gap.topMargin = a.dp(16);

            // Controls inner tab bar: hidden in Cockpit Hub (Beta UI) because MainActivity's
            // single top Controls bar exposes Start-up & Auto | Cabin & Lights | HUD | Automations & Phone.
            boolean isBeta = NagService.isBetaUi(a);
            LinearLayout controlsPane = new LinearLayout(a);
            controlsPane.setOrientation(LinearLayout.VERTICAL);
            LinearLayout ctrlBar = new LinearLayout(a);
            ctrlBar.setOrientation(LinearLayout.HORIZONTAL);
            ctrlBar.setPadding(0, 0, 0, a.dp(12));
            if (isBeta) ctrlBar.setVisibility(View.GONE);
            String[] ctrlLabels = {"Cabin & Lights", "HUD", "Automations & Phone"};
            for (int i = 0; i < ctrlLabels.length; i++) {
                final int idx = i;
                TextView cb = a.text(ctrlLabels[i], 15, MainActivity.TEXT, true);
                cb.setGravity(Gravity.CENTER);
                cb.setSingleLine(true);
                cb.setClickable(true);
                ctrlTabBtns[i] = cb;
                LinearLayout.LayoutParams clp;
                if (isBeta) {
                    cb.setMinWidth(a.dp(128));
                    cb.setPadding(a.dp(20), 0, a.dp(20), 0);
                    clp = new LinearLayout.LayoutParams(-2, a.dp(38));
                    if (i > 0) clp.leftMargin = a.dp(10);
                } else {
                    clp = new LinearLayout.LayoutParams(0, a.dp(44), 1f);
                    if (i > 0) clp.leftMargin = a.dp(8);
                }
                ctrlBar.addView(cb, clp);
                cb.setOnClickListener(v -> selectControlsTab(idx));
            }
            controlsPane.addView(ctrlBar, new LinearLayout.LayoutParams(-1, -2));

            // Controls Tab 0: Cabin, Lights & HUD
            LinearLayout extrasCard = a.card();
            extrasCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            extrasCard.addView(a.text(Words.t("pulse_ctrl_lights"), 21, MainActivity.TEXT, true));
            TextView exSub = a.text(Words.t("pulse_ctrl_lights_sub"),
                    14, MainActivity.SUB, false);
            exSub.setPadding(0, a.dp(3), 0, a.dp(12));
            extrasCard.addView(exSub);

            TextView ambLbl = a.eyebrow("AMBIENT LIGHTING AREA");
            ambLbl.setPadding(0, a.dp(4), 0, a.dp(6));
            extrasCard.addView(ambLbl);
            LinearLayout ambAreaRow = new LinearLayout(a);
            final int[] areaIds = {PulseExtras.AMBIENT_AREA_WHOLE, PulseExtras.AMBIENT_AREA_FRONT, PulseExtras.AMBIENT_AREA_REAR};
            final String[] areaNames = {"Whole", "Front", "Rear"};
            for (int i = 0; i < 3; i++) {
                final int areaId = areaIds[i];
                TextView ab = a.text(areaNames[i], 14, MainActivity.TEXT, true);
                ab.setGravity(Gravity.CENTER);
                ab.setClickable(true);
                ambAreaBtns[i] = ab;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(44), 1f);
                if (i > 0) lp.leftMargin = a.dp(6);
                ambAreaRow.addView(ab, lp);
                ab.setOnClickListener(v -> {
                    PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                    int col = t != null && t.ambientColor > 0 ? t.ambientColor : 16;
                    int br = t != null && t.ambientBrightness >= 0 ? t.ambientBrightness : 3;
                    NagService.pulseSetAmbient(a, areaId, col, br, null, null);
                    toast("Ambient area -> " + PulseExtras.ambientAreaLabel(areaId));
                });
            }
            extrasCard.addView(ambAreaRow, new LinearLayout.LayoutParams(-1, -2));

            TextView ambBrLbl = a.eyebrow("AMBIENT BRIGHTNESS (OFF / 1–5)");
            ambBrLbl.setPadding(0, a.dp(12), 0, a.dp(6));
            extrasCard.addView(ambBrLbl);
            LinearLayout ambBrRow = new LinearLayout(a);
            for (int i = 0; i < 6; i++) {
                final int step = i;
                final String lbl = i == 0 ? "Off" : String.valueOf(step);
                TextView bb = a.text(lbl, 14, MainActivity.TEXT, true);
                bb.setGravity(Gravity.CENTER);
                bb.setClickable(true);
                ambBrightBtns[i] = bb;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(42), 1f);
                if (i > 0) lp.leftMargin = a.dp(5);
                ambBrRow.addView(bb, lp);
                bb.setOnClickListener(v -> {
                    PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                    int area = t != null && t.ambientArea > 0 ? t.ambientArea : PulseExtras.AMBIENT_AREA_WHOLE;
                    int col = t != null && t.ambientColor > 0 ? t.ambientColor : 16;
                    NagService.pulseSetAmbient(a, area, col, step, null, null);
                    toast("Ambient brightness -> " + lbl);
                });
            }
            extrasCard.addView(ambBrRow, new LinearLayout.LayoutParams(-1, -2));

            TextView ambColLbl = a.eyebrow("AMBIENT COLOUR & EFFECTS");
            ambColLbl.setPadding(0, a.dp(12), 0, a.dp(6));
            extrasCard.addView(ambColLbl);
            LinearLayout ambColRow = new LinearLayout(a);
            final String[] colNames = {"Blue", "Teal", "Green", "Yellow", "Orange", "Red"};
            final int[] colIdx = {12, 36, 56, 86, 94, 103};
            for (int i = 0; i < colNames.length; i++) {
                final int ci = colIdx[i];
                final String cn = colNames[i];
                addActionBtn(ambColRow, cn, MainActivity.RAISED, MainActivity.TEXT, () -> {
                    PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                    int area = t != null && t.ambientArea > 0 ? t.ambientArea : PulseExtras.AMBIENT_AREA_WHOLE;
                    int br = t != null && t.ambientBrightness >= 0 ? t.ambientBrightness : 3;
                    NagService.pulseSetAmbient(a, area, ci, br, null, null);
                    toast("Ambient colour -> " + cn);
                }, i > 0);
            }
            extrasCard.addView(ambColRow, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout ambFxRow = new LinearLayout(a);
            LinearLayout.LayoutParams fxLp = new LinearLayout.LayoutParams(-1, -2);
            fxLp.topMargin = a.dp(8);
            ambDynBtn = a.text("Dynamic: —", 14, MainActivity.TEXT, true);
            ambDynBtn.setGravity(Gravity.CENTER);
            ambDynBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            ambDynBtn.setClickable(true);
            ambDynBtn.setOnClickListener(v -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                boolean next = !(t != null && t.ambientDynamic == 1);
                int area = t != null && t.ambientArea > 0 ? t.ambientArea : PulseExtras.AMBIENT_AREA_WHOLE;
                int col = t != null && t.ambientColor > 0 ? t.ambientColor : 16;
                int br = t != null && t.ambientBrightness >= 0 ? t.ambientBrightness : 3;
                NagService.pulseSetAmbient(a, area, col, br, next, null);
                toast("Dynamic multicolour -> " + (next ? "ON" : "OFF"));
            });
            ambFxRow.addView(ambDynBtn, new LinearLayout.LayoutParams(0, a.dp(46), 1f));

            ambRhyBtn = a.text("Rhythm: —", 14, MainActivity.TEXT, true);
            ambRhyBtn.setGravity(Gravity.CENTER);
            ambRhyBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            ambRhyBtn.setClickable(true);
            ambRhyBtn.setOnClickListener(v -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                boolean next = !(t != null && t.ambientRhythm == 1);
                int area = t != null && t.ambientArea > 0 ? t.ambientArea : PulseExtras.AMBIENT_AREA_WHOLE;
                int col = t != null && t.ambientColor > 0 ? t.ambientColor : 16;
                int br = t != null && t.ambientBrightness >= 0 ? t.ambientBrightness : 3;
                NagService.pulseSetAmbient(a, area, col, br, null, next);
                toast("Music rhythm -> " + (next ? "ON" : "OFF"));
            });
            LinearLayout.LayoutParams rhyLp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
            rhyLp.leftMargin = a.dp(8);
            ambFxRow.addView(ambRhyBtn, rhyLp);
            extrasCard.addView(ambFxRow, fxLp);

            // Split Cabin & Lights into 2 balanced side-by-side cards (fits without scrolling)
            LinearLayout lightsRightCard = a.card();
            lightsRightCard.setPadding(a.dp(20), a.dp(16), a.dp(20), a.dp(16));
            lightsRightCard.addView(a.text("Headlights & Cabin Air", 19, MainActivity.TEXT, true));
            TextView ltLbl = a.eyebrow("HEADLIGHT HEIGHT & WELCOME LIGHTS");
            ltLbl.setPadding(0, a.dp(10), 0, a.dp(6));
            lightsRightCard.addView(ltLbl);
            LinearLayout ltRow = new LinearLayout(a);
            addActionBtn(ltRow, "−", MainActivity.RAISED, MainActivity.TEXT, () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int cur = t != null && t.headlightLevel >= 1 ? t.headlightLevel : 1;
                int next = PulseExtras.clampHeadlightLevel(cur - 1);
                NagService.pulseSetHeadlightLevel(a, next);
                toast("Headlight height -> " + PulseExtras.headlightLabel(next));
            }, false);
            hlVal = a.text("Level —", 15, MainActivity.TEXT, true);
            hlVal.setGravity(Gravity.CENTER);
            hlVal.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(0, a.dp(46), 1.2f);
            hlLp.leftMargin = a.dp(6);
            ltRow.addView(hlVal, hlLp);
            addActionBtn(ltRow, "+", MainActivity.RAISED, MainActivity.TEXT, () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int cur = t != null && t.headlightLevel >= 1 ? t.headlightLevel : 1;
                int next = PulseExtras.clampHeadlightLevel(cur + 1);
                NagService.pulseSetHeadlightLevel(a, next);
                toast("Headlight height -> " + PulseExtras.headlightLabel(next));
            }, true);
            lightsRightCard.addView(ltRow, new LinearLayout.LayoutParams(-1, -2));

            welcomeBtn = a.text("Welcome Lights: —", 14, MainActivity.TEXT, true);
            welcomeBtn.setGravity(Gravity.CENTER);
            welcomeBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            welcomeBtn.setClickable(true);
            welcomeBtn.setOnClickListener(v -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                boolean next = !(t != null && t.welcomeLights == 1);
                NagService.pulseSetWelcomeLights(a, next);
                toast("Smart Welcome Lights -> " + (next ? "ON" : "OFF"));
            });
            LinearLayout.LayoutParams wlLp = new LinearLayout.LayoutParams(-1, a.dp(46));
            wlLp.topMargin = a.dp(10);
            lightsRightCard.addView(welcomeBtn, wlLp);

            // Extra DiLink 5 convenience toggles (#21) — auto-hidden when unsupported on the car
            lockWinBtn = makeCarToggleBtn(lightsRightCard, "toggle_lock_close_win", "getLockCarRiseWindow", "setLockCarRiseWindow", () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry; return t != null ? t.lockCloseWindows : -1;
            });
            rainWinBtn = makeCarToggleBtn(lightsRightCard, "toggle_rain_close_win", "getRainAutoLockWindowState", "setRainAutoLockWindowState", () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry; return t != null ? t.rainCloseWindows : -1;
            });
            autoWiperBtn = makeCarToggleBtn(lightsRightCard, "toggle_auto_wiper", "getAutoRainWiperState", "setAutoRainWiperState", () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry; return t != null ? t.autoWiper : -1;
            });
            speedLockBtn = makeCarToggleBtn(lightsRightCard, "toggle_overspeed_lock", "getOverspeedLock", "setOverspeedLock", () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry; return t != null ? t.overspeedLock : -1;
            });
            mirrorFoldBtn = makeCarToggleBtn(lightsRightCard, "toggle_mirror_autofold", "getAutoExternalRearMirrorFollowUpSwitch", "setAutoExternalRearMirrorFollowUpSwitch", () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry; return t != null ? t.mirrorAutoFold : -1;
            });

            // Controls Tab 2: Card 1 — Average Speed Zones (NSW, ACT & VIC)
            LinearLayout avgSpeedCard = a.card();
            avgSpeedCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            avgSpeedCard.addView(a.text("Average Speed Zones (NSW, ACT & VIC)", 21, MainActivity.TEXT, true));
            TextView asSub = a.text("37 corridors / 73 directional zones (+ Sydney tunnels). Floating HUD + Launcher banner.",
                    14, MainActivity.SUB, false);
            asSub.setPadding(0, a.dp(3), 0, a.dp(12));
            avgSpeedCard.addView(asSub);

            LinearLayout asRow = new LinearLayout(a);
            avgSpeedBtn = a.text("Avg Speed Tracker: —", 14, MainActivity.TEXT, true);
            avgSpeedBtn.setGravity(Gravity.CENTER);
            avgSpeedBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            avgSpeedBtn.setClickable(true);
            avgSpeedBtn.setOnClickListener(v -> {
                boolean next = !NagService.isAvgSpeedEnabled(a);
                NagService.setAvgSpeedEnabled(a, next);
                if (next && !NagService.hasAvgSpeedGpsPermission(a)) {
                    NagService.pulseGrantLocationViaAdb(a);
                    a.requestPermissions(new String[]{
                            android.Manifest.permission.ACCESS_FINE_LOCATION,
                            android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
                    }, 901);
                }
                onRender();
                toast("Average Speed Tracker → " + (next ? "ON" : "OFF"));
            });
            asRow.addView(avgSpeedBtn, new LinearLayout.LayoutParams(0, a.dp(46), 1.4f));

            avgSpeedDemoBtn = a.text("Test Overlay", 14, BrandConfig.ACCENT, true);
            avgSpeedDemoBtn.setGravity(Gravity.CENTER);
            avgSpeedDemoBtn.setBackground(MainActivity.round(BrandConfig.ACCENT_DEEP, a.dp(10)));
            avgSpeedDemoBtn.setClickable(true);
            avgSpeedDemoBtn.setOnClickListener(v -> {
                NagService.pulseToggleAvgSpeedDemo(a);
                onRender();
            });
            LinearLayout.LayoutParams asdLp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
            asdLp.leftMargin = a.dp(8);
            asRow.addView(avgSpeedDemoBtn, asdLp);
            avgSpeedCard.addView(asRow, new LinearLayout.LayoutParams(-1, -2));

            avgSpeedGrantBtn = a.text("Grant GPS Permission", 13, BrandConfig.BG, true);
            avgSpeedGrantBtn.setGravity(Gravity.CENTER);
            avgSpeedGrantBtn.setBackground(MainActivity.round(BrandConfig.ORANGE, a.dp(10)));
            avgSpeedGrantBtn.setClickable(true);
            avgSpeedGrantBtn.setOnClickListener(v -> {
                NagService.pulseGrantLocationViaAdb(a);
                a.requestPermissions(new String[]{
                        android.Manifest.permission.ACCESS_FINE_LOCATION,
                        android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
                }, 901);
                toast("Requesting GPS permission…");
            });
            LinearLayout.LayoutParams asgLp = new LinearLayout.LayoutParams(-1, a.dp(42));
            asgLp.topMargin = a.dp(8);
            avgSpeedCard.addView(avgSpeedGrantBtn, asgLp);

            avgSpeedStatusView = a.text("GPS: —", 12, BrandConfig.ACCENT, false);
            avgSpeedStatusView.setPadding(0, a.dp(6), 0, 0);
            avgSpeedCard.addView(avgSpeedStatusView);

            // Controls Tab 2: Card 2 — Phone, Voice & Cabin Smart
            LinearLayout phoneSmartCard = a.card();
            phoneSmartCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            phoneSmartCard.addView(a.text(Words.t("pulse_ctrl_phone_smart"), 21, MainActivity.TEXT, true));
            TextView psSub = a.text(Words.t("pulse_ctrl_phone_smart_sub"),
                    14, MainActivity.SUB, false);
            psSub.setPadding(0, a.dp(3), 0, a.dp(10));
            phoneSmartCard.addView(psSub);

            TextView spLbl = a.eyebrow("VOICE REMINDERS & BLUETOOTH PHONE");
            spLbl.setPadding(0, a.dp(6), 0, a.dp(6));
            phoneSmartCard.addView(spLbl);
            LinearLayout spRow = new LinearLayout(a);
            addActionBtn(spRow, "Spoken Alerts…", MainActivity.RAISED, MainActivity.TEXT,
                    this::showSpokenAlertsDialog, false);
            btPhoneBtn = a.text("Bluetooth Phone…", 15, MainActivity.TEXT, true);
            btPhoneBtn.setGravity(Gravity.CENTER);
            btPhoneBtn.setBackground(MainActivity.round(BrandConfig.ACCENT_DEEP, a.dp(10)));
            btPhoneBtn.setTextColor(BrandConfig.ACCENT);
            btPhoneBtn.setClickable(true);
            btPhoneBtn.setOnClickListener(v -> showBluetoothPhonesDialog());
            LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
            btLp.leftMargin = a.dp(8);
            spRow.addView(btPhoneBtn, btLp);
            phoneSmartCard.addView(spRow, new LinearLayout.LayoutParams(-1, -2));

            moveProjBtn = a.text("Wireless AA / CarPlay Follow-Up: —", 14, MainActivity.TEXT, true);
            moveProjBtn.setGravity(Gravity.CENTER);
            moveProjBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            moveProjBtn.setClickable(true);
            moveProjBtn.setOnClickListener(v -> {
                boolean next = !NagService.isMoveProjection(a);
                NagService.setMoveProjection(a, next);
                onRender();
                toast("Wireless AA / CarPlay Follow-Up -> " + (next ? "ON" : "OFF"));
            });
            LinearLayout.LayoutParams mpLp = new LinearLayout.LayoutParams(-1, a.dp(44));
            mpLp.topMargin = a.dp(8);
            phoneSmartCard.addView(moveProjBtn, mpLp);
            TextView mpNote = a.text("Complements Start-up → Phone (handles Android Auto & follow-up after setting off).",
                    12, MainActivity.SUB, false);
            mpNote.setPadding(0, a.dp(4), 0, 0);
            phoneSmartCard.addView(mpNote);

            TextView autoLbl = a.eyebrow("SMART CABIN AUTOMATIONS");
            autoLbl.setPadding(0, a.dp(14), 0, a.dp(6));
            phoneSmartCard.addView(autoLbl);
            LinearLayout autoRow = new LinearLayout(a);
            pm25AutoBtn = a.text("Auto-Recirc (PM2.5): —", 14, MainActivity.TEXT, true);
            pm25AutoBtn.setGravity(Gravity.CENTER);
            pm25AutoBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            pm25AutoBtn.setClickable(true);
            pm25AutoBtn.setOnClickListener(v -> {
                boolean next = !NagService.isAutoPm25Recirc(a);
                NagService.setAutoPm25Recirc(a, next);
                onRender();
                toast("Auto-Recirc on PM2.5 >= 50 -> " + (next ? "ON" : "OFF"));
            });
            autoRow.addView(pm25AutoBtn, new LinearLayout.LayoutParams(0, a.dp(46), 1f));

            hlDimBtn = a.text("Headlight Dim: —", 14, MainActivity.TEXT, true);
            hlDimBtn.setGravity(Gravity.CENTER);
            hlDimBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            hlDimBtn.setClickable(true);
            hlDimBtn.setOnClickListener(v -> {
                boolean next = !NagService.isHeadlightDim(a);
                NagService.setHeadlightDim(a, next);
                onRender();
                toast("Headlight-linked screen dimming -> " + (next ? "ON" : "OFF"));
            });
            LinearLayout.LayoutParams hldLp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
            hldLp.leftMargin = a.dp(8);
            autoRow.addView(hlDimBtn, hldLp);
            phoneSmartCard.addView(autoRow, new LinearLayout.LayoutParams(-1, -2));

            cabinRefreshBtn = a.text("Cabin Refresh / Rapid Defog (2 min)", 14, BrandConfig.BG, true);
            cabinRefreshBtn.setGravity(Gravity.CENTER);
            cabinRefreshBtn.setBackground(MainActivity.round(BrandConfig.ACCENT, a.dp(10)));
            cabinRefreshBtn.setClickable(true);
            cabinRefreshBtn.setOnClickListener(v -> {
                NagService.pulseToggleCabinRefresh(a);
                onRender();
            });
            LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(-1, a.dp(46));
            crLp.topMargin = a.dp(8);
            phoneSmartCard.addView(cabinRefreshBtn, crLp);

            // HUD Controls + Automatic HUD Brightness card (Controls -> HUD tab)
            LinearLayout hudCard = a.card();
            hudCard.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(18));
            hudCard.addView(a.text(Words.t("pulse_ctrl_hud"), 21, MainActivity.TEXT, true));
            TextView hudSub = a.text(Words.t("pulse_ctrl_hud_sub"),
                    14, MainActivity.SUB, false);
            hudSub.setPadding(0, a.dp(3), 0, a.dp(10));
            hudCard.addView(hudSub);

            LinearLayout hudRow1 = new LinearLayout(a);
            hudPowerBtn = a.text("HUD: —", 14, MainActivity.TEXT, true);
            hudPowerBtn.setGravity(Gravity.CENTER);
            hudPowerBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            hudPowerBtn.setClickable(true);
            hudPowerBtn.setOnClickListener(v -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                boolean next = !(t != null && t.hudState == 1);
                NagService.pulseSetHudState(a, next);
                toast("HUD → " + (next ? "ON" : "OFF"));
            });
            hudRow1.addView(hudPowerBtn, new LinearLayout.LayoutParams(0, a.dp(44), 1f));

            hudModeBtn = a.text("Mode: —", 14, MainActivity.TEXT, true);
            hudModeBtn.setGravity(Gravity.CENTER);
            hudModeBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            hudModeBtn.setClickable(true);
            hudModeBtn.setOnClickListener(v -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int next = (t != null && t.hudMode == HudAuto.MODE_SNOW) ? HudAuto.MODE_CLASSIC : HudAuto.MODE_SNOW;
                NagService.pulseSetHudMode(a, next);
                toast("HUD Mode → " + HudAuto.modeLabel(next));
            });
            LinearLayout.LayoutParams hmLp = new LinearLayout.LayoutParams(0, a.dp(44), 1f);
            hmLp.leftMargin = a.dp(8);
            hudRow1.addView(hudModeBtn, hmLp);

            hudNavBtn = a.text("Nav: —", 14, MainActivity.TEXT, true);
            hudNavBtn.setGravity(Gravity.CENTER);
            hudNavBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            hudNavBtn.setClickable(true);
            hudNavBtn.setOnClickListener(v -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                boolean next = !(t != null && t.hudNav == 1);
                NagService.pulseSetHudNav(a, next);
                toast("HUD Nav → " + (next ? "ON" : "OFF"));
            });
            LinearLayout.LayoutParams hnLp = new LinearLayout.LayoutParams(0, a.dp(44), 1f);
            hnLp.leftMargin = a.dp(8);
            hudRow1.addView(hudNavBtn, hnLp);

            hudDriverBtn = a.text("Driver: —", 14, MainActivity.TEXT, true);
            hudDriverBtn.setGravity(Gravity.CENTER);
            hudDriverBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            hudDriverBtn.setClickable(true);
            hudDriverBtn.setOnClickListener(v -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                boolean next = !(t != null && t.hudDriver == 1);
                NagService.pulseSetHudDriver(a, next);
                toast("HUD Driver Info → " + (next ? "ON" : "OFF"));
            });
            LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(0, a.dp(44), 1f);
            hdLp.leftMargin = a.dp(8);
            hudRow1.addView(hudDriverBtn, hdLp);
            hudCard.addView(hudRow1, new LinearLayout.LayoutParams(-1, -2));

            // Height & Rotation Angle steppers
            LinearLayout hudRow2 = new LinearLayout(a);
            hudRow2.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hr2Lp = new LinearLayout.LayoutParams(-1, -2);
            hr2Lp.topMargin = a.dp(10);
            addActionBtn(hudRow2, "H -", MainActivity.RAISED, MainActivity.TEXT, () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int cur = (t != null && t.hudHeight > 0) ? t.hudHeight : 11;
                int next = HudAuto.clampHeight(cur - 1);
                NagService.pulseSetHudHeight(a, next);
                toast("HUD Height → " + HudAuto.heightLabel(next));
            }, false);
            hudHeightVal = a.text("H: —", 14, MainActivity.TEXT, true);
            hudHeightVal.setGravity(Gravity.CENTER);
            hudRow2.addView(hudHeightVal, new LinearLayout.LayoutParams(0, a.dp(44), 1f));
            addActionBtn(hudRow2, "H +", MainActivity.RAISED, MainActivity.TEXT, () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int cur = (t != null && t.hudHeight > 0) ? t.hudHeight : 11;
                int next = HudAuto.clampHeight(cur + 1);
                NagService.pulseSetHudHeight(a, next);
                toast("HUD Height → " + HudAuto.heightLabel(next));
            }, true);
            addActionBtn(hudRow2, "Rot -", MainActivity.RAISED, MainActivity.TEXT, () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int cur = (t != null && t.hudAngle > 0) ? t.hudAngle : 6;
                int next = HudAuto.clampAngle(cur - 1);
                NagService.pulseSetHudAngle(a, next);
                toast("HUD Rotation → " + HudAuto.angleLabel(next));
            }, true);
            hudAngleVal = a.text("Rot: —", 14, MainActivity.TEXT, true);
            hudAngleVal.setGravity(Gravity.CENTER);
            hudRow2.addView(hudAngleVal, new LinearLayout.LayoutParams(0, a.dp(44), 1f));
            addActionBtn(hudRow2, "Rot +", MainActivity.RAISED, MainActivity.TEXT, () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int cur = (t != null && t.hudAngle > 0) ? t.hudAngle : 6;
                int next = HudAuto.clampAngle(cur + 1);
                NagService.pulseSetHudAngle(a, next);
                toast("HUD Rotation → " + HudAuto.angleLabel(next));
            }, true);
            hudCard.addView(hudRow2, hr2Lp);

            // Manual Brightness + Auto HUD Brightness (per-driver Min..Max)
            LinearLayout hudRow3 = new LinearLayout(a);
            hudRow3.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hr3Lp = new LinearLayout.LayoutParams(-1, -2);
            hr3Lp.topMargin = a.dp(10);
            addActionBtn(hudRow3, "Bri -", MainActivity.RAISED, MainActivity.TEXT, () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int cur = (t != null && t.hudBrightness > 0) ? t.hudBrightness : 6;
                int next = HudAuto.clampBright(cur - 1);
                NagService.pulseSetHudBrightness(a, next);
                toast("HUD Brightness → " + next);
            }, false);
            hudBrightVal = a.text("Bri: —", 14, MainActivity.TEXT, true);
            hudBrightVal.setGravity(Gravity.CENTER);
            hudRow3.addView(hudBrightVal, new LinearLayout.LayoutParams(0, a.dp(44), 1f));
            addActionBtn(hudRow3, "Bri +", MainActivity.RAISED, MainActivity.TEXT, () -> {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                int cur = (t != null && t.hudBrightness > 0) ? t.hudBrightness : 6;
                int next = HudAuto.clampBright(cur + 1);
                NagService.pulseSetHudBrightness(a, next);
                toast("HUD Brightness → " + next);
            }, true);
            hudAutoBtn = a.text("Auto HUD: —", 14, MainActivity.TEXT, true);
            hudAutoBtn.setGravity(Gravity.CENTER);
            hudAutoBtn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            hudAutoBtn.setClickable(true);
            hudAutoBtn.setOnClickListener(v -> {
                boolean next = !NagService.isHudAuto(a);
                NagService.setHudAuto(a, next);
                onRender();
                toast("Auto HUD Brightness → " + (next ? "ON" : "OFF"));
            });
            LinearLayout.LayoutParams haLp = new LinearLayout.LayoutParams(0, a.dp(44), 1.6f);
            haLp.leftMargin = a.dp(8);
            hudRow3.addView(hudAutoBtn, haLp);
            hudCard.addView(hudRow3, hr3Lp);

            LinearLayout hudRow4 = new LinearLayout(a);
            hudRow4.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hr4Lp = new LinearLayout.LayoutParams(-1, -2);
            hr4Lp.topMargin = a.dp(8);
            addActionBtn(hudRow4, "Min -", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.setHudAutoRange(a, NagService.hudAutoMin(a) - 1, NagService.hudAutoMax(a));
                onRender();
            }, false);
            addActionBtn(hudRow4, "Min +", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.setHudAutoRange(a, NagService.hudAutoMin(a) + 1, NagService.hudAutoMax(a));
                onRender();
            }, true);
            hudAutoRangeVal = a.text("Range: 3..10", 13, MainActivity.SUB, true);
            hudAutoRangeVal.setGravity(Gravity.CENTER);
            hudRow4.addView(hudAutoRangeVal, new LinearLayout.LayoutParams(0, a.dp(40), 1.6f));
            addActionBtn(hudRow4, "Max -", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.setHudAutoRange(a, NagService.hudAutoMin(a), NagService.hudAutoMax(a) - 1);
                onRender();
            }, true);
            addActionBtn(hudRow4, "Max +", MainActivity.RAISED, MainActivity.TEXT, () -> {
                NagService.setHudAutoRange(a, NagService.hudAutoMin(a), NagService.hudAutoMax(a) + 1);
                onRender();
            }, true);
            hudCard.addView(hudRow4, hr4Lp);

            LinearLayout ctrlLightsPane = twoColPane(extrasCard, lightsRightCard, 1.15f, 0.85f);

            // Split HUD into 2 balanced cards (Power/Mode/Height/Rotation left, Brightness/Auto right)
            LinearLayout ctrlHudPane = new LinearLayout(a);
            ctrlHudPane.setOrientation(LinearLayout.VERTICAL);
            ctrlHudPane.addView(hudCard, new LinearLayout.LayoutParams(-1, -2));

            // Per-Driver Bluetooth Favourite Contacts / Quick Call card (Controls -> Automations & Phone)
            LinearLayout favCard = a.card();
            favCard.setPadding(a.dp(18), a.dp(14), a.dp(18), a.dp(14));
            favCard.addView(a.text(Words.t("pulse_ctrl_favs"), 18, MainActivity.TEXT, true));
            favContactsStatus = a.text("", 12, BrandConfig.ACCENT, true);
            favContactsStatus.setPadding(0, a.dp(2), 0, a.dp(8));
            favCard.addView(favContactsStatus);
            LinearLayout favRow = new LinearLayout(a);
            addActionBtn(favRow, "📞 Quick Call…", BrandConfig.ACCENT, BrandConfig.BG,
                    () -> FavContactsSheet.showQuickCall(a), false);
            addActionBtn(favRow, "Manage Favourites…", MainActivity.RAISED, MainActivity.TEXT,
                    () -> FavContactsSheet.showManager(a, this::onRender), true);
            favCard.addView(favRow, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout.LayoutParams smGap = new LinearLayout.LayoutParams(-1, -2);
            smGap.topMargin = a.dp(10);
            LinearLayout phoneLeftCol = new LinearLayout(a);
            phoneLeftCol.setOrientation(LinearLayout.VERTICAL);
            phoneLeftCol.addView(avgSpeedCard, new LinearLayout.LayoutParams(-1, -2));
            phoneLeftCol.addView(favCard, smGap);
            LinearLayout ctrlPhonePane = twoColPane(phoneLeftCol, phoneSmartCard, 1f, 1.1f);

            ctrlTabPanes[0] = ctrlLightsPane;
            ctrlTabPanes[1] = ctrlHudPane;
            ctrlTabPanes[2] = ctrlPhonePane;
            for (LinearLayout cPane : ctrlTabPanes) {
                controlsPane.addView(cPane, new LinearLayout.LayoutParams(-1, -2));
            }
            selectControlsTab(0);

            LinearLayout telePane = new LinearLayout(a);
            telePane.setOrientation(LinearLayout.VERTICAL);
            telePane.addView(tele, new LinearLayout.LayoutParams(-1, -2));

            // ---- Optional ABRP Live Telemetry Card (opt-in, works on Private & Public builds) ----
            LinearLayout abrpCard = a.card();
            abrpCard.setPadding(a.dp(20), a.dp(14), a.dp(20), a.dp(14));
            LinearLayout abrpRow = new LinearLayout(a);
            abrpRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout abrpInfo = new LinearLayout(a);
            abrpInfo.setOrientation(LinearLayout.VERTICAL);
            abrpInfo.addView(a.text("ABRP Live Telemetry", 17, MainActivity.TEXT, true));
            abrpStatusVal = a.text(AbrpClient.statusSummary(a), 13, MainActivity.SUB, false);
            abrpInfo.addView(abrpStatusVal);
            abrpRow.addView(abrpInfo, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView abrpCfgBtn = a.text("Configure / QR…", 14, BrandConfig.ACCENT, true);
            abrpCfgBtn.setPadding(a.dp(14), a.dp(9), a.dp(14), a.dp(9));
            abrpCfgBtn.setBackground(MainActivity.round(BrandConfig.ACCENT_DEEP, a.dp(12)));
            abrpCfgBtn.setOnClickListener(v -> showAbrpSheet());
            LinearLayout.LayoutParams acp = new LinearLayout.LayoutParams(-2, -2);
            acp.rightMargin = a.dp(12);
            abrpRow.addView(abrpCfgBtn, acp);

            abrpToggle = new Toggle(a);
            abrpToggle.setLabel("ABRP Live Telemetry");
            abrpToggle.setOn(AbrpClient.isEnabled(a), false);
            abrpToggle.setOnChange(on -> {
                if (on && AbrpClient.token(a).isEmpty()) {
                    abrpToggle.setOn(false, false);
                    showAbrpSheet();
                    return;
                }
                AbrpClient.setEnabled(a, on);
                if (abrpStatusVal != null) abrpStatusVal.setText(AbrpClient.statusSummary(a));
            });
            abrpRow.addView(abrpToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
            abrpCard.addView(abrpRow, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams abrpLp = new LinearLayout.LayoutParams(-1, -2);
            abrpLp.topMargin = a.dp(10);
            telePane.addView(abrpCard, abrpLp);

            // ---- Safe "Check Settings" Self-Test Card (collapsible maintenance card) ----
            LinearLayout testRow = new LinearLayout(a);
            addActionBtn(testRow, "Run Check Settings Self-Test…", BrandConfig.ACCENT, BrandConfig.BG,
                    this::showSelfTestSheet, false);
            LinearLayout testCard = collapsibleCard(Words.t("pulse_ctrl_self_test"),
                    "Park-only diagnostic: tests 8 non-safety settings, verifies read-back, and restores originals.",
                    testRow);

            // System -> General: 2-column Nags-style layout with compact collapsible maintenance cards underneath
            LinearLayout sysLeftCol = new LinearLayout(a);
            sysLeftCol.setOrientation(LinearLayout.VERTICAL);
            sysLeftCol.addView(lnCard, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout sysRightCol = new LinearLayout(a);
            sysRightCol.setOrientation(LinearLayout.VERTICAL);
            sysRightCol.addView(prefCard, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout sysPane = twoColPane(sysLeftCol, sysRightCol, 1f, 1f);

            // System -> Tools: Webapp Link & Backup, ADB Rescue, Check Settings, Uninstall (zero scrolling)
            LinearLayout toolsLeftCol = new LinearLayout(a);
            toolsLeftCol.setOrientation(LinearLayout.VERTICAL);
            toolsLeftCol.addView(bkCard, new LinearLayout.LayoutParams(-1, -2));
            toolsLeftCol.addView(adbCard, smGap);

            LinearLayout toolsRightCol = new LinearLayout(a);
            toolsRightCol.setOrientation(LinearLayout.VERTICAL);
            toolsRightCol.addView(testCard, new LinearLayout.LayoutParams(-1, -2));
            toolsRightCol.addView(unCard, smGap);

            LinearLayout toolsPane = twoColPane(toolsLeftCol, toolsRightCol, 1f, 1f);

            // System -> Home Tiles: 2-column side-by-side (In Park left, While Driving right — zero scrolling)
            LinearLayout tilesPane = twoColPane(
                    buildHomeTilesCard(false, parkTileBtns),
                    buildHomeTilesCard(true, driveTileBtns), 1f, 1f);
            // Steering-Wheel Key Mapping card temporarily hidden from UI (code kept in SteeringKeys/KeyBindings for future work)

            subTabPanes[0] = controlsPane;
            subTabPanes[1] = telePane;
            subTabPanes[2] = sysPane;
            subTabPanes[3] = tilesPane;
            subTabPanes[4] = toolsPane;
            for (LinearLayout pane : subTabPanes) {
                pg.addView(pane, new LinearLayout.LayoutParams(-1, -2));
            }

            scroller = new ScrollView(a);
            scroller.setVerticalScrollBarEnabled(false);
            scroller.setFillViewport(true);
            scroller.addView(pg, new ScrollView.LayoutParams(-1, -2));
            this.root = scroller;
            selectSubTab(0);
        }

        @Override
        public void selectControlsTab(int idx) {
            int clamped = Math.max(0, Math.min(ctrlTabBtns.length - 1, idx));
            activeCtrlTab = clamped;
            boolean isBeta = NagService.isBetaUi(a);
            for (int i = 0; i < ctrlTabBtns.length; i++) {
                if (ctrlTabBtns[i] != null) MainActivity.paintSubTab(ctrlTabBtns[i], i == clamped, isBeta);
                if (ctrlTabPanes[i] != null) ctrlTabPanes[i].setVisibility(i == clamped ? View.VISIBLE : View.GONE);
            }
            if (scroller != null) scroller.scrollTo(0, 0);
        }

        @Override
        public int activeControlsTab() {
            return activeCtrlTab;
        }

        private LinearLayout twoColPane(View left, View right, float lw, float rw) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(a.portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            if (a.portrait) {
                row.addView(left, new LinearLayout.LayoutParams(-1, -2));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.topMargin = a.dp(12);
                row.addView(right, rp);
            } else {
                row.addView(left, new LinearLayout.LayoutParams(0, -2, lw));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, -2, rw);
                rp.leftMargin = a.dp(14);
                row.addView(right, rp);
            }
            return row;
        }

        private TextView dropdownBtn(String label) {
            TextView b = a.text(label + "  \u25BE", 13, BrandConfig.ACCENT, true);
            b.setSingleLine(true);
            b.setBackground(a.buttonBg(BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, BrandConfig.ACCENT_DEEP, a.dp(10), 1));
            b.setPadding(a.dp(12), a.dp(7), a.dp(12), a.dp(7));
            b.setClickable(true);
            return b;
        }

        private interface IntPick { void onPick(int which); }

        private void showDropdownPicker(String title, String[] items, int selected, final IntPick cb) {
            new android.app.AlertDialog.Builder(a)
                    .setTitle(title)
                    .setSingleChoiceItems(items, selected, (d, which) -> {
                        d.dismiss();
                        cb.onPick(which);
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }

        private LinearLayout collapsibleCard(String title, String subtitle, final View content) {
            LinearLayout card = a.card();
            card.setPadding(a.dp(18), a.dp(11), a.dp(18), a.dp(11));
            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setClickable(true);
            LinearLayout titles = new LinearLayout(a);
            titles.setOrientation(LinearLayout.VERTICAL);
            titles.addView(a.text(title, 16, MainActivity.TEXT, true));
            titles.addView(a.text(subtitle, 12, MainActivity.SUB, false));
            head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView chev = a.text("\u25B8", 18, MainActivity.SUB, true);
            chev.setPadding(a.dp(10), 0, 0, 0);
            head.addView(chev, new LinearLayout.LayoutParams(-2, -2));
            card.addView(head, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            clp.topMargin = a.dp(10);
            content.setVisibility(View.GONE);
            card.addView(content, clp);
            head.setOnClickListener(v -> {
                boolean open = content.getVisibility() != View.VISIBLE;
                content.setVisibility(open ? View.VISIBLE : View.GONE);
                chev.setText(open ? "\u25BE" : "\u25B8");
            });
            return card;
        }

        @Override
        public void selectSubTab(int idx) {
            int clamped = Math.max(0, Math.min(subTabPanes.length - 1, idx));
            activeSubTab = clamped;
            String[] titles = {"Controls", "Telemetry", "General", "Home Tiles", Words.t("pulse_sub_tools")};
            if (pageTitle != null) pageTitle.setText(titles[clamped]);
            for (int i = 0; i < subTabBtns.length; i++) {
                if (subTabBtns[i] != null) MainActivity.paintPick(subTabBtns[i], i == clamped);
                if (subTabPanes[i] != null) subTabPanes[i].setVisibility(i == clamped ? View.VISIBLE : View.GONE);
            }
            if (scroller != null) scroller.scrollTo(0, 0);
            if (clamped == 1) NagService.pulseRefreshTelemetry(a);
            if (clamped == 2) refreshBackupStatus();
            if (clamped == 3) refreshHomeTileButtons();
            onRender();
        }

        private LinearLayout buildHomeTilesCard(final boolean driving, final TextView[] btns) {
            LinearLayout card = a.card();
            card.setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14));
            LinearLayout hdr = new LinearLayout(a);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout titles = new LinearLayout(a);
            titles.setOrientation(LinearLayout.VERTICAL);
            titles.addView(a.text(driving ? "While Driving — Quick Tiles" : "In Park — Quick Tiles",
                    18, MainActivity.TEXT, true));
            titles.addView(a.text(driving
                            ? "Safe while moving. Tap any slot to change."
                            : "Hardware, Modes & toggles. Tap to change.",
                    12, MainActivity.SUB, false));
            hdr.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView resetBtn = a.text("Reset", 12, BrandConfig.ACCENT, true);
            resetBtn.setPadding(a.dp(10), a.dp(6), a.dp(10), a.dp(6));
            resetBtn.setBackground(MainActivity.round(BrandConfig.ACCENT_DEEP, a.dp(8)));
            resetBtn.setClickable(true);
            resetBtn.setOnClickListener(v -> {
                LauncherStore.resetHomeTiles(a, driving);
                refreshHomeTileButtons();
                toast("Reset " + (driving ? "Driving" : "Park") + " quick tiles to defaults");
            });
            hdr.addView(resetBtn, new LinearLayout.LayoutParams(-2, -2));
            card.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

            for (int r = 0; r < 3; r++) {
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = a.dp(r == 0 ? 10 : 8);
                for (int c = 0; c < 2; c++) {
                    final int slot = r * 2 + c;
                    TextView b = a.text("", 13, MainActivity.TEXT, true);
                    b.setGravity(Gravity.CENTER);
                    b.setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8));
                    b.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
                    b.setClickable(true);
                    b.setOnClickListener(v -> showHomeTileSlotMenu(slot, driving));
                    btns[slot] = b;
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, a.dp(64), 1f);
                    if (c > 0) blp.leftMargin = a.dp(8);
                    row.addView(b, blp);
                }
                card.addView(row, rlp);
            }
            return card;
        }

        private String homeTileShortLabel(String id, boolean isHold) {
            if (HomeTiles.isDirectCall(id)) {
                FavContacts.Contact c = FavContactsSheet.findContact(a, HomeTiles.directCallNumber(id));
                return c != null ? ("Call " + c.name) : "Call";
            }
            HomeTiles.Item it = isHold ? HomeTiles.findHold(id) : HomeTiles.find(id);
            if (it == null || (isHold && HomeTiles.NONE.equals(it.id))) return "—";
            return it.shortLabel;
        }

        private void refreshHomeTileButtons() {
            for (int i = 0; i < HomeTiles.SLOT_COUNT; i++) {
                if (parkTileBtns[i] != null) {
                    String tapLbl = homeTileShortLabel(LauncherStore.getHomeTile(a, i, false), false);
                    String holdLbl = homeTileShortLabel(LauncherStore.getHomeTileHold(a, i, false), true);
                    parkTileBtns[i].setText("Slot " + (i + 1) + " · " + tapLbl + "\nHold: " + holdLbl);
                }
                if (driveTileBtns[i] != null) {
                    String tapLbl = homeTileShortLabel(LauncherStore.getHomeTile(a, i, true), false);
                    String holdLbl = homeTileShortLabel(LauncherStore.getHomeTileHold(a, i, true), true);
                    driveTileBtns[i].setText("Slot " + (i + 1) + " · " + tapLbl + "\nHold: " + holdLbl);
                }
            }
        }

        private void showHomeTileSlotMenu(final int slot, final boolean driving) {
            String tapLbl = homeTileShortLabel(LauncherStore.getHomeTile(a, slot, driving), false);
            String holdLbl = homeTileShortLabel(LauncherStore.getHomeTileHold(a, slot, driving), true);
            String[] choices = {
                    "Tap Action: " + tapLbl,
                    "Hold Action: " + ("—".equals(holdLbl) ? "None" : holdLbl)
            };
            new android.app.AlertDialog.Builder(a)
                    .setTitle("Slot " + (slot + 1) + (driving ? " (While Driving)" : " (In Park)"))
                    .setItems(choices, (d, which) -> {
                        if (which == 0) showHomeTilePicker(slot, driving, false);
                        else showHomeTilePicker(slot, driving, true);
                    })
                    .setNegativeButton("Close", null)
                    .show();
        }

        private void showHomeTilePicker(final int slot, final boolean driving, final boolean isHold) {
            final String curId = isHold
                    ? LauncherStore.getHomeTileHold(a, slot, driving)
                    : LauncherStore.getHomeTile(a, slot, driving);
            final java.util.List<HomeTiles.Item> opts = new java.util.ArrayList<>(isHold
                    ? HomeTiles.holdOptionsFor(driving)
                    : HomeTiles.optionsFor(driving));
            for (FavContacts.Contact c : FavContactsSheet.load(a, Drivers.current(a))) {
                String clean = FavContacts.cleanNumber(c.number);
                if (clean.isEmpty()) continue;
                opts.add(new HomeTiles.Item(HomeTiles.directCallId(clean), "Call " + c.name,
                        "Direct Call: " + c.name + " (" + c.number + ")", false));
            }
            final String[] labels = new String[opts.size()];
            for (int i = 0; i < opts.size(); i++) {
                HomeTiles.Item it = opts.get(i);
                labels[i] = it.pickerLabel + (it.id.equals(curId) ? "  ✓" : "");
            }
            new android.app.AlertDialog.Builder(a)
                    .setTitle("Slot " + (slot + 1) + (isHold ? " Hold" : " Tap")
                            + (driving ? " (While Driving)" : " (In Park)"))
                    .setItems(labels, (d, which) -> {
                        HomeTiles.Item picked = opts.get(which);
                        if (isHold) LauncherStore.setHomeTileHold(a, slot, driving, picked.id);
                        else LauncherStore.setHomeTile(a, slot, driving, picked.id);
                        refreshHomeTileButtons();
                        toast("Slot " + (slot + 1) + (isHold ? " Hold" : " Tap") + " → " + picked.shortLabel);
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }

        private LinearLayout metricTile(String label, TextView value) {
            LinearLayout tile = new LinearLayout(a);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            tile.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));
            TextView lbl = a.text(label, 11, MainActivity.SUB, true);
            lbl.setLetterSpacing(0.08f);
            tile.addView(lbl);
            value.setPadding(0, a.dp(3), 0, 0);
            tile.addView(value);
            return tile;
        }

        private void addActionBtn(LinearLayout row, String label, int bg, int fg, Runnable r, boolean marginLeft) {
            TextView b = a.text(label, 15, fg, true);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setPadding(a.dp(6), 0, a.dp(6), 0);
            b.setBackground(MainActivity.round(bg, a.dp(10)));
            b.setClickable(true);
            b.setOnClickListener(v -> r.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(48), 1f);
            if (marginLeft) lp.leftMargin = a.dp(8);
            row.addView(b, lp);
        }

        private void refreshBackupStatus() {
            backupStatus.setText(PulseBackup.statusLine(a));
        }

        private void setRowEnabled(LinearLayout row, boolean enabled) {
            if (row == null) return;
            for (int i = 0; i < row.getChildCount(); i++) {
                View child = row.getChildAt(i);
                child.setEnabled(enabled);
                child.setClickable(enabled);
                child.setAlpha(enabled ? 1f : 0.38f);
            }
        }

        private interface IntSupplier { int get(); }

        private TextView makeCarToggleBtn(LinearLayout parent, String labelKey, String getter, String setter, IntSupplier current) {
            String label = Words.t(labelKey);
            TextView btn = a.text(label + ": —", 14, MainActivity.TEXT, true);
            btn.setGravity(Gravity.CENTER);
            btn.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            btn.setClickable(true);
            btn.setVisibility(View.GONE); // shown once car confirms support
            btn.setOnClickListener(v -> {
                boolean next = current.get() != 1;
                NagService.pulseSetCarToggle(a, getter, setter, label, next);
                toast(label + " -> " + (next ? "ON" : "OFF"));
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, a.dp(42));
            lp.topMargin = a.dp(8);
            parent.addView(btn, lp);
            return btn;
        }

        private void updateCarToggleBtn(TextView btn, String labelKey, int state) {
            if (btn == null) return;
            if (state < 0) {
                btn.setVisibility(View.GONE);
                return;
            }
            btn.setVisibility(View.VISIBLE);
            String label = Words.t(labelKey);
            btn.setText(label + ": " + (state == 1 ? Words.t("toggle_on") : Words.t("toggle_off")));
            MainActivity.paintPick(btn, state == 1);
        }

        private void toast(String msg) {
            Toast.makeText(a, msg, Toast.LENGTH_SHORT).show();
        }

        @Override public int id() { return TAB_PULSE; }
        @Override public String label() { return "Pulse"; }
        @Override public int glyph() { return Glyph.PULSE; }
        @Override public View view() { return root; }
        @Override public boolean isLive() { return true; }

        @Override
        public void onEnter() {
            NagService.pulseRefreshTelemetry(a);
            refreshBackupStatus();
            onRender();
        }

        @Override
        public void onRender() {
            AdbRescue.Status st = AdbRescue.inspect(a);
            adbToggle.setOn(AdbRescue.isEnabled(a), false);
            if (wifiRow != null) {
                wifiRow.setVisibility(NagService.isLauncherOnly(a) ? View.VISIBLE : View.GONE);
            }
            if (keepWifiToggle != null) keepWifiToggle.setOn(AdbRescue.isKeepWifiEnabled(a), false);
            homeKeepToggle.setOn(LauncherStore.isKeepDefaultHome(a), false);
            if (keyToggle != null) {
                keyToggle.setOn(SteeringKeys.isEnabled(a), false);
                keyStatusVal.setText("Status: " + SteeringKeys.statusLine(a));
                renderKeyBindingsList();
            }
            if (favContactsStatus != null) {
                int d = Drivers.current(a);
                int cnt = FavContactsSheet.load(a, d).size();
                String callMode = FavContactsSheet.hasCallPerm(a) ? "Direct Call ready" : "Dialer mode (grant ADB for 1-tap)";
                favContactsStatus.setText(Drivers.name(a, d) + ": " + cnt + " / " + FavContacts.MAX_FAVS + " saved · " + callMode);
            }
            adbStdVal.setText(st.adbEnabled == 1 ? "ON (1)" : st.adbEnabled == 0 ? "OFF (0)" : "—");
            adbStdVal.setTextColor(st.adbEnabled == 1 ? BrandConfig.GREEN : BrandConfig.WARN);
            boolean wOk = AdbRescue.isTruthy(st.wirelessEnabled) && "1".equals(st.wirelessConnect);
            adbWireVal.setText(st.wirelessEnabled + " / " + st.wirelessConnect);
            adbWireVal.setTextColor(wOk ? BrandConfig.GREEN : MainActivity.TEXT);
            adbPermVal.setText(st.hasPermission ? "Granted" : "Needs grant");
            adbPermVal.setTextColor(st.hasPermission ? BrandConfig.GREEN : BrandConfig.WARN);
            adbDiag.setText("Last check: " + st.lastAction);

            PulseFeatures.Telemetry t = NagService.pulseTelemetry;
            if (t == null) return;
            int[] areaIds = {PulseExtras.AMBIENT_AREA_WHOLE, PulseExtras.AMBIENT_AREA_FRONT, PulseExtras.AMBIENT_AREA_REAR};
            for (int i = 0; i < 3; i++) {
                if (ambAreaBtns[i] != null) MainActivity.paintPick(ambAreaBtns[i], t.ambientArea == areaIds[i]);
            }
            for (int i = 0; i < 6; i++) {
                if (ambBrightBtns[i] != null) MainActivity.paintPick(ambBrightBtns[i], t.ambientBrightness == i);
            }
            if (ambDynBtn != null) ambDynBtn.setText("Dynamic: " + (t.ambientDynamic == 1 ? "ON" : t.ambientDynamic == 0 ? "OFF" : "—"));
            if (ambRhyBtn != null) ambRhyBtn.setText("Rhythm: " + (t.ambientRhythm == 1 ? "ON" : t.ambientRhythm == 0 ? "OFF" : "—"));
            if (hlVal != null) hlVal.setText("Level " + PulseExtras.headlightLabel(t.headlightLevel));
            if (welcomeBtn != null) welcomeBtn.setText("Welcome: " + (t.welcomeLights == 1 ? "ON" : t.welcomeLights == 0 ? "OFF" : "—"));
            updateCarToggleBtn(lockWinBtn, "toggle_lock_close_win", t.lockCloseWindows);
            updateCarToggleBtn(rainWinBtn, "toggle_rain_close_win", t.rainCloseWindows);
            updateCarToggleBtn(autoWiperBtn, "toggle_auto_wiper", t.autoWiper);
            updateCarToggleBtn(speedLockBtn, "toggle_overspeed_lock", t.overspeedLock);
            updateCarToggleBtn(mirrorFoldBtn, "toggle_mirror_autofold", t.mirrorAutoFold);
            if (appModeBtn != null) {
                appModeBtn.setText(Onboarding.modeLabel(
                        NagService.isLauncherOnly(a) ? Onboarding.MODE_LAUNCHER_ONLY : Onboarding.MODE_FULL) + "  \u25BE");
            }
            if (moveProjBtn != null) {
                boolean on = NagService.isMoveProjection(a);
                moveProjBtn.setText("Wireless AA / CarPlay Follow-Up: " + (on ? "ON" : "OFF"));
                MainActivity.paintPick(moveProjBtn, on);
            }
            if (pm25AutoBtn != null) {
                boolean on = NagService.isAutoPm25Recirc(a);
                pm25AutoBtn.setText("Auto-Recirc (PM2.5): " + (on ? "ON" : "OFF"));
                MainActivity.paintPick(pm25AutoBtn, on);
            }
            if (hlDimBtn != null) {
                boolean on = NagService.isHeadlightDim(a);
                hlDimBtn.setText("Headlight Dim: " + (on ? "ON" : "OFF"));
                MainActivity.paintPick(hlDimBtn, on);
            }
            if (cabinRefreshBtn != null) {
                boolean on = NagService.isCabinRefreshActive();
                int sec = NagService.cabinSmart.cabinRefreshRemainingSec(android.os.SystemClock.elapsedRealtime());
                cabinRefreshBtn.setText(on ? ("Cabin Refresh ACTIVE (" + sec + "s) — Tap to Restore")
                        : "Cabin Refresh / Rapid Defog (2 min)");
            }
            if (avgSpeedBtn != null) {
                boolean on = NagService.isAvgSpeedEnabled(a);
                avgSpeedBtn.setText("Avg Speed: " + (on ? "ON" : "OFF"));
                MainActivity.paintPick(avgSpeedBtn, on);
            }
            if (avgSpeedDemoBtn != null) {
                boolean demo = NagService.avgSpeedTracker.isDemo();
                avgSpeedDemoBtn.setText(demo ? "Stop Demo" : "Test Overlay");
            }
            if (avgSpeedGrantBtn != null) {
                boolean hasPerm = NagService.hasAvgSpeedGpsPermission(a);
                avgSpeedGrantBtn.setVisibility(hasPerm ? View.GONE : View.VISIBLE);
            }
            if (avgSpeedStatusView != null) {
                avgSpeedStatusView.setText(NagService.avgSpeedStatusLine(a));
            }
            if (hudPowerBtn != null) {
                hudPowerBtn.setText("HUD: " + (t.hudState == 1 ? "ON" : t.hudState == 0 ? "OFF" : "—"));
                MainActivity.paintPick(hudPowerBtn, t.hudState == 1);
            }
            if (hudModeBtn != null) {
                hudModeBtn.setText("Mode: " + HudAuto.modeLabel(t.hudMode));
                MainActivity.paintPick(hudModeBtn, t.hudMode == HudAuto.MODE_SNOW);
            }
            if (hudNavBtn != null) {
                hudNavBtn.setText("Nav: " + (t.hudNav == 1 ? "ON" : t.hudNav == 0 ? "OFF" : "—"));
                MainActivity.paintPick(hudNavBtn, t.hudNav == 1);
            }
            if (hudDriverBtn != null) {
                hudDriverBtn.setText("Driver: " + (t.hudDriver == 1 ? "ON" : t.hudDriver == 0 ? "OFF" : "—"));
                MainActivity.paintPick(hudDriverBtn, t.hudDriver == 1);
            }
            if (hudHeightVal != null) hudHeightVal.setText("H: " + HudAuto.heightLabel(t.hudHeight));
            if (hudAngleVal != null) hudAngleVal.setText("Rot: " + HudAuto.angleLabel(t.hudAngle));
            if (hudBrightVal != null) hudBrightVal.setText("Bri: " + (t.hudBrightness > 0 ? t.hudBrightness : "—"));
            if (hudAutoBtn != null) {
                boolean on = NagService.isHudAuto(a);
                hudAutoBtn.setText("Auto HUD: " + (on ? "ON" : "OFF"));
                MainActivity.paintPick(hudAutoBtn, on);
            }
            if (hudAutoRangeVal != null) {
                float lx = NagService.pulseLastLux;
                String lxStr = Float.isNaN(lx) ? "" : (" · " + Math.round(lx) + " lx");
                hudAutoRangeVal.setText("D" + Drivers.current(a) + " "
                        + NagService.hudAutoMin(a) + "–" + NagService.hudAutoMax(a) + lxStr);
            }
            flVal.setText(PulseFeatures.tyreText(t.fl));
            frVal.setText(PulseFeatures.tyreText(t.fr));
            rlVal.setText(PulseFeatures.tyreText(t.rl));
            rrVal.setText(PulseFeatures.tyreText(t.rr));
            modeVal.setText(PulseFeatures.driveModeLabel(t.driveMode));
            regenVal.setText(PulseFeatures.regenLabel(t.regen));
            shadeVal.setText(t.sunshadePct >= 0 ? t.sunshadePct + "%" : "—");
            String v12Txt = PulseFeatures.voltage12vLabel(t.battery12v, t.undervoltage12v);
            v12Val.setText(v12Txt);
            v12Val.setTextColor("Low".equals(v12Txt) ? BrandConfig.WARN : BrandConfig.GREEN);
            String out = Float.isNaN(t.outsideTemp) ? "—" : Math.round(t.outsideTemp) + "°C";
            String set = (t.mainTemp > 0 ? t.mainTemp + "°C" : "—")
                    + " / " + (t.deputyTemp > 0 ? t.deputyTemp + "°C" : "—");
            tempVal.setText(out + " out  ·  " + set);

            int ver = NagService.tripsVersion;
            if (cachedTrips == null || cachedTripsVer != ver) {
                NagService.ensureTripsImported(a);
                cachedTrips = Trips.load(new java.io.File(a.getFilesDir(), NagService.TRIPS_FILE));
                cachedTripsVer = ver;
            }
            PulseFeatures.RealRange rr = PulseFeatures.calcRealRange(cachedTrips, NagService.live);
            if (rr.realKm >= 0) {
                String full = rr.fullKm > 0 ? (" · 100% ≈ " + rr.fullKm + " km") : "";
                realRangeVal.setText("~" + rr.realKm + " km\n" + PulseFeatures.effText(rr.recentEff) + full);
            } else {
                realRangeVal.setText("—");
            }
            cityRangeVal.setText(rr.cityKm >= 0
                    ? ("~" + rr.cityKm + " km\n" + PulseFeatures.effText(rr.cityEff)) : "—");
            hwyRangeVal.setText(rr.hwyKm >= 0
                    ? ("~" + rr.hwyKm + " km\n" + PulseFeatures.effText(rr.hwyEff)) : "—");
            if (abrpToggle != null) abrpToggle.setOn(AbrpClient.isEnabled(a), false);
            if (abrpStatusVal != null) abrpStatusVal.setText(AbrpClient.statusSummary(a));
        }

        private void showAbrpSheet() {
            LinearLayout content = new LinearLayout(a);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(a.dp(20), a.dp(16), a.dp(20), a.dp(16));

            content.addView(a.text("ABRP Live Telemetry Setup", 20, MainActivity.TEXT, true));
            TextView hint = a.text("Pushes live SoC, power, speed, charging & temps directly to A Better Routeplanner. "
                    + "Find your Generic Token in ABRP → Settings → Car → Live Data → Generic.", 13, MainActivity.SUB, false);
            hint.setPadding(0, a.dp(4), 0, a.dp(12));
            content.addView(hint);

            final android.widget.EditText tokInput = new android.widget.EditText(a);
            tokInput.setHint("ABRP Generic User Token");
            tokInput.setText(AbrpClient.token(a));
            tokInput.setSingleLine(true);
            tokInput.setTextColor(MainActivity.TEXT);
            tokInput.setHintTextColor(MainActivity.SUB);
            tokInput.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            tokInput.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));

            final android.widget.EditText keyInput = new android.widget.EditText(a);
            keyInput.setHint("Custom API Key (optional — leave blank for default)");
            keyInput.setText(AbrpClient.apiKey(a));
            keyInput.setSingleLine(true);
            keyInput.setTextColor(MainActivity.TEXT);
            keyInput.setHintTextColor(MainActivity.SUB);
            keyInput.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            keyInput.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));

            final TextView statusMsg = a.text(AbrpClient.statusSummary(a), 13, BrandConfig.ACCENT_TEXT, false);
            statusMsg.setPadding(0, a.dp(8), 0, a.dp(8));

            // Start temporary local Wi-Fi QR setup server (port 8766) so driver can paste token from phone
            final AbrpClient.SetupServer setupSrv = new AbrpClient.SetupServer(a, () -> {
                tokInput.setText(AbrpClient.token(a));
                keyInput.setText(AbrpClient.apiKey(a));
                statusMsg.setTextColor(BrandConfig.GREEN);
                statusMsg.setText("Token received from phone (" + AbrpTelemetry.maskToken(AbrpClient.token(a)) + ")!");
                if (abrpToggle != null) abrpToggle.setOn(AbrpClient.isEnabled(a), false);
                if (abrpStatusVal != null) abrpStatusVal.setText(AbrpClient.statusSummary(a));
            });
            boolean srvOk = setupSrv.start();
            java.util.List<String> ips = ReportServer.addresses();
            String setupUrl = (srvOk && !ips.isEmpty())
                    ? ("http://" + ips.get(0) + ":" + AbrpTelemetry.SETUP_PORT + "/abrp" + setupSrv.authQuery()) : null;

            LinearLayout cols = new LinearLayout(a);
            cols.setOrientation(a.portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);

            // Left column: Token + API Key + GPS toggle + Test/Save buttons
            LinearLayout formCol = new LinearLayout(a);
            formCol.setOrientation(LinearLayout.VERTICAL);
            formCol.addView(a.text("ABRP Generic User Token", 13, MainActivity.SUB, true));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
            tlp.topMargin = a.dp(4);
            formCol.addView(tokInput, tlp);

            TextView kLbl = a.text("Custom API Key (optional)", 13, MainActivity.SUB, true);
            kLbl.setPadding(0, a.dp(10), 0, 0);
            formCol.addView(kLbl);
            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(-1, -2);
            klp.topMargin = a.dp(4);
            formCol.addView(keyInput, klp);

            LinearLayout gpsRow = new LinearLayout(a);
            gpsRow.setGravity(Gravity.CENTER_VERTICAL);
            gpsRow.setPadding(0, a.dp(12), 0, a.dp(4));
            gpsRow.addView(a.text("Include GPS coordinates (when allowed)", 14, MainActivity.TEXT, false),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            Toggle gpsToggle = new Toggle(a);
            gpsToggle.setLabel("Include GPS");
            gpsToggle.setOn(AbrpClient.isSendGps(a), false);
            gpsToggle.setOnChange(on -> AbrpClient.setSendGps(a, on));
            gpsRow.addView(gpsToggle, new LinearLayout.LayoutParams(a.dp(68), a.dp(36)));
            formCol.addView(gpsRow, new LinearLayout.LayoutParams(-1, -2));
            formCol.addView(statusMsg);

            final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(a)
                    .setView(content)
                    .create();
            dlg.setOnDismissListener(d -> setupSrv.stop());

            LinearLayout btns = new LinearLayout(a);
            addActionBtn(btns, "Test Connection", MainActivity.RAISED, MainActivity.TEXT, () -> {
                String t = tokInput.getText().toString().trim();
                String k = keyInput.getText().toString().trim();
                statusMsg.setTextColor(BrandConfig.ACCENT_TEXT);
                statusMsg.setText("Sending test telemetry to ABRP…");
                AbrpClient.testConnection(a, t, k, (ok, msg) -> {
                    statusMsg.setTextColor(ok ? BrandConfig.GREEN : BrandConfig.WARN);
                    statusMsg.setText(msg);
                    if (abrpStatusVal != null) abrpStatusVal.setText(AbrpClient.statusSummary(a));
                });
            }, false);
            addActionBtn(btns, "Save", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                String t = tokInput.getText().toString().trim();
                String k = keyInput.getText().toString().trim();
                AbrpClient.setToken(a, t);
                AbrpClient.setApiKey(a, k);
                if (!t.isEmpty()) AbrpClient.setEnabled(a, true);
                else AbrpClient.setEnabled(a, false);
                if (abrpToggle != null) abrpToggle.setOn(AbrpClient.isEnabled(a), false);
                if (abrpStatusVal != null) abrpStatusVal.setText(AbrpClient.statusSummary(a));
                dlg.dismiss();
                toast(t.isEmpty() ? "ABRP token cleared" : "ABRP Live Telemetry saved");
            }, true);
            formCol.addView(btns, new LinearLayout.LayoutParams(-1, -2));

            // Right column: QR code for phone paste over car Wi-Fi / hotspot
            LinearLayout qrCol = new LinearLayout(a);
            qrCol.setOrientation(LinearLayout.VERTICAL);
            qrCol.setGravity(Gravity.CENTER_HORIZONTAL);
            qrCol.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(14)));
            qrCol.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12));
            qrCol.addView(a.text("Paste from Phone", 14, MainActivity.TEXT, true));
            if (setupUrl != null) {
                android.view.View qrView = makeAbrpQrView(setupUrl);
                if (qrView != null) qrCol.addView(qrView);
                TextView urlTv = a.text(setupUrl, 12, BrandConfig.ACCENT_TEXT, true);
                urlTv.setGravity(Gravity.CENTER_HORIZONTAL);
                qrCol.addView(urlTv);
                TextView sub = a.text("Scan on same Wi-Fi / hotspot", 11, MainActivity.SUB, false);
                sub.setGravity(Gravity.CENTER_HORIZONTAL);
                qrCol.addView(sub);
            } else {
                TextView noWifi = a.text("Connect car to Wi-Fi or turn on car hotspot to paste via QR.",
                        12, MainActivity.SUB, false);
                noWifi.setGravity(Gravity.CENTER_HORIZONTAL);
                noWifi.setPadding(0, a.dp(18), 0, a.dp(18));
                qrCol.addView(noWifi);
            }

            if (a.portrait) {
                cols.addView(formCol, new LinearLayout.LayoutParams(-1, -2));
                LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, -2);
                qlp.topMargin = a.dp(12);
                cols.addView(qrCol, qlp);
            } else {
                cols.addView(formCol, new LinearLayout.LayoutParams(0, -2, 1.45f));
                LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(0, -2, 1f);
                qlp.leftMargin = a.dp(14);
                cols.addView(qrCol, qlp);
            }
            content.addView(cols, new LinearLayout.LayoutParams(-1, -2));

            if (dlg.getWindow() != null) {
                dlg.getWindow().setBackgroundDrawable(MainActivity.round(BrandConfig.SHEET, a.dp(18)));
            }
            dlg.show();
        }

        private android.view.View makeAbrpQrView(String url) {
            final QrCode qr = QrCode.encode(url);
            if (qr == null) return null;
            int quiet = 3, total = qr.size + quiet * 2, scale = 7, px = total * scale;
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
            cv.drawColor(0xFFFFFFFF);
            android.graphics.Paint p = new android.graphics.Paint();
            p.setColor(0xFF000000);
            for (int y = 0; y < qr.size; y++) {
                for (int x = 0; x < qr.size; x++) {
                    if (qr.dark[y][x]) cv.drawRect((x + quiet) * scale, (y + quiet) * scale,
                            (x + quiet + 1) * scale, (y + quiet + 1) * scale, p);
                }
            }
            android.widget.ImageView iv = new android.widget.ImageView(a);
            iv.setImageBitmap(bmp);
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            iv.setBackground(MainActivity.round(0xFFFFFFFF, a.dp(10)));
            iv.setPadding(a.dp(6), a.dp(6), a.dp(6), a.dp(6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(156), a.dp(156));
            lp.topMargin = a.dp(8);
            lp.bottomMargin = a.dp(8);
            iv.setLayoutParams(lp);
            return iv;
        }

        private void renderKeyBindingsList() {
            if (keyBindingsBox == null) return;
            keyBindingsBox.removeAllViews();
            final java.util.List<KeyBindings.Binding> list = SteeringKeys.bindings(a);
            if (list.isEmpty()) {
                TextView empty = a.text("No buttons mapped yet — tap + Learn & Map Button to add one.",
                        13, MainActivity.SUB, false);
                empty.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
                keyBindingsBox.addView(empty);
                return;
            }
            for (int i = 0; i < list.size(); i++) {
                final int idx = i;
                final KeyBindings.Binding b = list.get(i);
                TextView row = a.text(b.describeKey() + " → " + friendlyKeyActionLabel(b.actionId), 14, MainActivity.TEXT, true);
                row.setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10));
                row.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
                row.setClickable(true);
                row.setOnClickListener(v -> showKeyActionPicker(b.describeKey(), b.keyCode, b.click, idx));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) lp.topMargin = a.dp(6);
                keyBindingsBox.addView(row, lp);
            }
        }

        private String friendlyKeyActionLabel(String actionId) {
            String pkg = KeyBindings.appPackageOf(actionId);
            if (pkg != null) {
                try {
                    android.content.pm.PackageManager pm = a.getPackageManager();
                    CharSequence lbl = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
                    if (lbl != null && lbl.length() > 0) return "Launch App: " + lbl;
                } catch (Throwable ignored) {}
                return "Launch App: " + pkg;
            }
            return KeyBindings.actionLabel(actionId);
        }

        private void showKeyActionPicker(final String desc, final int keyCode, final int click, final int editIndex) {
            String[] builtIn = KeyBindings.actionLabels();
            String[] items = new String[builtIn.length + 1];
            items[0] = "Launch Installed App…";
            System.arraycopy(builtIn, 0, items, 1, builtIn.length);
            android.app.AlertDialog.Builder bld = new android.app.AlertDialog.Builder(a)
                    .setTitle("Action for " + desc)
                    .setItems(items, (d, which) -> {
                        if (which == 0) {
                            showInstalledAppKeyPicker(desc, keyCode, click);
                            return;
                        }
                        KeyBindings.Action act = KeyBindings.ACTIONS[which - 1];
                        SteeringKeys.upsertBinding(a, keyCode, click, act.id);
                        if (!SteeringKeys.isEnabled(a)) SteeringKeys.setEnabled(a, true);
                        onRender();
                        toast(desc + " → " + act.label);
                    })
                    .setNegativeButton("Cancel", null);
            if (editIndex >= 0) {
                bld.setNeutralButton("Remove", (d, w) -> {
                    SteeringKeys.removeBindingAt(a, editIndex);
                    onRender();
                    toast("Removed " + desc);
                });
            }
            bld.show();
        }

        private void showInstalledAppKeyPicker(final String desc, final int keyCode, final int click) {
            android.content.pm.PackageManager pm = a.getPackageManager();
            android.content.Intent q = new android.content.Intent(android.content.Intent.ACTION_MAIN, null);
            q.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
            java.util.List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(q, 0);
            java.util.Collections.sort(apps, (x, y) ->
                    String.valueOf(x.loadLabel(pm)).compareToIgnoreCase(String.valueOf(y.loadLabel(pm))));
            final String[] names = new String[apps.size()];
            final String[] pkgs = new String[apps.size()];
            for (int i = 0; i < apps.size(); i++) {
                names[i] = String.valueOf(apps.get(i).loadLabel(pm));
                pkgs[i] = apps.get(i).activityInfo.packageName;
            }
            if (names.length == 0) {
                toast("No launchable apps found");
                return;
            }
            new android.app.AlertDialog.Builder(a)
                    .setTitle("Pick App for " + desc)
                    .setItems(names, (d, which) -> {
                        String actId = KeyBindings.appActionId(pkgs[which]);
                        if (actId == null) return;
                        SteeringKeys.upsertBinding(a, keyCode, click, actId);
                        if (!SteeringKeys.isEnabled(a)) SteeringKeys.setEnabled(a, true);
                        onRender();
                        toast(desc + " → Launch " + names[which]);
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }

        private void showSelfTestSheet() {
            final java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
            final TextView logTv = a.text("Checking Park & running 8 safe setting probes…\n"
                    + "Each setting is read, nudged, verified, and restored automatically.\n", 14, MainActivity.TEXT, false);
            logTv.setTypeface(android.graphics.Typeface.MONOSPACE);
            final StringBuilder buf = new StringBuilder();
            Sheet sh = new Sheet(a, "Check Settings (Self-Test)");
            sh.view(logTv)
                    .button("Stop", false, () -> {
                        cancel.set(true);
                        toast("Stopping self-test…");
                    })
                    .button("Close", true, () -> cancel.set(true))
                    .show();
            NagService.pulseRunSelfTest(a, cancel, new NagService.SelfTestCallback() {
                @Override
                public void onStep(int index, String label, int verdict, String detail) {
                    a.runOnUiThread(() -> {
                        buf.append(SelfTest.statusIcon(verdict)).append(' ')
                                .append(label).append(": ").append(SelfTest.statusLabel(verdict))
                                .append("  (").append(detail).append(")\n");
                        logTv.setText(buf.toString());
                    });
                }

                @Override
                public void onFinished(int passed, int total, boolean aborted, String summary) {
                    a.runOnUiThread(() -> {
                        buf.append('\n')
                                .append(aborted ? "Stopped: " : "Done: ")
                                .append(passed).append('/').append(total).append(" verified & restored.");
                        logTv.setText(buf.toString());
                        onRender();
                    });
                }
            });
        }

        private void showSpokenAlertsDialog() {
            final PulseExtras.SpokenAlert[] list = PulseExtras.SPOKEN_ALERTS;
            final String[] items = new String[list.length];
            for (int i = 0; i < list.length; i++) {
                int v = NagService.pulseReadSpokenAlert(a, list[i].key);
                String st = v == 1 ? "ON" : v == 0 ? "OFF" : "—";
                items[i] = list[i].label + "  [" + st + "]";
            }
            new android.app.AlertDialog.Builder(a)
                    .setTitle("Spoken Alerts (Voice Reminders)")
                    .setItems(items, (d, which) -> {
                        final PulseExtras.SpokenAlert al = list[which];
                        int cur = NagService.pulseReadSpokenAlert(a, al.key);
                        final boolean next = cur != 1;
                        if (!next && al.safety) {
                            new android.app.AlertDialog.Builder(a)
                                    .setTitle("Turn off " + al.label + "?")
                                    .setMessage("This is a safety voice reminder. Are you sure you want to switch it off?")
                                    .setPositiveButton("Turn Off", (d2, w2) -> {
                                        NagService.pulseSetSpokenAlert(a, al.key, false,
                                                () -> a.runOnUiThread(() -> toast(al.label + " -> OFF")));
                                    })
                                    .setNegativeButton("Cancel", null)
                                    .show();
                        } else {
                            NagService.pulseSetSpokenAlert(a, al.key, next,
                                    () -> a.runOnUiThread(() -> toast(al.label + " -> " + (next ? "ON" : "OFF"))));
                        }
                    })
                    .setNegativeButton("Close", null)
                    .show();
        }

        private void showBluetoothPhonesDialog() {
            toast("Reading paired phones from car…");
            final int drv = Drivers.current(a);
            final String savedMac = NagService.pulseDriverPhoneMac(a, drv);
            NagService.pulseListPhonesAsync(a, (phones, err) -> a.runOnUiThread(() -> {
                if (err != null || phones == null || phones.isEmpty()) {
                    toast(err != null ? err : "No paired Bluetooth phones found");
                    return;
                }
                final String[] labels = new String[phones.size()];
                for (int i = 0; i < phones.size(); i++) {
                    DcmClient.Phone p = phones.get(i);
                    StringBuilder sb = new StringBuilder(p.label());
                    if (p.online) sb.append(" · Connected");
                    if (p.wirelessCarPlay) sb.append(" · CarPlay");
                    if (p.wirelessAndroidAuto) sb.append(" · AA");
                    if (p.mac.equalsIgnoreCase(savedMac)) sb.append(" · Driver ").append(drv);
                    labels[i] = sb.toString();
                }
                new android.app.AlertDialog.Builder(a)
                        .setTitle("Bluetooth Phones (Driver " + drv + ")")
                        .setItems(labels, (d, which) -> {
                            final DcmClient.Phone p = phones.get(which);
                            new android.app.AlertDialog.Builder(a)
                                    .setTitle(p.label())
                                    .setMessage("Connect Bluetooth now or save as Driver " + drv + "'s preferred phone?")
                                    .setPositiveButton("Connect & Save", (d2, w2) -> {
                                        NagService.pulseSetDriverPhoneMac(a, drv, p.mac);
                                        NagService.pulseConnectPhoneAsync(a, p.mac, false,
                                                out -> a.runOnUiThread(() -> toast(out != null ? out.text : "Done")));
                                        if (NagService.isMoveProjection(a)) NagService.pulseFollowProjection(a, p.mac);
                                    })
                                    .setNeutralButton("Connect Only", (d2, w2) -> {
                                        NagService.pulseConnectPhoneAsync(a, p.mac, false,
                                                out -> a.runOnUiThread(() -> toast(out != null ? out.text : "Done")));
                                        if (NagService.isMoveProjection(a)) NagService.pulseFollowProjection(a, p.mac);
                                    })
                                    .setNegativeButton("Cancel", null)
                                    .show();
                        })
                        .setNegativeButton("Close", null)
                        .show();
            }));
        }
    }
}
