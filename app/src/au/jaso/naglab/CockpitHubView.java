package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Beta "Cockpit Hub" UI & Bottom Dock shell for BYD Pulse (opt-in toggle in System -> General).
 *
 * Matches the Cyber-Obsidian Car Hub concept:
 * - Slim Top Bar: BYD PULSE wordmark + Gear pill, Driver switcher pill, live Battery/Temp/Clock,
 *   and a 1-tap "Classic UI" switch button.
 * - Cockpit Hub page: Interactive top-down Sealion 7 schematic on the left + Quick Modes,
 *   Active Automations, and live Now Playing cards on the right.
 * - Floating Bottom Dock: Home (Launcher), Cockpit, Nags, Controls, Trips, System — with custom
 *   vector Canvas icons and cyan active top bar.
 */
final class CockpitHubView {
    static final int TAB_COCKPIT = 109;

    interface Host {
        void openTab(int tab);
        void openHudControls();
        void openAvgSpeedControls();
        void switchToClassicUi();
        void openLauncherHome();
        void openAbout();
    }

    // ---- Cockpit Hub main view (interactive car + 3 right-hand cards) ----
    private final MainActivity a;
    private final Host host;
    private final LinearLayout root;
    private final CockpitCarView carView;
    private final TextView[] driveBtns = new TextView[3]; // 0 Normal, 1 Eco, 2 Sport
    private final TextView regenBtn, hudBtn;
    private final TextView nagsPill, avgSpeedPill;
    private final ImageView mediaArt;
    private final TextView mediaTitle, mediaArtist, mediaPlayBtn;

    CockpitHubView(MainActivity activity, Host host) {
        this.a = activity;
        this.host = host;

        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(a.dp(18), a.dp(10), a.dp(18), a.dp(6));

        // Left (58%): Interactive Car Schematic
        carView = new CockpitCarView(a, new CockpitCarView.Listener() {
            @Override public void onDriverSeatTap() { cycleSeat(true); }
            @Override public void onPassSeatTap() { cycleSeat(false); }
            @Override public void onMirrorsTap() { toggleMirrors(); }
            @Override public void onSunshadeTap() { toggleSunshade(); }
            @Override public void onTailgateTap() { toggleTailgate(); }
        });
        LinearLayout.LayoutParams carLp = new LinearLayout.LayoutParams(0, -1, 1.24f);
        carLp.rightMargin = a.dp(14);
        root.addView(carView, carLp);

        // Right (42%): 3 stacked Cyber-Obsidian cards
        LinearLayout rightCol = new LinearLayout(a);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        // Card 1: QUICK MODES
        LinearLayout qCard = styledCard();
        qCard.addView(sectionHeader(Words.t("pulse_hub_quick_modes")));

        LinearLayout drvRow = new LinearLayout(a);
        drvRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams drp = new LinearLayout.LayoutParams(-1, -2);
        drp.topMargin = a.dp(10);
        TextView drvLbl = a.text(Words.t("pulse_hub_drive_lbl"), 15, BrandConfig.SUB, false);
        drvLbl.setPadding(0, 0, a.dp(10), 0);
        drvRow.addView(drvLbl);

        LinearLayout seg = new LinearLayout(a);
        seg.setBackground(pillBg(BrandConfig.RAISED, BrandConfig.LINE, a.dp(18)));
        seg.setPadding(a.dp(3), a.dp(3), a.dp(3), a.dp(3));
        String[] modeNames = {"Normal", "Eco", "Sport"};
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView b = a.text(modeNames[i], 14, BrandConfig.SUB, true);
            b.setGravity(Gravity.CENTER);
            b.setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8));
            b.setClickable(true);
            b.setOnClickListener(v -> {
                NagService.pulseSetDriveMode(a, mode);
                toast("Drive Mode → " + modeNames[mode]);
                refresh();
            });
            driveBtns[i] = b;
            seg.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        drvRow.addView(seg, new LinearLayout.LayoutParams(0, -2, 1f));
        qCard.addView(drvRow, drp);

        LinearLayout subRow = new LinearLayout(a);
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(-1, -2);
        srp.topMargin = a.dp(10);
        regenBtn = actionTile(Words.f("pulse_ui_regen_fmt", "—"), () -> {
            PulseFeatures.Telemetry t = NagService.pulseTelemetry;
            int next = (t != null && t.regen == 2) ? 1 : 2;
            NagService.pulseSetRegenLive(a, next);
            toast(Words.f("pulse_ui_regen_fmt", next == 2 ? "High" : "Standard"));
            refresh();
        });
        hudBtn = actionTile("HUD: Auto", host::openHudControls);
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(0, -2, 1f);
        rbLp.rightMargin = a.dp(8);
        subRow.addView(regenBtn, rbLp);
        subRow.addView(hudBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        qCard.addView(subRow, srp);
        rightCol.addView(qCard, new LinearLayout.LayoutParams(-1, -2));

        // Card 2: ACTIVE AUTOMATIONS
        LinearLayout aCard = styledCard();
        LinearLayout.LayoutParams acp = new LinearLayout.LayoutParams(-1, -2);
        acp.topMargin = a.dp(12);
        aCard.addView(sectionHeader(Words.t("pulse_hub_active_auto")));

        nagsPill = statusPill(Words.f("pulse_hub_nags_silenced", 0), BrandConfig.GREEN_DEEP, BrandConfig.GREEN, BrandConfig.GREEN,
                () -> host.openTab(MainActivity.TAB_NAGS));
        LinearLayout.LayoutParams npp = new LinearLayout.LayoutParams(-1, -2);
        npp.topMargin = a.dp(10);
        aCard.addView(nagsPill, npp);

        avgSpeedPill = statusPill(Words.f("pulse_hub_avg_speed_armed", "Armed"), BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT_PRIMARY, BrandConfig.ACCENT_TEXT,
                host::openAvgSpeedControls);
        LinearLayout.LayoutParams app = new LinearLayout.LayoutParams(-1, -2);
        app.topMargin = a.dp(8);
        aCard.addView(avgSpeedPill, app);

        TextView startAutoPill = statusPill(Words.t("pulse_hub_start_auto"), BrandConfig.RAISED, BrandConfig.CARD_BORDER, BrandConfig.TEXT,
                () -> host.openTab(MainActivity.TAB_START));
        LinearLayout.LayoutParams sap = new LinearLayout.LayoutParams(-1, -2);
        sap.topMargin = a.dp(8);
        aCard.addView(startAutoPill, sap);
        rightCol.addView(aCard, acp);

        // Card 3: NOW PLAYING
        LinearLayout mCard = styledCard();
        LinearLayout.LayoutParams mcp = new LinearLayout.LayoutParams(-1, 0, 1f);
        mcp.topMargin = a.dp(12);
        mCard.addView(sectionHeader(Words.t("pulse_ui_now_playing")));

        LinearLayout mBody = new LinearLayout(a);
        mBody.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mbp = new LinearLayout.LayoutParams(-1, 0, 1f);
        mbp.topMargin = a.dp(10);

        mediaArt = new ImageView(a);
        mediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mediaArt.setBackground(pillBg(BrandConfig.RAISED, BrandConfig.LINE, a.dp(10)));
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(a.dp(54), a.dp(54));
        artLp.rightMargin = a.dp(12);
        mBody.addView(mediaArt, artLp);

        LinearLayout mTxt = new LinearLayout(a);
        mTxt.setOrientation(LinearLayout.VERTICAL);
        mediaTitle = a.text(Words.t("pulse_ui_nothing_playing"), 16, BrandConfig.TEXT, true);
        mediaTitle.setSingleLine(true);
        mediaTitle.setEllipsize(TextUtils.TruncateAt.END);
        mediaArtist = a.text(Words.t("pulse_ui_media_hint"), 13, BrandConfig.SUB, false);
        mediaArtist.setSingleLine(true);
        mediaArtist.setEllipsize(TextUtils.TruncateAt.END);
        mTxt.addView(mediaTitle);
        mTxt.addView(mediaArtist);
        mBody.addView(mTxt, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView prevBtn = mediaBtn("⏮", false, () -> { MediaWidgetHelper.prev(a); refreshMedia(); });
        mediaPlayBtn = mediaBtn("▶", true, () -> { MediaWidgetHelper.playPause(a); refreshMedia(); });
        TextView nextBtn = mediaBtn("⏭", false, () -> { MediaWidgetHelper.next(a); refreshMedia(); });
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(a.dp(42), a.dp(42));
        btnLp.leftMargin = a.dp(6);
        mBody.addView(prevBtn, btnLp);
        mBody.addView(mediaPlayBtn, btnLp);
        mBody.addView(nextBtn, btnLp);

        mCard.addView(mBody, mbp);
        rightCol.addView(mCard, mcp);

        root.addView(rightCol, new LinearLayout.LayoutParams(0, -1, 1f));
    }

    View view() {
        return root;
    }

    private void cycleSeat(boolean driver) {
        int cur = driver ? NagService.seatDriver : NagService.seatPass;
        int next;
        if (cur == Seats.FAN_LOW) next = Seats.FAN_HIGH;
        else if (cur == Seats.FAN_HIGH) next = Seats.HEAT_LOW;
        else if (cur == Seats.HEAT_LOW) next = Seats.HEAT_HIGH;
        else if (cur == Seats.HEAT_HIGH) next = Seats.OFF;
        else next = Seats.FAN_LOW;
        NagService.pulseSetSeat(a, driver, next);
        toast((driver ? "Driver" : "Passenger") + " seat → " + seatLabel(next));
        refresh();
    }

    private static String seatLabel(int c) {
        if (c == Seats.HEAT_HIGH) return "Heat High";
        if (c == Seats.HEAT_LOW) return "Heat Low";
        if (c == Seats.FAN_HIGH) return "Vent High";
        if (c == Seats.FAN_LOW) return "Vent Low";
        return "Off";
    }

    private void toggleMirrors() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        boolean fold = t == null || t.mirrorsFolded != 1;
        NagService.pulseSetMirrorsFolded(a, fold);
        toast(fold ? "Folding mirrors (Park only)…" : "Unfolding mirrors…");
    }

    private void toggleSunshade() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        int target = (t != null && t.sunshadePct > 10) ? 0 : 100;
        NagService.pulseShadePercent(a, target);
        toast(target == 0 ? "Closing sunshade…" : "Opening sunshade…");
    }

    private void toggleTailgate() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        int code = (t != null && t.tailgateState == 1) ? PulseFeatures.TAILGATE_CLOSE : PulseFeatures.TAILGATE_OPEN;
        NagService.pulseTailgate(a, code);
        toast(code == PulseFeatures.TAILGATE_OPEN ? "Opening tailgate (Park only)…" : "Closing tailgate (Park only)…");
    }

    void refresh() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        carView.update(t, NagService.seatDriver, NagService.seatPass,
                NagService.seatRearLeft, NagService.seatRearRight);

        int dm = t != null ? t.driveMode : -1;
        for (int i = 0; i < 3; i++) {
            boolean act = (dm == i);
            driveBtns[i].setBackground(act ? pillBg(BrandConfig.ACCENT, BrandConfig.ACCENT, a.dp(15)) : null);
            driveBtns[i].setTextColor(act ? BrandConfig.BG : BrandConfig.SUB);
        }

        String regenText = (t != null && t.regen > 0) ? Words.f("pulse_ui_regen_fmt", PulseFeatures.regenLabel(t.regen)) : Words.f("pulse_ui_regen_fmt", "—");
        regenBtn.setText(regenText);

        boolean hudAuto = NagService.isHudAuto(a);
        int hudB = t != null ? t.hudBrightness : -1;
        String hudText = hudAuto
                ? ("HUD: Auto" + (hudB > 0 ? " " + Math.round(hudB * 100f / 11f) + "%" : ""))
                : ("HUD: " + (hudB > 0 ? Math.round(hudB * 100f / 11f) + "%" : "Manual"));
        hudBtn.setText(hudText);

        // Count silenced nags (4 nuisance alerts)
        int silenced = 0;
        String[] coreNags = {Nag.DMS, Nag.LANE, Nag.CHIME, Nag.CPD};
        for (String n : coreNags) {
            if (NagService.state(n) == 0) silenced++;
        }
        nagsPill.setText(Words.f("pulse_hub_nags_silenced", silenced));

        boolean avgOn = NagService.isAvgSpeedEnabled(a);
        if (avgOn) {
            String st = NagService.avgSpeedStatusLine(a);
            avgSpeedPill.setText(Words.f("pulse_hub_avg_speed_armed", st != null && !st.isEmpty() ? st : "Armed"));
        } else {
            avgSpeedPill.setText(Words.t("pulse_hub_avg_speed_off"));
        }

        refreshMedia();
    }

    private void refreshMedia() {
        try {
            MediaWidgetHelper.TrackInfo info = MediaWidgetHelper.read(a);
            if (info != null && info.title != null && !info.title.trim().isEmpty()) {
                mediaTitle.setText(info.title);
                String sub = (info.artist != null && !info.artist.trim().isEmpty())
                        ? info.artist : (info.appName != null ? info.appName : "");
                mediaArtist.setText(sub);
                mediaPlayBtn.setText(info.playing ? "⏸" : "▶");
                if (info.art != null) {
                    mediaArt.setImageBitmap(info.art);
                } else {
                    mediaArt.setImageDrawable(null);
                }
            } else {
                mediaTitle.setText(Words.t("pulse_ui_nothing_playing"));
                mediaArtist.setText(Words.t("pulse_ui_media_hint"));
                mediaPlayBtn.setText("▶");
                mediaArt.setImageDrawable(null);
            }
        } catch (Throwable ignored) {}
    }

    private LinearLayout styledCard() {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(pillBg(BrandConfig.CARD, BrandConfig.LINE, a.dp(16)));
        card.setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14));
        return card;
    }

    private TextView sectionHeader(String title) {
        TextView tv = a.text(title, 12, BrandConfig.SUB, true);
        tv.setLetterSpacing(0.08f);
        return tv;
    }

    private TextView actionTile(String text, Runnable onClick) {
        TextView tv = a.text(text, 14, BrandConfig.TEXT, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(pillBg(BrandConfig.RAISED, BrandConfig.CARD_BORDER, a.dp(12)));
        tv.setPadding(a.dp(10), a.dp(11), a.dp(10), a.dp(11));
        tv.setClickable(true);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private TextView statusPill(String text, int bg, int border, int textCol, Runnable onClick) {
        TextView tv = a.text(text, 14, textCol, true);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setBackground(pillBg(bg, border, a.dp(12)));
        tv.setPadding(a.dp(14), a.dp(11), a.dp(14), a.dp(11));
        tv.setClickable(true);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private TextView mediaBtn(String glyph, boolean primary, Runnable onClick) {
        TextView tv = a.text(glyph, 16, primary ? BrandConfig.BG : BrandConfig.TEXT, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(pillBg(primary ? BrandConfig.ACCENT : BrandConfig.RAISED,
                primary ? BrandConfig.ACCENT : BrandConfig.LINE, a.dp(10)));
        tv.setClickable(true);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private void toast(String msg) {
        Toast.makeText(a, msg, Toast.LENGTH_SHORT).show();
    }

    static GradientDrawable pillBg(int fill, int stroke, int rad) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(rad);
        if (stroke != 0) gd.setStroke(2, stroke);
        return gd;
    }

    // ---- Beta Top Status Bar ----
    static final class TopBar {
        final LinearLayout view;
        final TextView gearPill, driverPill, batPill, tempTxt, clockTxt;

        TopBar(MainActivity a, Host host) {
            view = new LinearLayout(a);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setBackgroundColor(BrandConfig.CARD);
            view.setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(8));

            // Left: pulse wave icon + BYD PULSE + COCKPIT HUB + gear pill
            view.addView(new DockIcon(a, DockIcon.PULSE_WAVE, BrandConfig.ACCENT),
                    new LinearLayout.LayoutParams(a.dp(28), a.dp(28)));

            LinearLayout brandBox = new LinearLayout(a);
            brandBox.setOrientation(LinearLayout.VERTICAL);
            brandBox.setPadding(a.dp(10), 0, a.dp(12), 0);
            brandBox.addView(a.text("BYD PULSE", 17, BrandConfig.TEXT, true));
            TextView sub = a.text("COCKPIT HUB", 10, BrandConfig.ACCENT_TEXT, true);
            sub.setLetterSpacing(0.08f);
            brandBox.addView(sub);
            view.addView(brandBox);

            gearPill = a.text("P", 14, BrandConfig.ACCENT, true);
            gearPill.setGravity(Gravity.CENTER);
            gearPill.setBackground(pillBg(BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, a.dp(8)));
            gearPill.setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4));
            view.addView(gearPill);

            view.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));

            // Right: Battery pill + Temp + Clock + Classic UI button + Driver pill in far-right corner
            batPill = a.text("—%", 14, BrandConfig.GREEN, true);
            batPill.setBackground(pillBg(BrandConfig.CARD, BrandConfig.LINE, a.dp(14)));
            batPill.setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(6));
            batPill.setClickable(true);
            batPill.setOnClickListener(v -> host.openTab(MainActivity.TAB_BATTERY));
            view.addView(batPill);

            tempTxt = a.text("", 14, BrandConfig.SUB, true);
            tempTxt.setPadding(a.dp(12), 0, a.dp(12), 0);
            view.addView(tempTxt);

            clockTxt = a.text("", 15, BrandConfig.TEXT, true);
            clockTxt.setPadding(0, 0, a.dp(12), 0);
            view.addView(clockTxt);

            String ver = "About";
            try {
                String vn = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
                if (vn != null && !vn.isEmpty()) ver = "v" + vn;
            } catch (Throwable ignored) {}
            TextView aboutBtn = a.text(ver, 12, BrandConfig.ACCENT_TEXT, true);
            aboutBtn.setBackground(pillBg(BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT_PRIMARY, a.dp(10)));
            aboutBtn.setPadding(a.dp(10), a.dp(6), a.dp(10), a.dp(6));
            aboutBtn.setClickable(true);
            aboutBtn.setOnClickListener(v -> host.openAbout());
            LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(-2, -2);
            abLp.rightMargin = a.dp(8);
            view.addView(aboutBtn, abLp);

            TextView classicBtn = a.text(Words.t("pulse_hub_classic_ui"), 12, BrandConfig.SUB, true);
            classicBtn.setBackground(pillBg(BrandConfig.RAISED, BrandConfig.LINE, a.dp(10)));
            classicBtn.setPadding(a.dp(10), a.dp(6), a.dp(10), a.dp(6));
            classicBtn.setClickable(true);
            classicBtn.setOnClickListener(v -> host.switchToClassicUi());
            view.addView(classicBtn);

            driverPill = a.text("👤 " + Words.t("pulse_ui_drivers"), 14, BrandConfig.TEXT, true);
            driverPill.setBackground(pillBg(BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, a.dp(10)));
            driverPill.setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(6));
            driverPill.setClickable(true);
            driverPill.setOnClickListener(v -> host.openTab(MainActivity.TAB_START));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(-2, -2);
            dLp.leftMargin = a.dp(10);
            view.addView(driverPill, dLp);
        }

        private static int driverAccentColor(Context c, int driverNum) {
            int rawAmb = Drivers.ambientColour(c, driverNum);
            if (CabinLight.ok(rawAmb)) {
                int argb = CabinLight.argb(rawAmb);
                if (argb != CabinLight.NONE) return argb;
            }
            return DriverKeys.COLOURS[Drivers.colourIndex(c, driverNum)];
        }

        void refresh(Context c) {
            PulseFeatures.Telemetry t = NagService.pulseTelemetry;
            int g = t != null ? t.gear : NagService.pulseGear;
            gearPill.setText(g == 1 ? "P" : g == 2 ? "R" : g == 3 ? "N" : g == 4 ? "D" : "—");

            boolean two = Drivers.two(c);
            int cur = Drivers.current(c);
            String dName = two ? Drivers.name(c, cur) : Words.t("pulse_ui_drivers");
            if (dName == null || dName.trim().isEmpty()) dName = "Driver " + Math.max(1, cur);
            int col = two ? driverAccentColor(c, cur) : BrandConfig.ACCENT;
            driverPill.setText("👤 " + dName);
            driverPill.setTextColor(BrandConfig.TEXT);
            float d = c.getResources().getDisplayMetrics().density;
            driverPill.setBackground(pillBg(BrandConfig.ACCENT_DEEP, col, Math.round(10 * d)));

            Trips.Reading r = NagService.live;
            if (r != null && r.soc >= 0) {
                String km = r.range > 0 ? (" · " + r.range + " km") : "";
                batPill.setText(r.soc + "%" + km);
            } else {
                batPill.setText("—%");
            }

            float ot = (t != null && !Float.isNaN(t.outsideTemp)) ? t.outsideTemp : NagService.outsideTemp;
            tempTxt.setText(Float.isNaN(ot) ? "" : String.format(Locale.US, "%.0f°C", ot));

            String fmt = NagService.isTime24h(c) ? "HH:mm" : "h:mm a";
            clockTxt.setText(new SimpleDateFormat(fmt, Locale.getDefault()).format(new Date()));
        }
    }

    // ---- Floating Bottom Dock (6 items: Home, Cockpit, Nags, Controls, Trips, System) ----
    static final class BottomDock {
        final LinearLayout wrap;
        private final DockIcon[] icons = new DockIcon[6];
        private final TextView[] labels = new TextView[6];
        private final View[] bars = new View[6];

        BottomDock(MainActivity a, Host host) {
            wrap = new LinearLayout(a);
            wrap.setOrientation(LinearLayout.HORIZONTAL);
            wrap.setGravity(Gravity.CENTER);
            wrap.setPadding(a.dp(16), a.dp(4), a.dp(16), a.dp(10));

            LinearLayout pill = new LinearLayout(a);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setBackground(pillBg(BrandConfig.DOCK_BG, BrandConfig.CARD_BORDER, a.dp(20)));
            pill.setPadding(a.dp(10), 0, a.dp(10), a.dp(4));

            int[] kind = {
                    DockIcon.HOME, DockIcon.COCKPIT, DockIcon.NAGS,
                    DockIcon.CONTROLS, DockIcon.TRIPS, DockIcon.SYSTEM
            };
            String[] names = {
                    Words.t("pulse_dock_home"),
                    Words.t("pulse_dock_cockpit"),
                    Words.t("pulse_dock_nags"),
                    Words.t("pulse_dock_controls"),
                    Words.t("pulse_dock_trips"),
                    Words.t("pulse_dock_system")
            };
            Runnable[] actions = {
                    host::openLauncherHome,
                    () -> host.openTab(TAB_COCKPIT),
                    () -> host.openTab(MainActivity.TAB_NAGS),
                    () -> host.openTab(PulseExtensions.TAB_PULSE),
                    () -> host.openTab(MainActivity.TAB_TRIPS),
                    () -> host.openTab(PulseExtensions.TAB_PULSE_SYS)
            };

            for (int i = 0; i < 6; i++) {
                LinearLayout item = new LinearLayout(a);
                item.setOrientation(LinearLayout.VERTICAL);
                item.setGravity(Gravity.CENTER_HORIZONTAL);
                item.setPadding(a.dp(18), 0, a.dp(18), a.dp(4));
                item.setClickable(true);
                final Runnable act = actions[i];
                item.setOnClickListener(v -> act.run());

                View bar = new View(a);
                bar.setBackgroundColor(BrandConfig.ACCENT);
                bar.setVisibility(View.INVISIBLE);
                bars[i] = bar;
                item.addView(bar, new LinearLayout.LayoutParams(a.dp(34), a.dp(3)));

                DockIcon ic = new DockIcon(a, kind[i], BrandConfig.SUB);
                icons[i] = ic;
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(a.dp(24), a.dp(24));
                ilp.topMargin = a.dp(6);
                item.addView(ic, ilp);

                TextView lbl = a.text(names[i], 12, BrandConfig.SUB, false);
                lbl.setPadding(0, a.dp(2), 0, 0);
                labels[i] = lbl;
                item.addView(lbl);

                pill.addView(item, new LinearLayout.LayoutParams(a.dp(102), -2));
            }
            wrap.addView(pill, new LinearLayout.LayoutParams(-2, -2));
        }

        void selectForTab(int tab) {
            int active;
            if (tab == TAB_COCKPIT) active = 1;
            else if (tab == MainActivity.TAB_NAGS) active = 2;
            else if (tab == PulseExtensions.TAB_PULSE || tab == MainActivity.TAB_START) active = 3;
            else if (tab == MainActivity.TAB_TRIPS || tab == MainActivity.TAB_BATTERY) active = 4;
            else if (tab == MainActivity.TAB_HEALTH || tab == PulseExtensions.TAB_PULSE_SYS
                    || tab == PulseExtensions.TAB_PULSE_TILES || tab == PulseExtensions.TAB_PULSE_TELE) active = 5;
            else active = 1;

            for (int i = 0; i < 6; i++) {
                boolean on = (i == active);
                bars[i].setVisibility(on ? View.VISIBLE : View.INVISIBLE);
                icons[i].setColor(on ? BrandConfig.ACCENT : BrandConfig.SUB);
                labels[i].setTextColor(on ? BrandConfig.ACCENT : BrandConfig.SUB);
                labels[i].setTypeface(Typeface.create(on ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            }
        }
    }

    // ---- Crisp Canvas vector icons for Top Bar & Bottom Dock ----
    static final class DockIcon extends View {
        static final int PULSE_WAVE = 0, HOME = 1, COCKPIT = 2, NAGS = 3, CONTROLS = 4, TRIPS = 5, SYSTEM = 6;
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        DockIcon(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        void setColor(int color) {
            if (p.getColor() != color) {
                p.setColor(color);
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float u = Math.min(w, h) / 24f;
            float cx = w * 0.5f, cy = h * 0.5f;
            p.setStrokeWidth(Math.max(2f, 2.0f * u));

            Path path = new Path();
            switch (kind) {
                case PULSE_WAVE:
                    path.moveTo(cx - 10 * u, cy);
                    path.lineTo(cx - 5 * u, cy);
                    path.lineTo(cx - 2 * u, cy - 8 * u);
                    path.lineTo(cx + 2 * u, cy + 8 * u);
                    path.lineTo(cx + 5 * u, cy);
                    path.lineTo(cx + 10 * u, cy);
                    c.drawPath(path, p);
                    break;
                case HOME:
                    path.moveTo(cx - 8 * u, cy - 1 * u);
                    path.lineTo(cx, cy - 9 * u);
                    path.lineTo(cx + 8 * u, cy - 1 * u);
                    path.moveTo(cx - 6 * u, cy - 2 * u);
                    path.lineTo(cx - 6 * u, cy + 8 * u);
                    path.lineTo(cx + 6 * u, cy + 8 * u);
                    path.lineTo(cx + 6 * u, cy - 2 * u);
                    c.drawPath(path, p);
                    break;
                case COCKPIT:
                    c.drawCircle(cx, cy, 8.5f * u, p);
                    c.drawCircle(cx, cy, 2.2f * u, p);
                    c.drawLine(cx - 8 * u, cy, cx - 2.2f * u, cy, p);
                    c.drawLine(cx + 2.2f * u, cy, cx + 8 * u, cy, p);
                    c.drawLine(cx, cy + 2.2f * u, cx, cy + 8.5f * u, p);
                    break;
                case NAGS:
                    path.moveTo(cx, cy - 9 * u);
                    path.lineTo(cx + 7.5f * u, cy - 5.5f * u);
                    path.lineTo(cx + 6.5f * u, cy + 2 * u);
                    path.lineTo(cx, cy + 9 * u);
                    path.lineTo(cx - 6.5f * u, cy + 2 * u);
                    path.lineTo(cx - 7.5f * u, cy - 5.5f * u);
                    path.close();
                    c.drawPath(path, p);
                    c.drawLine(cx - 3 * u, cy, cx - 0.5f * u, cy + 3 * u, p);
                    c.drawLine(cx - 0.5f * u, cy + 3 * u, cx + 4 * u, cy - 2.5f * u, p);
                    break;
                case CONTROLS:
                    c.drawLine(cx - 8 * u, cy - 5 * u, cx + 8 * u, cy - 5 * u, p);
                    c.drawLine(cx - 8 * u, cy, cx + 8 * u, cy, p);
                    c.drawLine(cx - 8 * u, cy + 5 * u, cx + 8 * u, cy + 5 * u, p);
                    c.drawCircle(cx - 3 * u, cy - 5 * u, 2.2f * u, p);
                    c.drawCircle(cx + 3 * u, cy, 2.2f * u, p);
                    c.drawCircle(cx - 1 * u, cy + 5 * u, 2.2f * u, p);
                    break;
                case TRIPS:
                    c.drawCircle(cx - 5 * u, cy - 5 * u, 2.5f * u, p);
                    c.drawCircle(cx + 5 * u, cy + 5 * u, 2.5f * u, p);
                    path.moveTo(cx - 2.5f * u, cy - 5 * u);
                    path.lineTo(cx + 4 * u, cy - 5 * u);
                    path.lineTo(cx - 4 * u, cy + 5 * u);
                    path.lineTo(cx + 2.5f * u, cy + 5 * u);
                    c.drawPath(path, p);
                    break;
                case SYSTEM:
                    c.drawCircle(cx, cy, 4 * u, p);
                    for (int a = 0; a < 360; a += 45) {
                        double rad = Math.toRadians(a);
                        c.drawLine(cx + (float) (Math.cos(rad) * 6.5f * u), cy + (float) (Math.sin(rad) * 6.5f * u),
                                cx + (float) (Math.cos(rad) * 9.5f * u), cy + (float) (Math.sin(rad) * 9.5f * u), p);
                    }
                    break;
            }
        }
    }
}
