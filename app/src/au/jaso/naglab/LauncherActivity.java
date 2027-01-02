package au.jaso.naglab;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Kinex-inspired Split Cockpit Custom Home Launcher for BYD DiLink 5 (1920x1080 landscape).
 *
 * Layout:
 *  - Top Status Bar: BYD PULSE badge, Clock/Date, Drive Mode, Regen, 12V, Outside Temp,
 *    OEM Home shortcut, Default Launcher switcher
 *  - Split Cockpit:
 *      Left  (~54%): Live Battery/Range/Speed/TPMS Telemetry Card + Now Playing Media Card
 *      Right (~46%): Comfort Scenes & Quick Climate/Nags Card + Body Controls (Shade/Windows/Tailgate)
 *  - Bottom App Dock: All Apps Drawer + 6 customizable pinned apps (long-press to change) + BYD Pulse Hub
 */
public class LauncherActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clockFmt12 = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final SimpleDateFormat clockFmt24 = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, d MMM", Locale.getDefault());

    // Top bar
    private TextView brandTv, clockTv, dateTv, pillMode, pillRegen, pill12v, pillOutTemp, pillWeather, driverBtn, petBtn, towBtn;

    // Telemetry card
    private TextView heroSoc, heroRange, heroRangeSub, heroSpeed, heroCabin, heroShade;
    private BatteryViews.Bar heroBar;
    private LinearLayout powerSection, chargeSection, avgSpeedSection;
    private TextView powerValTv, chargeTitleTv, chargeEtaTv, tripStripTv;
    private TextView avgSpeedTitleTv, avgSpeedValTv, avgSpeedMetaTv;
    private PowerMeterView powerMeter;
    private BatteryViews.Bar chargeBar;
    private LiveViews.TyreCar tyreCar;
    private TextView liveMiniVal;
    private List<Trips.Trip> cachedTrips;
    private int cachedTripsVer = -1;

    // Media card
    private ImageView mediaArt;
    private TextView mediaTitle, mediaArtist, mediaApp, mediaPlayBtn;
    private LinearLayout mediaProgTrack;
    private View mediaProgFill, mediaProgRest;
    private FrameLayout radioWidgetHostBox;
    private BydRadioWidgetBridge radioWidgetBridge;

    // Dynamic comfort & seat controls
    private ImageView seatModeChip;
    private IconTile driverSeatBtn, passSeatBtn, extraSeatBtn;
    /** 0 = auto from temp, 1 = forced cool (ventilation), 2 = forced heat. */
    private int seatModeOverride;

    // Dynamic body controls
    private TextView shadePctLbl, alertBannerTv;
    private IconTile shadeDynBtn;
    private final IconTile[] homeTileBtns = new IconTile[HomeTiles.SLOT_COUNT];
    private SeekBar shadeSlider;
    private boolean shadeDragging;
    private long shadeMovingUntil, tgMovingUntil;
    private boolean shadeTargetOpen, winAssumedOpen, tgTargetOpen;
    private boolean shadeHasOptimistic, winHasOptimistic, tgHasOptimistic;
    private long winAskedAt, tgAskedAt;   // when the windows / tailgate button was last tapped

    // Dock & layout
    private LinearLayout dockSlotsRow;
    private int tickCount;
    private boolean portrait;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            NagService.pulseRefreshPower(LauncherActivity.this);
            render();
            if (tickCount++ % 10 == 0) {
                NagService.pulseRefreshTelemetry(LauncherActivity.this);
            }
            ui.postDelayed(this, 500);
        }
    };

    private final Runnable lightsTicker = new Runnable() {
        @Override
        public void run() {
            if (tyreCar != null) {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                boolean lamps = NagService.pulseLampsOn || (t != null && t.lampsOn);
                boolean high = NagService.pulseHighBeamOn || (t != null && t.highBeamOn);
                boolean brk = NagService.pulseBrakeOn || (t != null && t.brakeOn);
                int trn = NagService.pulseTurnSignal;
                int dm = NagService.pulseDoorMask;
                if (t != null) {
                    tyreCar.setCarState(dm, t.windowOpenPct, t.sunshadePct, lamps, NagService.plugged);
                }
                tyreCar.setLights(brk, trn, high);
            }
            ui.postDelayed(this, 200);
        }
    };

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable pillBg(int fill, float radius, int strokeColor, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    private TextView txt(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(betaUi
                ? pillBg(BrandConfig.CARD_ALT, dp(20), BrandConfig.CARD_BORDER, dp(1))
                : pillBg(BrandConfig.CARD, dp(16), BrandConfig.LINE, dp(1)));
        l.setPadding(dp(18), dp(14), dp(18), dp(14));
        return l;
    }

    private boolean betaUi;
    private boolean lightUi;
    private boolean lhdUi;
    private boolean swapSidesUi;
    private String appliedLocale = "";
    private TextView favBtn;
    private FrameLayout rootShell;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MainActivity.applyTheme(this);
        Lang.apply(this);
        NagService.sync(this);
        betaUi = NagService.isBetaUi(this);
        lightUi = BrandConfig.isLight;
        lhdUi = LiveActivity.sideLeft(this);
        swapSidesUi = NagService.launcherSwapSides(this);
        appliedLocale = Words.locale().toLanguageTag();
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        portrait = dm.heightPixels > dm.widthPixels;
        rootShell = new FrameLayout(this);
        rootShell.addView(buildRoot(), new FrameLayout.LayoutParams(-1, -1));
        radioWidgetHostBox = new FrameLayout(this);
        radioWidgetHostBox.setVisibility(View.INVISIBLE);
        radioWidgetHostBox.setAlpha(0f);
        rootShell.addView(radioWidgetHostBox, new FrameLayout.LayoutParams(1, 1));
        setContentView(rootShell);
        radioWidgetBridge = new BydRadioWidgetBridge(this);
        rebuildDock();
    }

    private void syncBetaUiShell() {
        MainActivity.applyTheme(this);
        Lang.apply(this);
        boolean wantBeta = NagService.isBetaUi(this);
        boolean wantLight = BrandConfig.isLight;
        boolean wantLhd = LiveActivity.sideLeft(this);
        boolean wantSwap = NagService.launcherSwapSides(this);
        String wantLocale = Words.locale().toLanguageTag();
        if ((wantBeta == betaUi && wantLight == lightUi && wantLhd == lhdUi
                && wantSwap == swapSidesUi && wantLocale.equals(appliedLocale)) || rootShell == null) return;
        betaUi = wantBeta;
        lightUi = wantLight;
        lhdUi = wantLhd;
        swapSidesUi = wantSwap;
        appliedLocale = wantLocale;
        rootShell.removeAllViews();
        rootShell.addView(buildRoot(), new FrameLayout.LayoutParams(-1, -1));
        if (radioWidgetHostBox != null) {
            rootShell.addView(radioWidgetHostBox, new FrameLayout.LayoutParams(1, 1));
        }
        rebuildDock();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        syncBetaUiShell();
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncBetaUiShell();
        if (PulseModes.activeMode == PulseModes.MODE_VALET) {
            if (ValetOverlay.isRunning()) {
                ValetOverlay.ensureVisible(this);
            } else {
                Intent lock = new Intent(this, ModeScreenActivity.class);
                lock.putExtra(ModeScreenActivity.EXTRA_MODE, PulseModes.MODE_VALET);
                lock.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(lock);
            }
            return;
        }
        LauncherStore.homeGuard.onPulseHomeResumed();
        NagService.pulseVisible = true;
        NagService.pulseStartLightsLoop();
        NagService.pulseRefreshTelemetry(this);
        MediaWidgetHelper.bind(this);
        if (radioWidgetBridge != null) radioWidgetBridge.start(radioWidgetHostBox);
        rebuildDock();
        render();
        ui.removeCallbacks(ticker);
        ui.postDelayed(ticker, 1000);
        ui.removeCallbacks(lightsTicker);
        ui.postDelayed(lightsTicker, 200);
    }

    @Override
    protected void onPause() {
        super.onPause();
        NagService.pulseVisible = false;
        NagService.pulseStopLightsLoop();
        ui.removeCallbacks(ticker);
        ui.removeCallbacks(lightsTicker);
    }

    @Override
    protected void onDestroy() {
        if (radioWidgetBridge != null) radioWidgetBridge.stop();
        MediaWidgetHelper.unbind(this);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // Stay calmly on the home screen when acting as a launcher
        if (!LauncherStore.isDefaultLauncher(this)) {
            super.onBackPressed();
        }
    }

    private View buildRoot() {
        final Paint gridP = betaUi ? new Paint(Paint.ANTI_ALIAS_FLAG) : null;
        if (gridP != null) {
            gridP.setColor(0x1638BDF8);
            gridP.setStrokeWidth(Math.max(1f, dp(1)));
        }
        LinearLayout root = new LinearLayout(this) {
            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                if (gridP != null) {
                    float step = dp(28);
                    int w = getWidth(), h = getHeight();
                    for (float x = step; x < w; x += step) c.drawLine(x, 0, x, h, gridP);
                    for (float y = step; y < h; y += step) c.drawLine(0, y, w, y, gridP);
                }
            }
        };
        if (betaUi) root.setWillNotDraw(false);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BrandConfig.BG);
        root.setPadding(dp(portrait ? 14 : 16), dp(10), dp(portrait ? 14 : 16), dp(10));

        // 1. Top Minimal Status Bar
        root.addView(buildTopBar(), new LinearLayout.LayoutParams(-1, -2));

        // 1b. Transient TPMS Alert / Arrival Trip Summary Pill Banner
        alertBannerTv = txt("", 14, BrandConfig.TEXT, true);
        alertBannerTv.setGravity(Gravity.CENTER);
        alertBannerTv.setPadding(dp(16), dp(7), dp(16), dp(7));
        alertBannerTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams banLp = new LinearLayout.LayoutParams(-1, -2);
        banLp.topMargin = dp(6);
        root.addView(alertBannerTv, banLp);

        // 2. Main Cockpit (Landscape: 2-column split | Portrait: vertical stack)
        if (portrait) {
            LinearLayout stack = new LinearLayout(this);
            stack.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams stackLp = new LinearLayout.LayoutParams(-1, 0, 1f);
            stackLp.topMargin = dp(10);
            stackLp.bottomMargin = dp(10);

            stack.addView(buildTelemetryCard(), new LinearLayout.LayoutParams(-1, 0, 1.15f));

            LinearLayout.LayoutParams mediaLp = new LinearLayout.LayoutParams(-1, -2);
            mediaLp.topMargin = dp(10);
            stack.addView(buildMediaCard(), mediaLp);

            LinearLayout.LayoutParams comfortLp = new LinearLayout.LayoutParams(-1, 0, 1.05f);
            comfortLp.topMargin = dp(10);
            stack.addView(buildComfortCard(), comfortLp);

            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, 0, 1.15f);
            bodyLp.topMargin = dp(10);
            stack.addView(buildBodyCard(), bodyLp);

            root.addView(stack, stackLp);
            // 3. Bottom Customizable App Dock (2-row portrait dock)
            root.addView(buildDockBar(), new LinearLayout.LayoutParams(-1, dp(122)));
        } else {
            LinearLayout split = new LinearLayout(this);
            split.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams splitLp = new LinearLayout.LayoutParams(-1, 0, 1f);
            splitLp.topMargin = dp(10);
            splitLp.bottomMargin = dp(10);

            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams teleLp = new LinearLayout.LayoutParams(-1, 0, 1.35f);
            leftCol.addView(buildTelemetryCard(), teleLp);
            LinearLayout.LayoutParams mediaLp = new LinearLayout.LayoutParams(-1, 0, 0.85f);
            mediaLp.topMargin = dp(10);
            leftCol.addView(buildMediaCard(), mediaLp);

            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams comfortLp = new LinearLayout.LayoutParams(-1, 0, 1.0f);
            rightCol.addView(buildComfortCard(), comfortLp);
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, 0, 1.2f);
            bodyLp.topMargin = dp(10);
            rightCol.addView(buildBodyCard(), bodyLp);

            float leftW = betaUi ? 1.02f : 1.12f;
            float rightW = betaUi ? 0.98f : 0.88f;
            if (swapSidesUi) {
                split.addView(rightCol, new LinearLayout.LayoutParams(0, -1, rightW));
                LinearLayout.LayoutParams secondLp = new LinearLayout.LayoutParams(0, -1, leftW);
                secondLp.leftMargin = dp(12);
                split.addView(leftCol, secondLp);
            } else {
                split.addView(leftCol, new LinearLayout.LayoutParams(0, -1, leftW));
                LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -1, rightW);
                rightLp.leftMargin = dp(12);
                split.addView(rightCol, rightLp);
            }
            root.addView(split, splitLp);

            // 3. Bottom Customizable App Dock
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(-1, dp(betaUi ? 76 : 74));
            if (betaUi) {
                dLp.leftMargin = dp(96);
                dLp.rightMargin = dp(96);
            }
            root.addView(buildDockBar(), dLp);
        }
        return root;
    }

    private View buildTopBar() {
        // Live status pills (Drive Mode pill is interactive: tap to cycle, long-press to pick)
        pillMode = statusPill(Words.f("pulse_ui_mode_fmt", "—"), BrandConfig.ACCENT_TEXT);
        pillMode.setClickable(true);
        pillMode.setOnClickListener(v -> {
            if (!isParkControlReady()) {
                toast(Words.t("pulse_park_mode"));
                return;
            }
            int next = NagService.pulseCycleDriveMode(this);
            toast(Words.f("pulse_ui_mode_fmt", PulseFeatures.driveModeLabel(next)));
            render();
        });
        pillMode.setOnLongClickListener(v -> {
            if (!isParkControlReady()) {
                toast(Words.t("pulse_park_mode"));
                return true;
            }
            showDriveModePicker();
            return true;
        });
        pillRegen = statusPill(Words.f("pulse_ui_regen_fmt", "—"), BrandConfig.TEXT);
        pillRegen.setClickable(true);
        pillRegen.setOnClickListener(v -> {
            int cur = NagService.pulseTelemetry != null ? NagService.pulseTelemetry.regen : -1;
            int next = (cur == 2) ? PulseFeatures.REGEN_STANDARD : PulseFeatures.REGEN_HIGH;
            NagService.setPulseRegenPick(this, next);
            toast(Words.f("pulse_ui_regen_fmt", next == PulseFeatures.REGEN_HIGH ? "High" : "Standard"));
            render();
        });
        pill12v = statusPill("12V: —", BrandConfig.GREEN);
        pillOutTemp = statusPill("—°C", BrandConfig.TEXT);
        pillWeather = statusPill("—°", BrandConfig.ACCENT);
        pillWeather.setOnClickListener(v -> OpenMeteoWeather.showForecastDialog(this));

        // Brand + Clock
        brandTv = txt("BYD PULSE", 14, BrandConfig.ACCENT, true);
        brandTv.setLetterSpacing(0.12f);

        clockTv = txt("12:00 PM", 20, BrandConfig.TEXT, true);
        clockTv.setPadding(dp(portrait ? 12 : 16), 0, dp(8), 0);

        dateTv = txt("Wed, 2 Dec", 14, BrandConfig.SUB, false);

        // Car Modes Hub, Towing Mode, Home-screen Favourite Contacts shortcut, and Driver Profiles
        petBtn = topActionBtn(Words.t("pulse_ui_modes"), BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, () -> {
            if (!isParkControlReady()) {
                toast(Words.t("pulse_ui_modes_park_only"));
                return;
            }
            showModesModal();
        });
        towBtn = topActionBtn(Words.t("pulse_ui_tow"), BrandConfig.RAISED, BrandConfig.SUB, this::onTowTap);
        favBtn = topActionBtn(Words.t("pulse_ui_favs"), BrandConfig.GREEN_DEEP, BrandConfig.GREEN,
                () -> FavContactsSheet.showQuickCall(this));
        favBtn.setOnLongClickListener(v -> {
            FavContactsSheet.showManager(this, this::rebuildDock);
            return true;
        });
        driverBtn = topActionBtn("👤 " + Words.t("pulse_ui_drivers"), BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, this::showDriverModal);

        boolean lhd = LiveActivity.sideLeft(this);
        if (portrait) {
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setBackground(pillBg(BrandConfig.CARD, dp(14), BrandConfig.LINE, dp(1)));
            wrap.setPadding(dp(14), dp(8), dp(14), dp(8));

            LinearLayout row1 = new LinearLayout(this);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            row1.setGravity(Gravity.CENTER_VERTICAL);
            row1.addView(brandTv);
            row1.addView(clockTv);
            row1.addView(dateTv);
            if (lhd) addPill(row1, favBtn);
            row1.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            addPill(row1, petBtn);
            addPill(row1, towBtn);
            if (!lhd) addPill(row1, favBtn);
            addPill(row1, driverBtn);
            wrap.addView(row1, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout row2 = new LinearLayout(this);
            row2.setOrientation(LinearLayout.HORIZONTAL);
            row2.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(-1, -2);
            r2Lp.topMargin = dp(8);
            row2.addView(pillMode);
            addPill(row2, pillRegen);
            addPill(row2, pill12v);
            row2.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            addPill(row2, pillOutTemp);
            addPill(row2, pillWeather);
            wrap.addView(row2, r2Lp);
            return wrap;
        }

        if (betaUi) {
            // Launcher v2 transparent top bar matching pulse_launcher_v2_park.jpg
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(dp(4), dp(2), dp(4), dp(4));

            LauncherDockIcons.GlyphView logo = new LauncherDockIcons.GlyphView(this, LauncherDockIcons.PULSE_WAVE, BrandConfig.ACCENT);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(dp(28), dp(28));
            lLp.rightMargin = dp(10);
            bar.addView(logo, lLp);

            LinearLayout leftMeta = new LinearLayout(this);
            leftMeta.setOrientation(LinearLayout.VERTICAL);
            LinearLayout brandRow = new LinearLayout(this);
            brandRow.setOrientation(LinearLayout.HORIZONTAL);
            brandRow.setGravity(Gravity.CENTER_VERTICAL);
            brandTv.setTextSize(16);
            brandRow.addView(brandTv);
            heroSpeed = txt("P · " + Words.t("pulse_ui_parked"), 12, BrandConfig.GREEN, true);
            heroSpeed.setBackground(pillBg(BrandConfig.GREEN_DEEP, dp(99), BrandConfig.GREEN, dp(1)));
            heroSpeed.setPadding(dp(10), dp(2), dp(10), dp(2));
            LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(-2, -2);
            hsLp.leftMargin = dp(10);
            brandRow.addView(heroSpeed, hsLp);
            leftMeta.addView(brandRow);

            LinearLayout timeRow = new LinearLayout(this);
            timeRow.setOrientation(LinearLayout.HORIZONTAL);
            clockTv.setTextSize(12);
            clockTv.setTextColor(BrandConfig.SUB);
            clockTv.setPadding(0, 0, dp(8), 0);
            dateTv.setTextSize(12);
            dateTv.setTextColor(BrandConfig.SUB);
            dateTv.setPadding(0, 0, 0, 0);
            timeRow.addView(clockTv);
            timeRow.addView(dateTv);
            leftMeta.addView(timeRow);
            bar.addView(leftMeta);

            favBtn.setBackground(pillBg(BrandConfig.GREEN_DEEP, dp(99), BrandConfig.GREEN, dp(1)));
            favBtn.setPadding(dp(14), dp(6), dp(14), dp(6));
            if (lhd) {
                LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-2, -2);
                fLp.leftMargin = dp(16);
                bar.addView(favBtn, fLp);
            }

            bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

            petBtn = null;
            towBtn.setBackground(pillBg(BrandConfig.PILL_BG, dp(99), BrandConfig.CARD_BORDER, dp(1)));
            towBtn.setPadding(dp(14), dp(6), dp(14), dp(6));
            towBtn.setVisibility(NagService.showTowPill(this) || NagService.isTowModeOn(this)
                    ? View.VISIBLE : View.GONE);
            addPill(bar, towBtn);
            addPill(bar, pillMode);
            addPill(bar, pillRegen);
            addPill(bar, pill12v);
            addPill(bar, pillOutTemp);
            addPill(bar, pillWeather);
            if (!lhd) addPill(bar, favBtn);
            driverBtn.setBackground(pillBg(BrandConfig.PILL_BG, dp(99), BrandConfig.CARD_BORDER, dp(1)));
            driverBtn.setPadding(dp(16), dp(6), dp(16), dp(6));
            addPill(bar, driverBtn);
            return bar;
        }

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(pillBg(BrandConfig.CARD, dp(14), BrandConfig.LINE, dp(1)));
        bar.setPadding(dp(16), dp(8), dp(14), dp(8));

        bar.addView(brandTv);
        bar.addView(clockTv);
        bar.addView(dateTv);
        if (lhd) addPill(bar, favBtn);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        addPill(bar, petBtn);
        addPill(bar, towBtn);
        addPill(bar, pillMode);
        addPill(bar, pillRegen);
        addPill(bar, pill12v);
        addPill(bar, pillOutTemp);
        addPill(bar, pillWeather);
        if (!lhd) addPill(bar, favBtn);
        addPill(bar, driverBtn);

        return bar;
    }

    private TextView statusPill(String text, int color) {
        TextView p = txt(text, 13, color, true);
        p.setBackground(pillBg(BrandConfig.RAISED, dp(99), BrandConfig.LINE, dp(1)));
        p.setPadding(dp(11), dp(5), dp(11), dp(5));
        p.setSingleLine(true);
        return p;
    }

    private TextView topActionBtn(String label, int bg, int fg, Runnable onClick) {
        TextView b = txt(label, 13, fg, true);
        b.setBackground(pillBg(bg, dp(10), BrandConfig.LINE, dp(1)));
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setSingleLine(true);
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private void addPill(LinearLayout bar, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(8);
        bar.addView(v, lp);
    }

    private View buildTelemetryCard() {
        LinearLayout c = card();
        c.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);

        // Left column (or top section in portrait): Battery & Range + Power/Charge + Climate & Live tiles
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        if (betaUi && !portrait) {
            // Launcher v2 spacious Telemetry & Wireframe Car card (pulse_launcher_v2_park.jpg)
            heroSoc = txt("—%", 52, BrandConfig.TEXT, true);
            heroSoc.setIncludeFontPadding(false);
            left.addView(heroSoc);

            heroRange = txt("— km", 21, BrandConfig.TEXT, true);
            heroRange.setPadding(0, dp(2), 0, dp(8));
            left.addView(heroRange);

            heroBar = new BatteryViews.Bar(this);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(8));
            barLp.bottomMargin = dp(8);
            left.addView(heroBar, barLp);

            heroRangeSub = txt("Car — km · — kWh/100km", 13, BrandConfig.SUB, false);
            heroRangeSub.setSingleLine(true);
            heroRangeSub.setEllipsize(TextUtils.TruncateAt.END);
            left.addView(heroRangeSub, new LinearLayout.LayoutParams(-1, -2));
        } else {
            LinearLayout hdrRow = new LinearLayout(this);
            hdrRow.setOrientation(LinearLayout.HORIZONTAL);
            hdrRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView batLbl = txt(Words.t("pulse_ui_bat_range"), 11, BrandConfig.SUB, true);
            batLbl.setLetterSpacing(0.1f);
            heroSpeed = txt(Words.t("pulse_ui_parked"), 14, BrandConfig.ACCENT, true);
            heroSpeed.setGravity(Gravity.END);
            hdrRow.addView(batLbl, new LinearLayout.LayoutParams(0, -2, 1f));
            hdrRow.addView(heroSpeed, new LinearLayout.LayoutParams(-2, -2));
            left.addView(hdrRow, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout socRow = new LinearLayout(this);
            socRow.setGravity(Gravity.BOTTOM);
            socRow.setPadding(0, dp(2), 0, 0);
            heroSoc = txt("—%", 42, BrandConfig.TEXT, true);
            heroSoc.setIncludeFontPadding(false);
            socRow.addView(heroSoc);
            heroRange = txt("— km", 19, BrandConfig.ACCENT_TEXT, true);
            heroRange.setPadding(dp(10), 0, 0, dp(6));
            socRow.addView(heroRange);
            left.addView(socRow, new LinearLayout.LayoutParams(-1, -2));

            heroRangeSub = txt("Car — km · — kWh/100km", 12, BrandConfig.SUB, false);
            heroRangeSub.setSingleLine(true);
            heroRangeSub.setEllipsize(TextUtils.TruncateAt.END);
            heroRangeSub.setPadding(0, dp(2), 0, 0);
            left.addView(heroRangeSub, new LinearLayout.LayoutParams(-1, -2));

            heroBar = new BatteryViews.Bar(this);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(8));
            barLp.topMargin = dp(6);
            left.addView(heroBar, barLp);
        }

        // Live Regen (Green) / Power Usage (Red) bidirectional meter (hidden while charging)
        powerSection = new LinearLayout(this);
        powerSection.setOrientation(LinearLayout.VERTICAL);
        LinearLayout pwrHdr = new LinearLayout(this);
        pwrHdr.setOrientation(LinearLayout.HORIZONTAL);
        pwrHdr.setGravity(Gravity.CENTER_VERTICAL);
        pwrHdr.setPadding(0, dp(10), 0, dp(4));
        TextView regenLbl = txt(Words.t("pulse_ui_regen_lbl"), 10, BrandConfig.GREEN, true);
        regenLbl.setLetterSpacing(0.08f);
        powerValTv = txt("0 kW", 12, BrandConfig.SUB, true);
        powerValTv.setGravity(Gravity.CENTER);
        TextView useLbl = txt(Words.t("pulse_ui_power_lbl"), 10, 0xFFEF4444, true);
        useLbl.setLetterSpacing(0.08f);
        useLbl.setGravity(Gravity.END);
        pwrHdr.addView(regenLbl, new LinearLayout.LayoutParams(0, -2, 1f));
        pwrHdr.addView(powerValTv, new LinearLayout.LayoutParams(0, -2, 1.2f));
        pwrHdr.addView(useLbl, new LinearLayout.LayoutParams(0, -2, 1f));
        powerSection.addView(pwrHdr, new LinearLayout.LayoutParams(-1, -2));

        powerMeter = new PowerMeterView();
        powerSection.addView(powerMeter, new LinearLayout.LayoutParams(-1, dp(10)));
        left.addView(powerSection, new LinearLayout.LayoutParams(-1, -2));

        // Live Charging Banner (replaces Power/Regen meter when plugged in)
        chargeSection = new LinearLayout(this);
        chargeSection.setOrientation(LinearLayout.VERTICAL);
        chargeSection.setBackground(pillBg(BrandConfig.GREEN_DEEP, dp(12), BrandConfig.GREEN, dp(1)));
        chargeSection.setPadding(dp(10), dp(7), dp(10), dp(7));
        chargeSection.setVisibility(View.GONE);
        chargeSection.setClickable(true);
        chargeSection.setOnClickListener(v -> showChargingMonitorDialog());
        LinearLayout chTop = new LinearLayout(this);
        chTop.setOrientation(LinearLayout.HORIZONTAL);
        chTop.setGravity(Gravity.CENTER_VERTICAL);
        chargeTitleTv = txt(Words.t("pulse_ui_charging"), 12, BrandConfig.GREEN, true);
        chargeEtaTv = txt("", 11, BrandConfig.TEXT, true);
        chargeEtaTv.setGravity(Gravity.END);
        chTop.addView(chargeTitleTv, new LinearLayout.LayoutParams(0, -2, 1.2f));
        chTop.addView(chargeEtaTv, new LinearLayout.LayoutParams(0, -2, 1f));
        chargeSection.addView(chTop, new LinearLayout.LayoutParams(-1, -2));
        chargeBar = new BatteryViews.Bar(this);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(-1, dp(7));
        cbLp.topMargin = dp(5);
        chargeSection.addView(chargeBar, cbLp);
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(-1, -2);
        csLp.topMargin = dp(8);
        left.addView(chargeSection, csLp);

        // Live Average Speed Zone Banner (auto-shown while inside an NSW Average Speed Zone or Demo)
        avgSpeedSection = new LinearLayout(this);
        avgSpeedSection.setOrientation(LinearLayout.VERTICAL);
        avgSpeedSection.setBackground(pillBg(BrandConfig.GREEN_DEEP, dp(12), BrandConfig.GREEN, dp(1)));
        avgSpeedSection.setPadding(dp(10), dp(7), dp(10), dp(7));
        avgSpeedSection.setVisibility(View.GONE);
        avgSpeedSection.setClickable(true);
        avgSpeedSection.setOnClickListener(v -> {
            NagService.pulseDismissAvgSpeed(this);
            renderPowerMeter();
        });
        LinearLayout asTop = new LinearLayout(this);
        asTop.setOrientation(LinearLayout.HORIZONTAL);
        asTop.setGravity(Gravity.CENTER_VERTICAL);
        avgSpeedTitleTv = txt("AVG SPEED ZONE", 11, BrandConfig.ACCENT, true);
        avgSpeedTitleTv.setSingleLine(true);
        avgSpeedTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        avgSpeedValTv = txt("— km/h", 15, BrandConfig.GREEN, true);
        avgSpeedValTv.setGravity(Gravity.END);
        asTop.addView(avgSpeedTitleTv, new LinearLayout.LayoutParams(0, -2, 1.3f));
        asTop.addView(avgSpeedValTv, new LinearLayout.LayoutParams(0, -2, 1f));
        avgSpeedSection.addView(asTop, new LinearLayout.LayoutParams(-1, -2));
        avgSpeedMetaTv = txt("", 11, BrandConfig.SUB, false);
        avgSpeedMetaTv.setSingleLine(true);
        avgSpeedMetaTv.setEllipsize(TextUtils.TruncateAt.END);
        avgSpeedSection.addView(avgSpeedMetaTv, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(-1, -2);
        asLp.topMargin = dp(8);
        left.addView(avgSpeedSection, asLp);

        // Compact Current Trip strip (shown while a trip is in progress)
        tripStripTv = txt("", 12, BrandConfig.ACCENT_TEXT, true);
        tripStripTv.setSingleLine(true);
        tripStripTv.setEllipsize(TextUtils.TruncateAt.END);
        tripStripTv.setPadding(0, dp(6), 0, 0);
        tripStripTv.setVisibility(View.GONE);
        left.addView(tripStripTv, new LinearLayout.LayoutParams(-1, -2));

        if (!portrait) {
            left.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        }

        if (betaUi && !portrait) {
            // Single sleek climate status pill (matches pulse_launcher_v2_park.jpg)
            LinearLayout climPill = new LinearLayout(this);
            climPill.setOrientation(LinearLayout.HORIZONTAL);
            climPill.setGravity(Gravity.CENTER_VERTICAL);
            climPill.setBackground(pillBg(BrandConfig.PILL_BG, dp(99), BrandConfig.CARD_BORDER, dp(1)));
            climPill.setPadding(dp(14), dp(8), dp(14), dp(8));
            climPill.setClickable(true);
            climPill.setOnClickListener(v -> showQuickClimateDialog());
            heroCabin = txt("— / —", 13, BrandConfig.TEXT, true);
            heroCabin.setSingleLine(true);
            TextView sep = txt(" · ", 13, BrandConfig.SUB, false);
            heroShade = txt("PM2.5 —", 13, BrandConfig.SUB, false);
            heroShade.setSingleLine(true);
            heroShade.setEllipsize(TextUtils.TruncateAt.END);
            climPill.addView(heroCabin);
            climPill.addView(sep);
            climPill.addView(heroShade);
            LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(-2, -2);
            cpLp.topMargin = dp(10);
            left.addView(climPill, cpLp);
            liveMiniVal = null;
        } else {
            // Bottom mini-tiles: Climate Set + Live Monitor shortcut
            LinearLayout miniRow = new LinearLayout(this);
            miniRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams miniLp = new LinearLayout.LayoutParams(-1, -2);
            miniLp.topMargin = dp(8);

            LinearLayout climTile = new LinearLayout(this);
            climTile.setOrientation(LinearLayout.VERTICAL);
            climTile.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
            climTile.setPadding(dp(11), dp(8), dp(11), dp(8));
            climTile.setClickable(true);
            climTile.setOnClickListener(v -> showQuickClimateDialog());
            TextView climLbl = txt(Words.t("pulse_ui_climate_pad"), 10, BrandConfig.SUB, true);
            climLbl.setLetterSpacing(0.08f);
            heroCabin = txt("— / —", 14, BrandConfig.TEXT, true);
            heroCabin.setSingleLine(true);
            heroCabin.setEllipsize(TextUtils.TruncateAt.END);
            heroShade = txt("PM2.5 —", 11, BrandConfig.SUB, false);
            heroShade.setSingleLine(true);
            heroShade.setEllipsize(TextUtils.TruncateAt.END);
            climTile.addView(climLbl);
            climTile.addView(heroCabin);
            climTile.addView(heroShade);
            miniRow.addView(climTile, new LinearLayout.LayoutParams(0, -1, 1f));

            LinearLayout liveTile = new LinearLayout(this);
            liveTile.setOrientation(LinearLayout.VERTICAL);
            liveTile.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
            liveTile.setPadding(dp(11), dp(8), dp(11), dp(8));
            liveTile.setClickable(true);
            liveTile.setOnClickListener(v -> startActivity(new Intent(this, LiveActivity.class)));
            TextView liveLbl = txt(Words.t("pulse_ui_live_monitor"), 10, BrandConfig.SUB, true);
            liveLbl.setLetterSpacing(0.08f);
            liveMiniVal = txt("0 kW", 14, BrandConfig.TEXT, true);
            liveMiniVal.setSingleLine(true);
            TextView liveSub = txt(Words.t("pulse_ui_open_dials"), 11, BrandConfig.SUB, false);
            liveSub.setSingleLine(true);
            liveTile.addView(liveLbl);
            liveTile.addView(liveMiniVal);
            liveTile.addView(liveSub);
            LinearLayout.LayoutParams liveTileLp = new LinearLayout.LayoutParams(0, -1, 1f);
            liveTileLp.leftMargin = dp(8);
            miniRow.addView(liveTile, liveTileLp);

            left.addView(miniRow, miniLp);
        }

        // Right column (or bottom section in portrait): Live top-down car & 4-wheel TPMS
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER_HORIZONTAL);

        if (!betaUi || portrait) {
            TextView tpLbl = txt(Words.t("pulse_ui_vehicle_tyres"), 11, BrandConfig.SUB, true);
            tpLbl.setLetterSpacing(0.1f);
            tpLbl.setGravity(Gravity.CENTER);
            right.addView(tpLbl, new LinearLayout.LayoutParams(-1, -2));
        }

        tyreCar = new LiveViews.TyreCar(this);
        tyreCar.setClickable(true);
        tyreCar.setOnClickListener(v -> startActivity(new Intent(this, LiveActivity.class)));
        if (portrait) {
            right.addView(tyreCar, new LinearLayout.LayoutParams(-1, dp(180)));
        } else {
            right.addView(tyreCar, new LinearLayout.LayoutParams(-1, 0, 1f));
        }

        if (!betaUi || portrait) {
            TextView tapHint = txt("Tap car for Live Gauges", 11, BrandConfig.SUB, false);
            tapHint.setGravity(Gravity.CENTER);
            right.addView(tapHint, new LinearLayout.LayoutParams(-1, -2));
        }

        if (portrait) {
            c.addView(left, new LinearLayout.LayoutParams(-1, -2));
            View div = new View(this);
            div.setBackgroundColor(BrandConfig.LINE);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(-1, dp(1));
            dLp.topMargin = dp(10);
            dLp.bottomMargin = dp(8);
            c.addView(div, dLp);
            c.addView(right, new LinearLayout.LayoutParams(-1, -2));
        } else if (betaUi) {
            c.addView(left, new LinearLayout.LayoutParams(0, -1, 0.92f));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, -1, 1.08f);
            rLp.leftMargin = dp(8);
            c.addView(right, rLp);
        } else {
            c.addView(left, new LinearLayout.LayoutParams(0, -1, 1.05f));
            View div = new View(this);
            div.setBackgroundColor(BrandConfig.LINE);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(1), -1);
            dLp.leftMargin = dp(14);
            dLp.rightMargin = dp(14);
            c.addView(div, dLp);
            c.addView(right, new LinearLayout.LayoutParams(0, -1, 0.95f));
        }
        return c;
    }

    private View buildMediaCard() {
        LinearLayout c = card();
        if (betaUi && !portrait) {
            c.setOrientation(LinearLayout.VERTICAL);
            TextView npHdr = txt("NOW PLAYING", 11, BrandConfig.SUB, true);
            npHdr.setLetterSpacing(0.1f);
            npHdr.setPadding(0, 0, 0, dp(8));
            c.addView(npHdr);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            mediaArt = new ImageView(this);
            mediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
            mediaArt.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
            mediaArt.setClipToOutline(true);
            mediaArt.setClickable(true);
            mediaArt.setOnClickListener(v -> MediaWidgetHelper.openActiveApp(this));
            row.addView(mediaArt, new LinearLayout.LayoutParams(dp(88), dp(88)));

            LinearLayout meta = new LinearLayout(this);
            meta.setOrientation(LinearLayout.VERTICAL);
            meta.setPadding(dp(14), 0, dp(10), 0);
            meta.setClickable(true);
            meta.setOnClickListener(v -> MediaWidgetHelper.openActiveApp(this));
            mediaTitle = txt("Nothing playing", 18, BrandConfig.TEXT, true);
            mediaTitle.setSingleLine(true);
            mediaTitle.setEllipsize(TextUtils.TruncateAt.END);
            mediaArtist = txt("Start Spotify, YouTube Music, BT Audio or Radio", 13, BrandConfig.SUB, false);
            mediaArtist.setSingleLine(true);
            mediaArtist.setEllipsize(TextUtils.TruncateAt.END);
            mediaApp = txt("Android Auto", 11, BrandConfig.SUB, true);
            mediaApp.setBackground(pillBg(BrandConfig.PILL_BG, dp(8), BrandConfig.CARD_BORDER, dp(1)));
            mediaApp.setPadding(dp(8), dp(2), dp(8), dp(2));
            mediaApp.setClickable(true);
            mediaApp.setOnClickListener(v -> showAudioSourcePicker());
            meta.addView(mediaTitle);
            meta.addView(mediaArtist);
            LinearLayout.LayoutParams appLp = new LinearLayout.LayoutParams(-2, -2);
            appLp.topMargin = dp(4);
            meta.addView(mediaApp, appLp);
            row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

            LinearLayout ctrls = new LinearLayout(this);
            ctrls.setOrientation(LinearLayout.HORIZONTAL);
            ctrls.setGravity(Gravity.CENTER_VERTICAL);
            ctrls.addView(mediaBtn("⏮", BrandConfig.PILL_BG, BrandConfig.TEXT, () -> {
                MediaWidgetHelper.prev(this);
                ui.postDelayed(this::renderMedia, 300);
            }));
            mediaPlayBtn = mediaBtn("▶", BrandConfig.ACCENT, BrandConfig.BG, () -> {
                MediaWidgetHelper.playPause(this);
                ui.postDelayed(this::renderMedia, 300);
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(52), dp(52));
            pLp.leftMargin = dp(8);
            ctrls.addView(mediaPlayBtn, pLp);
            TextView nextB = mediaBtn("⏭", BrandConfig.PILL_BG, BrandConfig.TEXT, () -> {
                MediaWidgetHelper.next(this);
                ui.postDelayed(this::renderMedia, 300);
            });
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(dp(46), dp(46));
            nLp.leftMargin = dp(8);
            ctrls.addView(nextB, nLp);
            row.addView(ctrls, new LinearLayout.LayoutParams(-2, -2));

            c.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));

            // Thin playback progress bar (driven by MediaWidgetHelper.progressFraction(), hidden when unknown)
            mediaProgTrack = new LinearLayout(this);
            mediaProgTrack.setOrientation(LinearLayout.HORIZONTAL);
            mediaProgTrack.setBackground(pillBg(BrandConfig.PILL_BG, dp(2), 0, 0));
            mediaProgFill = new View(this);
            mediaProgFill.setBackground(pillBg(BrandConfig.ACCENT, dp(2), 0, 0));
            mediaProgRest = new View(this);
            mediaProgTrack.addView(mediaProgFill, new LinearLayout.LayoutParams(0, -1, 0f));
            mediaProgTrack.addView(mediaProgRest, new LinearLayout.LayoutParams(0, -1, 1f));
            mediaProgTrack.setVisibility(View.GONE);
            LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(-1, dp(3));
            progLp.topMargin = dp(8);
            c.addView(mediaProgTrack, progLp);
            return c;
        }
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);

        mediaArt = new ImageView(this);
        mediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mediaArt.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        mediaArt.setClipToOutline(true);
        mediaArt.setClickable(true);
        mediaArt.setOnClickListener(v -> MediaWidgetHelper.openActiveApp(this));
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(84), dp(84));
        c.addView(mediaArt, artLp);

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(dp(14), 0, dp(10), 0);
        meta.setClickable(true);
        meta.setOnClickListener(v -> MediaWidgetHelper.openActiveApp(this));
        mediaApp = txt(Words.t("pulse_ui_now_playing"), 11, BrandConfig.ACCENT_TEXT, true);
        mediaApp.setLetterSpacing(0.08f);
        mediaApp.setClickable(true);
        mediaApp.setOnClickListener(v -> showAudioSourcePicker());
        mediaTitle = txt(Words.t("pulse_ui_nothing_playing"), 18, BrandConfig.TEXT, true);
        mediaTitle.setSingleLine(true);
        mediaTitle.setEllipsize(TextUtils.TruncateAt.END);
        mediaArtist = txt(Words.t("pulse_ui_media_hint"), 14, BrandConfig.SUB, false);
        mediaArtist.setSingleLine(true);
        mediaArtist.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(mediaApp);
        meta.addView(mediaTitle);
        meta.addView(mediaArtist);
        c.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

        // Transport buttons
        LinearLayout ctrls = new LinearLayout(this);
        ctrls.setOrientation(LinearLayout.HORIZONTAL);
        ctrls.setGravity(Gravity.CENTER_VERTICAL);
        ctrls.addView(mediaBtn("⏮", BrandConfig.RAISED, BrandConfig.TEXT, () -> {
            MediaWidgetHelper.prev(this);
            ui.postDelayed(this::renderMedia, 300);
        }));
        mediaPlayBtn = mediaBtn("▶", BrandConfig.ACCENT, BrandConfig.BG, () -> {
            MediaWidgetHelper.playPause(this);
            ui.postDelayed(this::renderMedia, 300);
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(54), dp(54));
        pLp.leftMargin = dp(8);
        ctrls.addView(mediaPlayBtn, pLp);
        TextView nextB = mediaBtn("⏭", BrandConfig.RAISED, BrandConfig.TEXT, () -> {
            MediaWidgetHelper.next(this);
            ui.postDelayed(this::renderMedia, 300);
        });
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        nLp.leftMargin = dp(8);
        ctrls.addView(nextB, nLp);
        c.addView(ctrls, new LinearLayout.LayoutParams(-2, -2));
        return c;
    }

    private TextView mediaBtn(String sym, int bg, int fg, Runnable onClick) {
        TextView b = txt(sym, 18, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pillBg(bg, dp(27), 0, 0));
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return b;
    }

    private View buildComfortCard() {
        LinearLayout c = card();
        LinearLayout hdrRow = new LinearLayout(this);
        hdrRow.setOrientation(LinearLayout.HORIZONTAL);
        hdrRow.setGravity(Gravity.CENTER_VERTICAL);
        hdrRow.setPadding(0, 0, 0, dp(8));
        TextView hdr = txt(betaUi ? Words.t("pulse_ui_comfort_seats") : Words.t("pulse_ui_comfort_dyn_seats"), 11, BrandConfig.SUB, true);
        hdr.setLetterSpacing(0.1f);
        hdrRow.addView(hdr, new LinearLayout.LayoutParams(0, -2, 1f));

        seatModeChip = new ImageView(this);
        seatModeChip.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        seatModeChip.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10), BrandConfig.ACCENT_PRIMARY, dp(1)));
        seatModeChip.setPadding(dp(8), dp(5), dp(8), dp(5));
        seatModeChip.setClickable(true);
        seatModeChip.setFocusable(true);
        seatModeChip.setOnClickListener(v -> {
            // Cycle Auto -> Cool -> Heat -> Auto (or flip current mode)
            boolean curHeat = isSeatHeatMode();
            seatModeOverride = curHeat ? 1 : 2;
            renderDynamicControls();
            toast(curHeat ? "Switched to Seat Ventilation" : "Switched to Seat Heating");
        });
        hdrRow.addView(seatModeChip, new LinearLayout.LayoutParams(dp(34), dp(30)));
        c.addView(hdrRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout scenes = new LinearLayout(this);
        if (betaUi) {
            scenes.setOrientation(LinearLayout.HORIZONTAL);
            TextView wBtn = betaScenePill(Words.t("pulse_ui_winter_warmup"), BrandConfig.ORANGE_DEEP, BrandConfig.WARN, () -> {
                NagService.pulseScene(this, "winter");
                toast(Words.t("pulse_ui_winter_warmup"));
            });
            TextView sBtn = betaScenePill(Words.t("pulse_ui_summer_cool"), BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, () -> {
                NagService.pulseScene(this, "summer");
                toast(Words.t("pulse_ui_summer_cool"));
            });
            TextView oBtn = betaScenePill(Words.t("pulse_ui_all_off"), BrandConfig.PILL_BG, BrandConfig.CARD_BORDER, () -> {
                NagService.pulseScene(this, "comfort_off");
                NagService.seatDriver = Seats.OFF;
                NagService.seatPass = Seats.OFF;
                NagService.wheelHeat = Seats.WHEEL_OFF;
                renderDynamicControls();
                toast(Words.t("pulse_ui_all_off"));
            });
            scenes.addView(wBtn, new LinearLayout.LayoutParams(0, dp(42), 1f));
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            sLp.leftMargin = dp(8);
            scenes.addView(sBtn, sLp);
            LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            oLp.leftMargin = dp(8);
            scenes.addView(oBtn, oLp);
            c.addView(scenes, new LinearLayout.LayoutParams(-1, -2));
        } else {
            addIconTile(scenes, R.drawable.ic_heat, Words.t("pulse_ui_warm_up"), BrandConfig.WARN, true,
                    Words.t("pulse_ui_winter_warmup"), () -> {
                        NagService.pulseScene(this, "winter");
                        toast(Words.t("pulse_ui_winter_warmup"));
                    }, false);
            addIconTile(scenes, R.drawable.ic_cool, Words.t("pulse_ui_cool_down"), BrandConfig.ACCENT, true,
                    Words.t("pulse_ui_summer_cool"), () -> {
                        NagService.pulseScene(this, "summer");
                        toast(Words.t("pulse_ui_summer_cool"));
                    }, true);
            addIconTile(scenes, R.drawable.ic_power, Words.t("pulse_ui_all_off"), BrandConfig.ACCENT, false,
                    Words.t("pulse_ui_all_off"), () -> {
                        NagService.pulseScene(this, "comfort_off");
                        NagService.seatDriver = Seats.OFF;
                        NagService.seatPass = Seats.OFF;
                        NagService.wheelHeat = Seats.WHEEL_OFF;
                        renderDynamicControls();
                        toast(Words.t("pulse_ui_all_off"));
                    }, true);
            c.addView(scenes, new LinearLayout.LayoutParams(-1, 0, 1f));
        }

        LinearLayout seatRow = new LinearLayout(this);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        qLp.topMargin = dp(8);
        // Auto LHD vs RHD layout (follows car region / Live driver-side setting):
        //   RHD (AU/UK): Passenger on left, Wheel Heat center, Driver on right
        //   LHD (EU/US): Driver on left, Wheel Heat center, Passenger on right
        boolean lhd = LiveActivity.sideLeft(this);
        passSeatBtn = new IconTile(R.drawable.ic_seat_vent, Words.t("pulse_ui_passenger"), Words.t("pulse_ui_passenger"), () -> cycleSeat(false));
        extraSeatBtn = new IconTile(R.drawable.ic_steering, Words.t("pulse_ui_wheel_heat"), Words.t("pulse_ui_wheel_heat"), this::onExtraSeatTap);
        extraSeatBtn.setVisibility(View.GONE);
        driverSeatBtn = new IconTile(R.drawable.ic_seat_vent, Words.t("pulse_ui_driver"), Words.t("pulse_ui_driver"), () -> cycleSeat(true));
        IconTile leftTile = lhd ? driverSeatBtn : passSeatBtn;
        IconTile rightTile = lhd ? passSeatBtn : driverSeatBtn;
        leftTile.setMirrored(true);
        seatRow.addView(leftTile, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, -1, 1f);
        eLp.leftMargin = dp(8);
        seatRow.addView(extraSeatBtn, eLp);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, -1, 1f);
        dLp.leftMargin = dp(8);
        seatRow.addView(rightTile, dLp);
        c.addView(seatRow, qLp);
        return c;
    }

    private boolean isSeatHeatMode() {
        if (seatModeOverride == 1) return false;
        if (seatModeOverride == 2) return true;
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        float out = (t != null && !Float.isNaN(t.outsideTemp)) ? t.outsideTemp : NagService.outsideTemp;
        if (Float.isNaN(out)) return false;   // default warm/ventilation when temp unknown
        return out < NagService.seatHeatBelow(this);
    }

    private void cycleSeat(boolean driver) {
        boolean heat = isSeatHeatMode();
        int cur = driver ? NagService.seatDriver : NagService.seatPass;
        int next;
        if (heat) {
            next = (cur == Seats.HEAT_LOW) ? Seats.HEAT_HIGH
                    : (cur == Seats.HEAT_HIGH) ? Seats.OFF : Seats.HEAT_LOW;
        } else {
            next = (cur == Seats.FAN_LOW) ? Seats.FAN_HIGH
                    : (cur == Seats.FAN_HIGH) ? Seats.OFF : Seats.FAN_LOW;
        }
        NagService.pulseSetSeat(this, driver, next);
        renderDynamicControls();
        toast((driver ? "Driver " : "Passenger ") + Seats.WORDS[next]);
    }

    private void onExtraSeatTap() {
        int cur = NagService.wheelHeat;
        int next = (cur == Seats.WHEEL_LOW) ? Seats.WHEEL_HIGH
                : (cur == Seats.WHEEL_HIGH || cur == Seats.WHEEL_MED) ? Seats.WHEEL_OFF : Seats.WHEEL_LOW;
        NagService.pulseSetWheel(this, next);
        renderDynamicControls();
        toast("Wheel Heat: " + Seats.WHEEL_WORDS[next]);
    }

    private TextView betaScenePill(String label, int bg, int stroke, Runnable onTap) {
        TextView b = txt(label, 14, BrandConfig.TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setBackground(pillBg(bg, dp(99), stroke, dp(1)));
        b.setClickable(true);
        b.setOnClickListener(v -> onTap.run());
        return b;
    }

    private View buildBodyCard() {
        LinearLayout c = card();
        TextView hdr = txt(betaUi ? Words.t("pulse_ui_body_park") : Words.t("pulse_ui_body_dyn"), 11, BrandConfig.SUB, true);
        hdr.setLetterSpacing(0.1f);
        hdr.setPadding(0, 0, 0, dp(6));
        c.addView(hdr);

        // Sunshade row: a 0–100% slider across the card.
        LinearLayout shRow = new LinearLayout(this);
        shRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout sliderBox = new LinearLayout(this);
        sliderBox.setOrientation(LinearLayout.HORIZONTAL);
        sliderBox.setGravity(Gravity.CENTER_VERTICAL);
        if (!betaUi) {
            sliderBox.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
            sliderBox.setPadding(dp(12), 0, dp(10), 0);
        } else {
            sliderBox.setPadding(dp(2), dp(2), dp(2), dp(2));
        }

        shadePctLbl = txt(Words.f("pulse_ui_shade_fmt", 0), 13, BrandConfig.TEXT, true);
        shadePctLbl.setMinWidth(dp(74));
        sliderBox.addView(shadePctLbl);

        shadeSlider = new SeekBar(this);
        shadeSlider.setMax(20); // 0..20 => 0%..100% in 5% steps
        shadeSlider.getProgressDrawable().setTint(BrandConfig.ACCENT);
        shadeSlider.getThumb().setTint(BrandConfig.ACCENT);
        shadeSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    shadePctLbl.setText(Words.f("pulse_ui_shade_fmt", progress * 5));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                shadeDragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                shadeDragging = false;
                int pct = bar.getProgress() * 5;
                NagService.pulseShadePercent(LauncherActivity.this, pct);
                shadeMovingUntil = SystemClock.elapsedRealtime() + 8000;
                shadeTargetOpen = pct >= 25;
                shadeHasOptimistic = true;
                shadePctLbl.setText(Words.f("pulse_ui_shade_fmt", pct));
                renderDynamicControls();
                toast(Words.f("pulse_ui_shade_fmt", pct));
            }
        });
        sliderBox.addView(shadeSlider, new LinearLayout.LayoutParams(0, -2, 1f));
        shRow.addView(sliderBox, new LinearLayout.LayoutParams(-1, -1, 1f));
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(-1, betaUi ? dp(36) : 0, betaUi ? 0f : 0.55f);
        c.addView(shRow, shLp);

        // Sunshade (tall left tile in Classic; full-width 2x3 grid in Beta UI matching pulse_launcher_v2_park.jpg)
        LinearLayout bodyRow = new LinearLayout(this);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-1, 0, 1.45f);
        bLp.topMargin = dp(8);
        if (!betaUi) {
            shadeDynBtn = new IconTile(R.drawable.ic_sunshade_closed, Words.t("pulse_ui_sunshade"), Words.t("pulse_ui_sunshade"), this::onShadeDynTap);
            shadeDynBtn.setIconSize(42);
            bodyRow.addView(shadeDynBtn, new LinearLayout.LayoutParams(0, -1, 1f));
        } else {
            shadeDynBtn = null;
        }

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(0, -1, betaUi ? 1f : 3f);
        if (!betaUi) gridLp.leftMargin = dp(6);

        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 3; col++) {
                final int slot = r * 3 + col;
                IconTile tile = new IconTile(R.drawable.ic_window_closed, "", "", () -> onHomeTileTap(slot));
                tile.setIconSize(betaUi ? 22 : 26);
                if (betaUi) tile.setHorizontal(true);
                tile.setOnLongClickListener(v -> onHomeTileHold(slot));
                homeTileBtns[slot] = tile;
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (col > 0) tlp.leftMargin = dp(betaUi ? 8 : 6);
                row.addView(tile, tlp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, 0, 1f);
            if (r > 0) rlp.topMargin = dp(betaUi ? 8 : 6);
            grid.addView(row, rlp);
        }
        bodyRow.addView(grid, gridLp);
        c.addView(bodyRow, bLp);
        return c;
    }

    private void onHomeTileTap(int slot) {
        boolean parkOk = isParkControlReady();
        String id = LauncherStore.getHomeTile(this, slot, !parkOk);
        executeHomeTile(id, parkOk);
    }

    private boolean onHomeTileHold(int slot) {
        boolean parkOk = isParkControlReady();
        String holdId = LauncherStore.getHomeTileHold(this, slot, !parkOk);
        if (HomeTiles.NONE.equals(holdId)) return false;
        if (HomeTiles.WINDOWS_FULL.equals(holdId)) {
            if (!parkOk) {
                toast("Available in Park only");
                return true;
            }
            onWinDynHold();
            return true;
        }
        executeHomeTile(holdId, parkOk);
        return true;
    }

    private void executeHomeTile(String id, boolean parkOk) {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        // Double-check Park-only safety invariant at runtime
        if (!parkOk && !HomeTiles.isAllowedWhileDriving(id)) {
            toast("Available in Park only");
            return;
        }
        if (HomeTiles.isDirectCall(id)) {
            FavContacts.Contact c = FavContactsSheet.findContact(this, HomeTiles.directCallNumber(id));
            if (c != null) FavContactsSheet.dial(this, c);
            return;
        }
        switch (id) {
            case HomeTiles.WINDOWS:
                onWinDynTap();
                return;
            case HomeTiles.MIRRORS:
                onMirrorDynTap();
                return;
            case HomeTiles.TAILGATE:
                onTgDynTap();
                return;
            case HomeTiles.CAR_WASH: {
                Intent i = new Intent(this, ModeScreenActivity.class);
                i.putExtra(ModeScreenActivity.EXTRA_MODE, PulseModes.MODE_CAR_WASH);
                startActivity(i);
                return;
            }
            case HomeTiles.PET_MODE: {
                Intent i = new Intent(this, PetModeActivity.class);
                startActivity(i);
                return;
            }
            case HomeTiles.VALET_MODE: {
                Intent i = new Intent(this, ModeScreenActivity.class);
                i.putExtra(ModeScreenActivity.EXTRA_MODE, PulseModes.MODE_VALET);
                startActivity(i);
                return;
            }
            case HomeTiles.SCREEN_CLEAN: {
                Intent i = new Intent(this, ModeScreenActivity.class);
                i.putExtra(ModeScreenActivity.EXTRA_MODE, PulseModes.MODE_SCREEN_CLEAN);
                startActivity(i);
                return;
            }
            case HomeTiles.ADAPTIVE: {
                boolean curOn = t != null && t.adaptiveLights == 1;
                boolean next = !curOn;
                NagService.pulseSetAdaptiveLights(this, next);
                if (t != null) t.adaptiveLights = next ? 1 : 0;
                toast("Adaptive Lights → " + (next ? "ON" : "OFF"));
                renderDynamicControls();
                return;
            }
            case HomeTiles.REAR_DEF: {
                boolean cur = t != null && t.defrostRear == 1;
                boolean next = !cur;
                NagService.pulseSetDefrostRear(this, next);
                if (t != null) t.defrostRear = next ? 1 : 0;
                toast("Rear & Mirror Defrost → " + (next ? "ON" : "OFF"));
                renderDynamicControls();
                return;
            }
            case HomeTiles.HILL_CTRL: {
                boolean curOn = t != null && t.hillControl == 1;
                boolean next = !curOn;
                NagService.pulseSetHillControl(this, next);
                if (t != null) t.hillControl = next ? 1 : 0;
                toast("Hill Control → " + (next ? "ON" : "OFF"));
                renderDynamicControls();
                return;
            }
            case HomeTiles.FRONT_DEF: {
                boolean cur = t != null && t.defrostFront == 1;
                boolean next = !cur;
                NagService.pulseSetDefrostFront(this, next);
                if (t != null) t.defrostFront = next ? 1 : 0;
                toast("Front Defrost → " + (next ? "ON" : "OFF"));
                renderDynamicControls();
                return;
            }
            case HomeTiles.RECIRC: {
                boolean cur = t != null && t.acCycleMode == 1;
                boolean next = !cur;
                NagService.pulseSetAcCycle(this, next);
                if (t != null) t.acCycleMode = next ? 1 : 0;
                toast(next ? "Air: Recirculate" : "Air: Fresh");
                renderDynamicControls();
                return;
            }
            case HomeTiles.AC_POWER: {
                boolean cur = t != null && t.acOn == 1;
                boolean next = !cur;
                NagService.pulseToggleAc(this, next);
                if (t != null) t.acOn = next ? 1 : 0;
                toast("A/C → " + (next ? "ON" : "OFF"));
                renderDynamicControls();
                return;
            }
            case HomeTiles.NIGHT_DIM: {
                int nowPct = NagService.pulseScreenBrightnessPct(this);
                int target = NagService.cabinSmart.toggleManualNightDim(nowPct);
                NagService.pulseSetScreenBrightness(this, target);
                toast(NagService.cabinSmart.isManualNightDim() ? "Night Dim → 5%" : ("Brightness → " + target + "%"));
                renderDynamicControls();
                return;
            }
            case HomeTiles.WHEEL_HEAT:
                onExtraSeatTap();
                return;
            case HomeTiles.CABIN_REFRESH:
                NagService.pulseToggleCabinRefresh(this);
                renderDynamicControls();
                return;
            case HomeTiles.FAV_CONTACTS:
                FavContactsSheet.showQuickCall(this);
                return;
            case HomeTiles.LIVE_DASH:
                startActivity(new Intent(this, LiveActivity.class));
                return;
            default:
                break;
        }
    }

    private void onMirrorDynTap() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (!isParkControlReady()) {
            boolean cur = t != null && t.defrostRear == 1;
            boolean next = !cur;
            NagService.pulseSetDefrostRear(this, next);
            if (t != null) t.defrostRear = next ? 1 : 0;
            renderDynamicControls();
            toast("Rear & Mirror Defrost → " + (next ? "ON" : "OFF"));
            return;
        }
        boolean folded = t != null && t.mirrorsFolded == 1;
        boolean next = !folded;
        NagService.pulseSetMirrorsFolded(this, next);
        if (t != null) t.mirrorsFolded = next ? 1 : 0;
        renderDynamicControls();
        toast(next ? "Folding mirrors" : "Unfolding mirrors");
    }

    private boolean isShadeOpen() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null && t.sunshadePct >= 0 && !shadeHasOptimistic) return t.sunshadePct >= 25;
        if (shadeHasOptimistic) return shadeTargetOpen;
        return t != null && t.sunshadePct >= 25;
    }

    private void onShadeDynTap() {
        long now = SystemClock.elapsedRealtime();
        if (now < shadeMovingUntil) {
            NagService.pulseShade(this, PulseFeatures.SHADE_STOP);
            shadeMovingUntil = 0;
            renderDynamicControls();
            toast("Stopped sunshade");
            return;
        }
        boolean open = isShadeOpen();
        if (open) {
            NagService.pulseShade(this, PulseFeatures.SHADE_CLOSE);
            shadeTargetOpen = false;
            toast("Closing sunshade");
        } else {
            NagService.pulseShade(this, PulseFeatures.SHADE_OPEN);
            shadeTargetOpen = true;
            toast("Opening sunshade");
        }
        shadeHasOptimistic = true;
        shadeMovingUntil = now + 10000;
        renderDynamicControls();
    }

    private boolean isWinOpen() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null && t.windowOpenPct >= 0 && !winHasOptimistic) return t.windowOpenPct > 0;
        if (winHasOptimistic) return winAssumedOpen;
        return t != null && t.windowOpenPct > 0;
    }

    private boolean isParkControlReady() {
        int gear = NagService.pulseGear;
        if (gear < 0 && NagService.pulseTelemetry != null) gear = NagService.pulseTelemetry.gear;
        float speed = NagService.live != null ? NagService.live.speed : Float.NaN;
        return PulseFeatures.parkControlsEnabled(gear, speed);
    }

    private void applyTopPillVisibility() {
        boolean wxOn = NagService.weatherEnabled(this)
                && NagService.showPill(this, NagService.KEY_PILL_WEATHER, true);
        if (pillWeather != null) {
            pillWeather.setVisibility(wxOn ? View.VISIBLE : View.GONE);
            if (wxOn) {
                OpenMeteoWeather.Snapshot snap = OpenMeteoWeather.cached(this);
                pillWeather.setText(OpenMeteoWeather.pillText(snap));
                OpenMeteoWeather.refreshIfStale(this, this::applyTopPillVisibility);
            }
        }
        if (towBtn != null) {
            towBtn.setVisibility(NagService.showTowPill(this) || NagService.isTowModeOn(this)
                    ? View.VISIBLE : View.GONE);
        }
        if (pillMode != null) {
            pillMode.setVisibility(NagService.showPill(this, NagService.KEY_PILL_MODE, true)
                    ? View.VISIBLE : View.GONE);
        }
        if (pillRegen != null) {
            pillRegen.setVisibility(NagService.showPill(this, NagService.KEY_PILL_REGEN, true)
                    ? View.VISIBLE : View.GONE);
        }
        if (pill12v != null) {
            pill12v.setVisibility(NagService.showPill(this, NagService.KEY_PILL_12V, true)
                    ? View.VISIBLE : View.GONE);
        }
        if (pillOutTemp != null) {
            pillOutTemp.setVisibility(NagService.showPill(this, NagService.KEY_PILL_OUT_TEMP, true)
                    ? View.VISIBLE : View.GONE);
        }
        if (favBtn != null) {
            favBtn.setVisibility(NagService.showPill(this, NagService.KEY_PILL_FAVS, true)
                    ? View.VISIBLE : View.GONE);
        }
    }

    private void onTowTap() {
        boolean currentlyOn = NagService.rackOn(this);
        if (currentlyOn) {
            NagService.setRack(this, false);
            render();
            return;
        }
        if (!isParkControlReady()) {
            toast(Words.t("pulse_ui_modes_park_only"));
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(12), dp(22), dp(6));
        TextView info = txt(Words.t("rack_note"), 14, BrandConfig.TEXT, false);
        info.setPadding(0, 0, 0, dp(12));
        box.addView(info);
        final android.widget.CheckBox quietChk = new android.widget.CheckBox(this);
        quietChk.setText(Words.t("rack_quiet"));
        quietChk.setTextColor(BrandConfig.SUB);
        quietChk.setChecked(NagService.rackPart(this, RackMode.KEY_QUIET));
        box.addView(quietChk);
        final android.widget.CheckBox rctChk = new android.widget.CheckBox(this);
        rctChk.setText(Words.t("rack_rct"));
        rctChk.setTextColor(BrandConfig.SUB);
        rctChk.setChecked(NagService.rackPart(this, RackMode.KEY_RCT));
        box.addView(rctChk);
        final android.widget.CheckBox onceChk = new android.widget.CheckBox(this);
        onceChk.setText(Words.t("rack_once"));
        onceChk.setTextColor(BrandConfig.SUB);
        onceChk.setChecked(NagService.rackPart(this, RackMode.KEY_ONCE));
        box.addView(onceChk);
        new android.app.AlertDialog.Builder(this)
                .setTitle(Words.t("rack_title"))
                .setView(box)
                .setPositiveButton(Words.t("pulse_ln_turn_on"), (d, w) -> {
                    NagService.setRackPart(this, RackMode.KEY_QUIET, quietChk.isChecked());
                    NagService.setRackPart(this, RackMode.KEY_RCT, rctChk.isChecked());
                    NagService.setRackPart(this, RackMode.KEY_ONCE, onceChk.isChecked());
                    NagService.setRack(this, true);
                    render();
                })
                .setNegativeButton(Words.t("pulse_common_cancel"), null)
                .show();
    }

    private void onWinDynTap() {
        if (!isParkControlReady()) {
            // While driving, slot 2 controls Adaptive Lights (Auto High Beam)
            boolean curOn = NagService.pulseTelemetry != null && NagService.pulseTelemetry.adaptiveLights == 1;
            boolean next = !curOn;
            NagService.pulseSetAdaptiveLights(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.adaptiveLights = next ? 1 : 0;
            toast("Adaptive Lights → " + (next ? "ON" : "OFF"));
            renderDynamicControls();
            return;
        }
        boolean open = isWinOpen();
        if (open) {
            NagService.pulseWindows(this, 0);
            winAssumedOpen = false;
            toast("Closing all 4 windows");
        } else {
            NagService.pulseWindows(this, 10);
            winAssumedOpen = true;
            toast("Venting all 4 windows (10%)");
        }
        winHasOptimistic = true;
        winAskedAt = SystemClock.elapsedRealtime();
        renderDynamicControls();
    }

    private void onWinDynHold() {
        if (!isParkControlReady()) {
            onWinDynTap();
            return;
        }
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        int curPct = (t != null && t.windowOpenPct >= 0 && !winHasOptimistic)
                ? t.windowOpenPct : (winAssumedOpen ? 10 : 0);
        int target = PulseFeatures.windowHoldTargetPct(curPct);
        NagService.pulseWindows(this, target);
        winAssumedOpen = target > 0;
        winHasOptimistic = true;
        winAskedAt = SystemClock.elapsedRealtime();
        toast(target > 0 ? "Opening all 4 windows (100%)" : "Closing all 4 windows");
        renderDynamicControls();
    }

    private boolean isTgOpen() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null && t.tailgateState >= 0 && !tgHasOptimistic) return t.tailgateState == 1;
        if (tgHasOptimistic) return tgTargetOpen;
        return t != null && t.tailgateState == 1;
    }

    private void onTgDynTap() {
        if (!isParkControlReady()) {
            // While driving, slot 3 controls Hill Descent Control (HDC)
            boolean curOn = NagService.pulseTelemetry != null && NagService.pulseTelemetry.hillControl == 1;
            boolean next = !curOn;
            NagService.pulseSetHillControl(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.hillControl = next ? 1 : 0;
            toast("Hill Control → " + (next ? "ON" : "OFF"));
            renderDynamicControls();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now < tgMovingUntil) {
            NagService.pulseTailgate(this, PulseFeatures.TAILGATE_STOP);
            tgMovingUntil = 0;
            renderDynamicControls();
            toast("Stopped tailgate");
            return;
        }
        boolean open = isTgOpen();
        if (open) {
            NagService.pulseTailgate(this, PulseFeatures.TAILGATE_CLOSE);
            tgTargetOpen = false;
            toast("Closing tailgate");
        } else {
            NagService.pulseTailgate(this, PulseFeatures.TAILGATE_OPEN);
            tgTargetOpen = true;
            toast("Opening tailgate");
        }
        tgHasOptimistic = true;
        tgAskedAt = now;
        tgMovingUntil = now + 8000;
        renderDynamicControls();
    }

    private void addIconTile(LinearLayout row, int iconRes, String label, int accent, boolean active,
                             String desc, Runnable onClick, boolean margin) {
        IconTile b = new IconTile(iconRes, label, desc, onClick);
        b.set(iconRes, 0, 0, 0, accent, active, desc);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        if (margin) lp.leftMargin = dp(8);
        row.addView(b, lp);
    }

    /** An icon-first launcher button: the icon carries the control, dots carry the level, the
     *  corner arrow carries the next action (open / close), and a short label names the button. */
    private final class IconTile extends LinearLayout {
        private final ImageView icon;
        private final ImageView badge;
        private final Pips pips;
        private final TextView caption;
        private final FrameLayout iconBox;
        private int iconDp = 36;

        IconTile(int iconRes, String label, String desc, Runnable onClick) {
            super(LauncherActivity.this);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(dp(2), dp(2), dp(2), dp(1));
            setClickable(true);
            setFocusable(true);
            setOnClickListener(v -> onClick.run());

            iconBox = new FrameLayout(LauncherActivity.this);
            icon = new ImageView(LauncherActivity.this);
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iconBox.addView(icon, new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));

            badge = new ImageView(LauncherActivity.this);
            badge.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            badge.setVisibility(View.GONE);
            FrameLayout.LayoutParams badgeLp =
                    new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.END | Gravity.BOTTOM);
            badgeLp.rightMargin = dp(1);
            iconBox.addView(badge, badgeLp);
            addView(iconBox, new LinearLayout.LayoutParams(-1, 0, 1f));

            pips = new Pips();
            addView(pips, new LinearLayout.LayoutParams(-1, dp(7)));

            caption = txt(label, 12, BrandConfig.SUB, true);
            caption.setGravity(Gravity.CENTER);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setIncludeFontPadding(false);
            caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(caption, new LinearLayout.LayoutParams(-1, -2));

            set(iconRes, 0, 0, 0, BrandConfig.ACCENT, false, desc);
        }

        /** Use a bigger icon in the taller body card; the badge stays attached to its corner. */
        void setIconSize(int sizeDp) {
            iconDp = sizeDp;
            icon.setLayoutParams(new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
        }

        void setHorizontal(boolean horiz) {
            if (!horiz) return;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(10), dp(6), dp(10), dp(6));
            iconBox.setLayoutParams(new LinearLayout.LayoutParams(dp(iconDp + 6), dp(iconDp + 6)));
            pips.setVisibility(View.GONE);
            caption.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            caption.setTextSize(13);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            clp.leftMargin = dp(8);
            caption.setLayoutParams(clp);
        }

        /** Mirror just the icon (not the badge/pips), for the passenger-side seat. */
        void setMirrored(boolean mirrored) {
            icon.setScaleX(mirrored ? -1f : 1f);
        }

        void set(int iconRes, int badgeRes, int level, int maxLevel,
                 int accent, boolean active, String desc) {
            icon.setImageResource(iconRes);
            icon.setColorFilter(active ? accent : BrandConfig.TEXT);
            if (badgeRes == 0) {
                badge.setVisibility(View.GONE);
            } else {
                badge.setImageResource(badgeRes);
                badge.setColorFilter(active ? accent : BrandConfig.TEXT);
                badge.setVisibility(View.VISIBLE);
            }
            pips.set(level, maxLevel, active ? accent : BrandConfig.DIM);
            caption.setTextColor(active ? accent : BrandConfig.SUB);
            int idleBg = betaUi ? BrandConfig.CARD_ALT : BrandConfig.RAISED;
            int idleStroke = betaUi ? BrandConfig.CARD_BORDER : BrandConfig.LINE;
            setBackground(pillBg(active ? BrandConfig.ACCENT_DEEP : idleBg, dp(betaUi ? 14 : 12),
                    active ? accent : idleStroke, dp(1)));
            setContentDescription(desc);
            setTooltipText(desc);
        }

        void setCaption(String text) {
            caption.setText(text);
        }

        void setDimmed(boolean dimmed) {
            setAlpha(dimmed ? 0.38f : 1f);
            if (dimmed) {
                icon.setColorFilter(BrandConfig.DIM);
                badge.setColorFilter(BrandConfig.DIM);
                caption.setTextColor(BrandConfig.DIM);
                setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
            }
        }
    }

    /** The 1-2-3 level strip under seat and wheel icons (lit dots show the current setting). */
    private final class Pips extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lit, count, color = BrandConfig.DIM;

        Pips() {
            super(LauncherActivity.this);
            paint.setStyle(Paint.Style.FILL);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void set(int lit, int count, int color) {
            this.count = Math.max(0, count);
            this.lit = Math.max(0, Math.min(lit, this.count));
            this.color = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (count <= 0) return;
            float r = dp(2.4f);
            float gap = dp(5f);
            float total = count * 2 * r + (count - 1) * gap;
            float x = (getWidth() - total) / 2f + r;
            float y = getHeight() / 2f;
            for (int i = 0; i < count; i++) {
                paint.setColor(i < lit ? color : BrandConfig.DIM);
                c.drawCircle(x, y, r, paint);
                x += 2 * r + gap;
            }
        }
    }

    private View buildDockBar() {
        View drawerBtn;
        if (betaUi) {
            // Vertical icon + label, borderless inside the glass dock capsule (pulse_launcher_v2_park.jpg)
            LinearLayout db = new LinearLayout(this);
            db.setOrientation(LinearLayout.VERTICAL);
            db.setGravity(Gravity.CENTER);
            db.setMinimumWidth(dp(74));
            db.setPadding(dp(10), dp(4), dp(10), dp(4));
            LauncherDockIcons.GlyphView g = new LauncherDockIcons.GlyphView(this, LauncherDockIcons.APPS, 0xFF94A3B8);
            db.addView(g, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView lbl = txt(portrait ? Words.t("pulse_ui_all_apps") : Words.t("pulse_ui_apps"), 11, 0xFF94A3B8, false);
            lbl.setPadding(0, dp(4), 0, 0);
            db.addView(lbl);
            db.setClickable(true);
            db.setOnClickListener(v -> openAppDrawer(-1));
            drawerBtn = db;
        } else {
            TextView db = txt(portrait ? "⊞  " + Words.t("pulse_ui_all_apps") : "⊞  " + Words.t("pulse_ui_apps"), 15, BrandConfig.ACCENT, true);
            db.setGravity(Gravity.CENTER);
            db.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(12), BrandConfig.ACCENT_PRIMARY, dp(1)));
            db.setPadding(dp(18), 0, dp(18), 0);
            db.setClickable(true);
            db.setOnClickListener(v -> openAppDrawer(-1));
            drawerBtn = db;
        }

        dockSlotsRow = new LinearLayout(this);
        dockSlotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dockSlotsRow.setGravity(Gravity.CENTER_VERTICAL);

        View pulseBtn;
        if (betaUi) {
            // Vertical icon + label with glowing deep-cyan highlight tile (pulse_launcher_v2_park.jpg)
            LinearLayout pb = new LinearLayout(this);
            pb.setOrientation(LinearLayout.VERTICAL);
            pb.setGravity(Gravity.CENTER);
            pb.setMinimumWidth(dp(86));
            pb.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(12), BrandConfig.ACCENT, dp(1)));
            pb.setPadding(dp(12), dp(4), dp(12), dp(4));
            LauncherDockIcons.GlyphView g = new LauncherDockIcons.GlyphView(this, LauncherDockIcons.PULSE_WAVE, BrandConfig.ACCENT);
            pb.addView(g, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView lbl = txt("Pulse Hub", 11, BrandConfig.ACCENT_TEXT, true);
            lbl.setPadding(0, dp(4), 0, 0);
            pb.addView(lbl);
            pb.setClickable(true);
            pb.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_OPEN_HUB, true)));
            pulseBtn = pb;
        } else {
            TextView pb = txt("⚡ Pulse Hub", 15, BrandConfig.BG, true);
            pb.setGravity(Gravity.CENTER);
            pb.setBackground(pillBg(BrandConfig.ACCENT, dp(12), 0, 0));
            pb.setPadding(dp(18), 0, dp(18), 0);
            pb.setClickable(true);
            pb.setOnClickListener(v -> {
                Intent i = new Intent(this, MainActivity.class)
                        .putExtra(MainActivity.EXTRA_OPEN_HUB, true);
                startActivity(i);
            });
            pulseBtn = pb;
        }

        if (portrait) {
            LinearLayout dock = new LinearLayout(this);
            dock.setOrientation(LinearLayout.VERTICAL);
            dock.setBackground(betaUi
                    ? pillBg(BrandConfig.DOCK_BG, dp(20), BrandConfig.CARD_BORDER, dp(1))
                    : pillBg(BrandConfig.CARD, dp(16), BrandConfig.LINE, dp(1)));
            dock.setPadding(dp(10), dp(8), dp(10), dp(8));

            dock.addView(dockSlotsRow, new LinearLayout.LayoutParams(-1, 0, 1f));

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(-1, dp(42));
            actLp.topMargin = dp(6);
            actions.addView(drawerBtn, new LinearLayout.LayoutParams(0, -1, 1f));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, -1, 1f);
            pLp.leftMargin = dp(8);
            actions.addView(pulseBtn, pLp);
            dock.addView(actions, actLp);
            return dock;
        }

        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setBackground(betaUi
                ? pillBg(BrandConfig.DOCK_BG, dp(20), BrandConfig.CARD_BORDER, dp(1))
                : pillBg(BrandConfig.CARD, dp(16), BrandConfig.LINE, dp(1)));
        dock.setPadding(dp(12), dp(6), dp(12), dp(6));

        dock.addView(drawerBtn, new LinearLayout.LayoutParams(-2, -1));
        LinearLayout.LayoutParams slotsLp = new LinearLayout.LayoutParams(0, -1, 1f);
        slotsLp.leftMargin = dp(10);
        slotsLp.rightMargin = dp(10);
        dock.addView(dockSlotsRow, slotsLp);
        dock.addView(pulseBtn, new LinearLayout.LayoutParams(-2, -1));
        return dock;
    }

    private void rebuildDock() {
        if (dockSlotsRow == null) return;
        dockSlotsRow.removeAllViews();
        List<String> pkgs = LauncherStore.getDockPackages(this);
        for (int i = 0; i < LauncherStore.DOCK_SLOTS; i++) {
            final int slotIdx = i;
            final String pkg = pkgs.get(i);
            LauncherStore.AppEntry entry = LauncherStore.findByPkg(this, pkg);

            LinearLayout slot = new LinearLayout(this);
            slot.setOrientation((portrait || betaUi) ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            slot.setGravity(Gravity.CENTER);
            if (betaUi) {
                // Borderless vertical icon + label inside the floating glass dock capsule
                slot.setBackground(null);
                slot.setPadding(dp(4), dp(4), dp(4), dp(4));
            } else {
                slot.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
                slot.setPadding(dp(portrait ? 4 : 10), dp(4), dp(portrait ? 4 : 10), dp(4));
            }
            slot.setClickable(true);

            if (entry != null) {
                int vecKind = (betaUi || entry.icon == null)
                        ? LauncherDockIcons.match(entry.pkg, entry.label) : LauncherDockIcons.NONE;
                if (vecKind != LauncherDockIcons.NONE) {
                    int gSz = dp(24);
                    boolean isFav = LauncherStore.VIRTUAL_FAV_CONTACTS.equals(entry.pkg)
                            || entry.pkg.startsWith(LauncherStore.VIRTUAL_FAV_CALL_PREFIX);
                    int gCol = isFav ? BrandConfig.GREEN : 0xFF94A3B8;
                    slot.addView(new LauncherDockIcons.GlyphView(this, vecKind, gCol),
                            new LinearLayout.LayoutParams(gSz, gSz));
                } else if (entry.icon != null) {
                    ImageView iv = new ImageView(this);
                    iv.setImageDrawable(entry.icon);
                    int sz = dp(betaUi ? 26 : (portrait ? 28 : 30));
                    slot.addView(iv, new LinearLayout.LayoutParams(sz, sz));
                }
                TextView lbl = txt(entry.label, (portrait || betaUi) ? 11 : 13, betaUi ? 0xFF94A3B8 : BrandConfig.TEXT, !betaUi);
                lbl.setSingleLine(true);
                lbl.setEllipsize(TextUtils.TruncateAt.END);
                if (portrait || betaUi) {
                    lbl.setGravity(Gravity.CENTER);
                    lbl.setPadding(0, dp(4), 0, 0);
                } else {
                    lbl.setPadding(dp(8), 0, 0, 0);
                }
                slot.addView(lbl);
                slot.setOnClickListener(v -> LauncherStore.launchApp(this, entry.pkg));
            } else {
                TextView plus = txt(portrait ? Words.t("pulse_ui_pin") : Words.t("pulse_ui_pin_app"), portrait ? 11 : 13, BrandConfig.SUB, false);
                slot.addView(plus);
                slot.setOnClickListener(v -> openAppDrawer(slotIdx));
            }
            slot.setOnLongClickListener(v -> {
                openAppDrawer(slotIdx);
                return true;
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i > 0) lp.leftMargin = dp(portrait ? 6 : 8);
            dockSlotsRow.addView(slot, lp);
        }
    }

    /** Full-screen smooth App Drawer. When pinSlot >= 0, tapping an app pins it to that dock slot. */
    private void openAppDrawer(final int pinSlot) {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(BrandConfig.BG);
        wrap.setPadding(dp(24), dp(18), dp(24), dp(18));

        // Header + Search + Close
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        String title = pinSlot >= 0 ? ("Pick App for Dock Slot #" + (pinSlot + 1)) : "All Apps (long-press to pin)";
        top.addView(txt(title, 20, BrandConfig.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));

        final EditText search = new EditText(this);
        search.setHint(Words.t("pulse_ln_search_apps"));
        search.setHintTextColor(BrandConfig.SUB);
        search.setTextColor(BrandConfig.TEXT);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setBackground(pillBg(BrandConfig.RAISED, dp(10), BrandConfig.LINE, dp(1)));
        search.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(portrait ? 190 : 260), -2);
        sLp.rightMargin = dp(12);
        top.addView(search, sLp);

        TextView closeBtn = topActionBtn("Close", BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss);
        top.addView(closeBtn);
        wrap.addView(top, new LinearLayout.LayoutParams(-1, -2));

        final GridLayout grid = new GridLayout(this);
        grid.setColumnCount(portrait ? 4 : 6);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(grid, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        svLp.topMargin = dp(16);
        wrap.addView(sv, svLp);

        final List<LauncherStore.AppEntry> all = LauncherStore.getApps(this, false);
        final Runnable populate = new Runnable() {
            @Override
            public void run() {
                String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
                grid.removeAllViews();
                for (final LauncherStore.AppEntry app : all) {
                    if (!q.isEmpty() && !app.label.toLowerCase(Locale.ROOT).contains(q)) continue;
                    LinearLayout item = new LinearLayout(LauncherActivity.this);
                    item.setOrientation(LinearLayout.VERTICAL);
                    item.setGravity(Gravity.CENTER);
                    item.setBackground(pillBg(BrandConfig.CARD, dp(14), BrandConfig.LINE, dp(1)));
                    item.setPadding(dp(10), dp(14), dp(10), dp(12));
                    item.setClickable(true);

                    if (app.icon != null) {
                        ImageView iv = new ImageView(LauncherActivity.this);
                        iv.setImageDrawable(app.icon);
                        item.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(52)));
                    } else {
                        int gKind = LauncherDockIcons.match(app.pkg, app.label);
                        if (gKind != LauncherDockIcons.NONE) {
                            boolean isFav = LauncherStore.VIRTUAL_FAV_CONTACTS.equals(app.pkg)
                                    || app.pkg.startsWith(LauncherStore.VIRTUAL_FAV_CALL_PREFIX);
                            int gCol = isFav ? BrandConfig.GREEN : BrandConfig.ACCENT;
                            item.addView(new LauncherDockIcons.GlyphView(LauncherActivity.this, gKind, gCol),
                                    new LinearLayout.LayoutParams(dp(44), dp(44)));
                        }
                    }
                    TextView name = txt(app.label, 13, BrandConfig.TEXT, true);
                    name.setSingleLine(true);
                    name.setEllipsize(TextUtils.TruncateAt.END);
                    name.setGravity(Gravity.CENTER);
                    name.setPadding(0, dp(8), 0, 0);
                    item.addView(name, new LinearLayout.LayoutParams(-1, -2));

                    item.setOnClickListener(v -> {
                        if (pinSlot >= 0) {
                            LauncherStore.setDockSlot(LauncherActivity.this, pinSlot, app.pkg);
                            rebuildDock();
                            toast("Pinned " + app.label + " to Dock");
                            dlg.dismiss();
                        } else {
                            dlg.dismiss();
                            LauncherStore.launchApp(LauncherActivity.this, app.pkg);
                        }
                    });
                    item.setOnLongClickListener(v -> {
                        int targetSlot = pinSlot >= 0 ? pinSlot : 0;
                        LauncherStore.setDockSlot(LauncherActivity.this, targetSlot, app.pkg);
                        rebuildDock();
                        toast("Pinned " + app.label + " to Dock slot #" + (targetSlot + 1));
                        return true;
                    });

                    GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                    glp.width = 0;
                    glp.height = dp(112);
                    glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                    glp.setMargins(dp(6), dp(6), dp(6), dp(6));
                    grid.addView(item, glp);
                }
            }
        };
        populate.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { populate.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        dlg.setContentView(wrap);
        dlg.show();
    }

    private void render() {
        Date now = new Date();
        boolean use24 = NagService.isTime24h(this);
        Trips.use24Hour = use24;
        clockTv.setText((use24 ? clockFmt24 : clockFmt12).format(now));
        dateTv.setText(dateFmt.format(now));
        if (driverBtn != null) {
            int cur = Drivers.current(this);
            boolean two = Drivers.two(this);
            String dName = two ? Drivers.name(this, cur) : Words.t("pulse_ui_drivers");
            int col = two ? driverAccentColor(cur) : BrandConfig.ACCENT;
            boolean guestOn = Drivers.isGuest(this);
            driverBtn.setText("👤 " + (guestOn ? Words.t("pulse_guest_pill") : dName));
            driverBtn.setTextColor(guestOn ? BrandConfig.WARN : BrandConfig.TEXT);
            driverBtn.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10), col, dp(1)));
        }

        Trips.Reading r = NagService.live;
        int soc = r == null ? -1 : r.soc;
        heroSoc.setText(soc < 0 ? "—%" : soc + "%");

        int ver = NagService.tripsVersion;
        if (cachedTrips == null || cachedTripsVer != ver) {
            NagService.ensureTripsImported(this);
            cachedTrips = Trips.load(new java.io.File(getFilesDir(), NagService.TRIPS_FILE));
            cachedTripsVer = ver;
        }
        PulseFeatures.RealRange rr = PulseFeatures.calcRealRange(cachedTrips, r);
        int carRange = r == null ? -1 : r.range;
        String combined = Trips.rangeText(carRange, rr.realKm);
        boolean charging = NagService.plugged;
        int dynAccent = currentAccentColor(r, charging);
        if (brandTv != null) brandTv.setTextColor(dynAccent);
        if (mediaApp != null) mediaApp.setTextColor(dynAccent);
        if (mediaPlayBtn != null) {
            mediaPlayBtn.setBackground(pillBg(dynAccent, dp(24), 0, 0));
        }
        if (shadeSlider != null) {
            shadeSlider.getProgressDrawable().setTint(dynAccent);
            shadeSlider.getThumb().setTint(dynAccent);
        }
        if (rr.realKm >= 0) {
            heroRange.setText(combined);
            heroRange.setTextColor(dynAccent);
            String full = rr.fullKm > 0 ? (" · 100% ≈ " + rr.fullKm + " km") : "";
            heroRangeSub.setText(PulseFeatures.effText(rr.recentEff) + full);
        } else {
            heroRange.setText(combined.isEmpty() ? "— km" : combined);
            heroRange.setTextColor(BrandConfig.ACCENT_TEXT);
            heroRangeSub.setText(Words.t("pulse_ln_real_range_hint"));
        }
        if (heroBar != null) {
            boolean plugged = NagService.plugged;
            boolean activeChg = NagService.isActivelyCharging();
            heroBar.setLow(!plugged && soc >= 0 && soc <= BatteryScreen.LOW_PCT);
            heroBar.setPlugged(plugged);
            heroBar.set(-1, Math.max(0, soc), activeChg);
        }
        if (r != null && r.speed > 0.5f) {
            heroSpeed.setText((betaUi ? "D · " : "") + Math.round(r.speed) + " km/h");
            heroSpeed.setTextColor(dynAccent);
            if (betaUi && !portrait) {
                heroSpeed.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(99), dynAccent, dp(1)));
            }
        } else {
            heroSpeed.setText(betaUi ? "P · " + Words.t("pulse_ui_parked") : Words.t("pulse_ui_parked"));
            heroSpeed.setTextColor(betaUi ? BrandConfig.GREEN : BrandConfig.SUB);
            if (betaUi && !portrait) {
                heroSpeed.setBackground(pillBg(BrandConfig.GREEN_DEEP, dp(99), BrandConfig.GREEN, dp(1)));
            }
        }

        boolean parkOk = isParkControlReady();
        if (petBtn != null) {
            boolean modeActive = PulseModes.activeMode != PulseModes.MODE_NONE;
            petBtn.setAlpha(parkOk || modeActive ? 1f : 0.40f);
            petBtn.setText(modeActive ? Words.t("pulse_ui_modes") + " ●" : Words.t("pulse_ui_modes"));
            petBtn.setTextColor(modeActive ? BrandConfig.WARN : (parkOk ? dynAccent : BrandConfig.SUB));
            petBtn.setBackground(pillBg(modeActive ? 0xFF3A2408 : (parkOk ? BrandConfig.ACCENT_DEEP : BrandConfig.RAISED),
                    dp(10), modeActive ? BrandConfig.WARN : (parkOk ? dynAccent : BrandConfig.LINE), dp(1)));
        }
        if (towBtn != null) {
            boolean towOn = NagService.isTowModeOn(this);
            boolean showTow = towOn || NagService.showTowPill(this);
            towBtn.setVisibility(showTow ? View.VISIBLE : View.GONE);
            towBtn.setText(towOn ? Words.t("pulse_ui_tow") + ": ON" : Words.t("pulse_ui_tow"));
            towBtn.setAlpha(parkOk || towOn ? 1f : 0.40f);
            towBtn.setTextColor(towOn ? BrandConfig.WARN : (parkOk ? BrandConfig.TEXT : BrandConfig.SUB));
            towBtn.setBackground(pillBg(towOn ? (BrandConfig.isLight ? 0xFFFEF3C7 : 0xFF3A2408) : BrandConfig.PILL_BG,
                    dp(99), towOn ? BrandConfig.WARN : BrandConfig.CARD_BORDER, dp(1)));
        }
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null) {
            int dm = t.driveMode;
            pillMode.setText(Words.f("pulse_ui_mode_fmt", PulseFeatures.driveModeLabel(dm)) + (parkOk ? " ↻" : ""));
            if (parkOk) {
                int dmColor = dm == 1 ? BrandConfig.GREEN
                        : dm == 2 ? 0xFFFF3B2F
                        : dm == 3 ? (BrandConfig.isLight ? 0xFF334155 : 0xFFFFFFFF)
                        : BrandConfig.ACCENT_TEXT;
                pillMode.setTextColor(dmColor);
                pillMode.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10),
                        dm >= 0 ? dmColor : BrandConfig.LINE, dp(1)));
                pillMode.setAlpha(1f);
            } else {
                pillMode.setTextColor(BrandConfig.SUB);
                pillMode.setBackground(pillBg(BrandConfig.RAISED, dp(10), BrandConfig.LINE, dp(1)));
                pillMode.setAlpha(0.45f);
            }
            pillRegen.setText(Words.f("pulse_ui_regen_fmt", PulseFeatures.regenLabel(t.regen)));
            String v12 = PulseFeatures.voltage12vLabel(t.battery12v, t.undervoltage12v);
            pill12v.setText("12V: " + v12);
            pill12v.setTextColor("Low".equals(v12) ? BrandConfig.WARN : BrandConfig.GREEN);
            pillOutTemp.setText(Float.isNaN(t.outsideTemp) ? "—°C" : Math.round(t.outsideTemp) + "°C");
            applyTopPillVisibility();

            String setPass = PulseFeatures.acTempLabel(t.deputyTemp);
            String setDrv = PulseFeatures.acTempLabel(t.mainTemp);
            heroCabin.setText(setPass + " / " + setDrv);
            if (t.pm25In >= 0 && t.pm25Out >= 0) {
                heroShade.setText(Words.f("pulse_ln_pm25", t.pm25In, t.pm25Out));
            } else if (t.pm25In >= 0 || t.pm25Out >= 0) {
                String pIn = t.pm25In >= 0 ? String.valueOf(t.pm25In) : "—";
                String pOut = t.pm25Out >= 0 ? String.valueOf(t.pm25Out) : "—";
                heroShade.setText("PM2.5 " + pIn + " · " + pOut);
            } else {
                heroShade.setText(Words.f("pulse_ln_shade", t.sunshadePct >= 0 ? t.sunshadePct + "%" : "—"));
            }

            if (tyreCar != null) {
                int tu = NagService.tyreUnitPref(this);
                tyreCar.setUnit(PulseFeatures.tyreUnitSuffix(t.fl, t.fr, t.rl, t.rr, tu));
                tyreCar.set(new String[]{
                        PulseFeatures.tyreNumberText(t.fl, tu), PulseFeatures.tyreNumberText(t.fr, tu),
                        PulseFeatures.tyreNumberText(t.rl, tu), PulseFeatures.tyreNumberText(t.rr, tu)
                }, new String[4]);
                tyreCar.setTyreTemp(Live.tyreTempOk(t.tyreTemp) ? (Math.round(t.tyreTemp) + "°C") : null);
                tyreCar.setCarState(t.doorMask, t.windowOpenPct, t.sunshadePct, t.lampsOn, charging);
                tyreCar.setLights(t.brakeOn, t.turnSignal, t.highBeamOn);
            }

            // Clear optimistic overrides once real telemetry settles
            long nowMs = SystemClock.elapsedRealtime();
            if (nowMs >= shadeMovingUntil && t.sunshadePct >= 0) shadeHasOptimistic = false;
            if (nowMs >= tgMovingUntil && t.tailgateState >= 0) tgHasOptimistic = false;
            // The windows guess goes once the car has answered that tap: read back, or held
            // back because the car isn't in Park.
            if (winHasOptimistic && NagService.pulseWindowsAnsweredAt >= winAskedAt && t.windowOpenPct >= 0) {
                winHasOptimistic = false;
            }
        }
        // A tailgate tap held back for Park moved nothing: no Stop button, no guess.
        if (tgHasOptimistic && NagService.pulseTailgateHeldAt >= tgAskedAt) {
            tgHasOptimistic = false;
            tgMovingUntil = 0;
        }

        renderPowerMeter();
        renderDynamicControls();
        renderMedia();
    }

    private void renderPowerMeter() {
        // Live Average Speed Zone Banner (works alongside Power Meter or Charging)
        if (avgSpeedSection != null) {
            AvgSpeedTracker.Snapshot as = NagService.avgSpeedSnap;
            if (as != null && as.active) {
                int sc = as.status == AvgSpeedTracker.STATUS_OVER ? 0xFFEF4444
                        : as.status == AvgSpeedTracker.STATUS_WARN ? BrandConfig.WARN
                        : BrandConfig.GREEN;
                int bg = as.status == AvgSpeedTracker.STATUS_OVER ? 0xFF2B0B0E
                        : as.status == AvgSpeedTracker.STATUS_WARN ? 0xFF2A1C07
                        : 0xFF081B18;
                avgSpeedSection.setBackground(pillBg(bg, dp(12), sc, dp(1)));
                avgSpeedTitleTv.setText((as.simulated ? "DEMO · " : "") + as.label);
                avgSpeedValTv.setText(String.format(Locale.US, "%.1f / %d km/h", as.avgKmh, as.limitKmh));
                avgSpeedValTv.setTextColor(sc);
                avgSpeedMetaTv.setText(String.format(Locale.US, "%.1f km left · Hold ≤ %d km/h (tap to dismiss)",
                        as.remainingKm, (int) Math.floor(as.targetMaxKmh)));
                avgSpeedSection.setVisibility(View.VISIBLE);
            } else {
                avgSpeedSection.setVisibility(View.GONE);
            }
        }

        // Current Trip strip (shown whenever a trip is active)
        if (tripStripTv != null) {
            String ts = PulseFeatures.formatTripStrip(NagService.tripNow);
            if (!ts.isEmpty()) {
                tripStripTv.setText(ts);
                tripStripTv.setVisibility(View.VISIBLE);
            } else {
                tripStripTv.setVisibility(View.GONE);
            }
        }

        // Swap Power/Regen meter (and hero battery bar) for Live Charging Banner when plugged in
        if (NagService.plugged && chargeSection != null && powerSection != null) {
            if (heroBar != null) heroBar.setVisibility(View.GONE);
            powerSection.setVisibility(View.GONE);
            chargeSection.setVisibility(View.VISIBLE);
            float ckw = NagService.chargeKw;
            boolean activeChg = NagService.isActivelyCharging();
            chargeSection.setBackground(pillBg(
                    activeChg ? BrandConfig.GREEN_DEEP : BrandConfig.ORANGE_DEEP,
                    dp(12),
                    activeChg ? BrandConfig.GREEN : BrandConfig.ORANGE,
                    dp(1)));
            if (NagService.chargeDone) {
                chargeTitleTv.setText("⚡ CHARGE COMPLETE");
            } else if (activeChg) {
                chargeTitleTv.setText(String.format(Locale.US, "⚡ CHARGING  ·  %.1f kW", ckw));
            } else {
                chargeTitleTv.setText("⚡ PLUGGED IN");
            }
            chargeTitleTv.setTextColor(activeChg ? BrandConfig.GREEN : BrandConfig.ORANGE);
            String eta = PulseFeatures.formatEta(NagService.chargeRestMin);
            Trips.Reading r = NagService.live;
            int soc = r != null ? r.soc : -1;
            chargeEtaTv.setText(!eta.isEmpty() ? (eta + " to 100%") : (soc >= 0 ? soc + "%" : ""));
            if (chargeBar != null) {
                chargeBar.setLow(false);
                chargeBar.setPlugged(true);
                chargeBar.set(-1, Math.max(0, soc), activeChg);
            }
            if (tyreCar != null) tyreCar.setDrive(Float.NaN, false, BrandConfig.ACCENT);
            if (liveMiniVal != null) {
                liveMiniVal.setText(activeChg
                        ? String.format(Locale.US, "⚡ %.1f kW", ckw) : "⚡ Plugged in");
                liveMiniVal.setTextColor(activeChg ? BrandConfig.GREEN : BrandConfig.ORANGE);
            }
            return;
        }
        if (chargeSection != null && powerSection != null) {
            if (heroBar != null) heroBar.setVisibility(View.VISIBLE);
            chargeSection.setVisibility(View.GONE);
            // In Beta UI, hide the Power/Regen bar while parked to keep the card spacious (pulse_launcher_v2_park.jpg)
            powerSection.setVisibility(betaUi && isParkControlReady() ? View.GONE : View.VISIBLE);
        }

        if (powerMeter == null || powerValTv == null) return;
        float kw = NagService.pulsePowerKw;
        if (Float.isNaN(kw) && NagService.pulseTelemetry != null) {
            kw = NagService.pulseTelemetry.livePowerKw;
        }
        powerMeter.setPowerKw(kw);
        int dm = NagService.pulseTelemetry != null ? NagService.pulseTelemetry.driveMode : 0;
        if (tyreCar != null) {
            tyreCar.setDrive(kw, Live.awd(0, Float.NaN, Live.drive.peakOut), Live.modeColor(dm));
        }
        if (Float.isNaN(kw)) {
            powerValTv.setText("— kW");
            powerValTv.setTextColor(BrandConfig.SUB);
            if (liveMiniVal != null) {
                liveMiniVal.setText("— kW");
                liveMiniVal.setTextColor(BrandConfig.SUB);
            }
        } else if (kw <= -1f) {
            powerValTv.setText(PulseFeatures.powerKwText(kw) + " REGEN");
            powerValTv.setTextColor(BrandConfig.GREEN);
            if (liveMiniVal != null) {
                liveMiniVal.setText(PulseFeatures.powerKwText(kw));
                liveMiniVal.setTextColor(BrandConfig.GREEN);
            }
        } else if (kw >= 1f) {
            powerValTv.setText(PulseFeatures.powerKwText(kw) + " USAGE");
            powerValTv.setTextColor(0xFFEF4444);
            if (liveMiniVal != null) {
                liveMiniVal.setText(PulseFeatures.powerKwText(kw));
                liveMiniVal.setTextColor(BrandConfig.TEXT);
            }
        } else {
            powerValTv.setText("0 kW");
            powerValTv.setTextColor(BrandConfig.SUB);
            if (liveMiniVal != null) {
                liveMiniVal.setText("0 kW");
                liveMiniVal.setTextColor(BrandConfig.TEXT);
            }
        }
    }

    /** Center-zero bidirectional EV power bar: Green left for Regen, Red right for Power Usage. */
    private final class PowerMeterView extends View {
        private static final float MAX_REGEN_KW = 80f;
        private static final float MAX_USAGE_KW = 160f;
        private static final int COLOR_USAGE = 0xFFEF4444;
        private static final int COLOR_TRACK = 0xFF1B2432;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float targetKw = 0f;
        private float displayKw = 0f;
        private boolean animating;

        PowerMeterView() {
            super(LauncherActivity.this);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setPowerKw(float kw) {
            float next = Float.isNaN(kw) ? 0f : kw;
            if (Math.abs(next - targetKw) < 0.05f && !animating) return;
            targetKw = next;
            if (!animating) {
                animating = true;
                postOnAnimation(step);
            }
        }

        private final Runnable step = new Runnable() {
            @Override
            public void run() {
                float diff = targetKw - displayKw;
                if (Math.abs(diff) < 0.25f) {
                    displayKw = targetKw;
                    animating = false;
                    invalidate();
                    return;
                }
                displayKw += diff * 0.30f;
                invalidate();
                postOnAnimation(this);
            }
        };

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            float mid = w / 2f;

            // Background pill track
            paint.setColor(COLOR_TRACK);
            c.drawRoundRect(0, 0, w, h, r, r, paint);

            // Bidirectional fill from center
            if (displayKw < -0.2f) {
                float frac = Math.min(1f, (-displayKw) / MAX_REGEN_KW);
                float left = mid - frac * (mid - dp(2));
                paint.setColor(BrandConfig.GREEN);
                c.drawRoundRect(left, 0, mid, h, r, r, paint);
            } else if (displayKw > 0.2f) {
                float frac = Math.min(1f, displayKw / MAX_USAGE_KW);
                float right = mid + frac * (mid - dp(2));
                paint.setColor(COLOR_USAGE);
                c.drawRoundRect(mid, 0, right, h, r, r, paint);
            }

            // Crisp center zero tick
            paint.setColor(BrandConfig.TEXT);
            float tickW = dp(2);
            c.drawRoundRect(mid - tickW / 2f, 0, mid + tickW / 2f, h, tickW / 2f, tickW / 2f, paint);
        }
    }

    private void renderDynamicControls() {
        long now = SystemClock.elapsedRealtime();

        // 0. Transient TPMS Alert / Arrival Trip Summary Banner
        if (alertBannerTv != null) {
            if (NagService.pulseTpmsAlertBanner != null && now < NagService.pulseTpmsAlertUntilMs) {
                alertBannerTv.setText("⚠ " + NagService.pulseTpmsAlertBanner);
                alertBannerTv.setTextColor(0xFFFFFFFF);
                alertBannerTv.setBackground(pillBg(0xFF991B1B, dp(10), 0xFFEF4444, dp(1)));
                alertBannerTv.setVisibility(View.VISIBLE);
            } else if (NagService.pulseArrivalSummary != null && now < NagService.pulseArrivalUntilMs) {
                alertBannerTv.setText(NagService.pulseArrivalSummary);
                alertBannerTv.setTextColor(BrandConfig.ACCENT);
                alertBannerTv.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10), BrandConfig.ACCENT, dp(1)));
                alertBannerTv.setVisibility(View.VISIBLE);
            } else {
                alertBannerTv.setVisibility(View.GONE);
            }
        }

        // 1. Dynamic Seat Controls (Ventilation when warm/hot, Heating when cold)
        boolean heat = isSeatHeatMode();
        if (seatModeChip != null) {
            String autoTag = seatModeOverride == 0 ? " (auto)" : "";
            seatModeChip.setImageResource(heat ? R.drawable.ic_heat : R.drawable.ic_cool);
            seatModeChip.setColorFilter(heat ? BrandConfig.WARN : BrandConfig.ACCENT);
            seatModeChip.setContentDescription("Seat mode: "
                    + (heat ? "heating" : "ventilation") + autoTag + ". Tap to switch.");
            seatModeChip.setTooltipText("Seat mode: "
                    + (heat ? "heating" : "ventilation") + autoTag + ". Tap to switch.");
            seatModeChip.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10),
                    heat ? BrandConfig.WARN : BrandConfig.ACCENT_PRIMARY, dp(1)));
        }
        styleSeatBtn(passSeatBtn, "Passenger", NagService.seatPass, heat);
        styleSeatBtn(driverSeatBtn, "Driver", NagService.seatDriver, heat);
        if (extraSeatBtn != null) {
            if (heat) {
                extraSeatBtn.setVisibility(View.VISIBLE);
                int w = NagService.wheelHeat;
                int level = w == Seats.WHEEL_HIGH ? 3 : w == Seats.WHEEL_MED ? 2
                        : w == Seats.WHEEL_LOW ? 1 : 0;
                String state = level == 3 ? "high" : level == 2 ? "medium"
                        : level == 1 ? "low" : "off";
                extraSeatBtn.set(R.drawable.ic_steering, 0, level, 3, BrandConfig.WARN,
                        level > 0, "Steering wheel heat " + state);
            } else {
                extraSeatBtn.setVisibility(View.GONE);
            }
        }

        // 2. Dynamic Sunshade slider + Open / Stop / Close button
        PulseFeatures.Telemetry st = NagService.pulseTelemetry;
        if (!shadeDragging && shadeSlider != null && shadePctLbl != null && st != null && st.sunshadePct >= 0) {
            int p = Math.max(0, Math.min(100, st.sunshadePct));
            shadeSlider.setProgress(Math.round(p / 5f));
            shadePctLbl.setText("Shade " + p + "%");
        }
        if (shadeDynBtn != null) {
            if (now < shadeMovingUntil) {
                shadeDynBtn.set(R.drawable.ic_stop, 0, 0, 0,
                        BrandConfig.WARN, true, "Stop sunshade");
            } else {
                boolean open = isShadeOpen();
                shadeDynBtn.set(open ? R.drawable.ic_sunshade_open : R.drawable.ic_sunshade_closed,
                        open ? R.drawable.ic_arrow_down : R.drawable.ic_arrow_up,
                        0, 0, BrandConfig.ACCENT, open,
                        open ? "Sunshade open, tap to close" : "Sunshade closed, tap to open");
            }
        }

        boolean parkOk = isParkControlReady();
        for (int i = 0; i < HomeTiles.SLOT_COUNT; i++) {
            renderHomeTileSlot(i, homeTileBtns[i], parkOk, now, st);
        }
    }

    private void renderHomeTileSlot(int slot, IconTile btn, boolean parkOk, long now, PulseFeatures.Telemetry st) {
        if (btn == null) return;
        btn.setEnabled(true);
        btn.setClickable(true);
        btn.setDimmed(false);
        String id = LauncherStore.getHomeTile(this, slot, !parkOk);
        if (HomeTiles.isDirectCall(id)) {
            FavContacts.Contact c = FavContactsSheet.findContact(this, HomeTiles.directCallNumber(id));
            String label = c != null ? c.name : "Call";
            btn.setCaption(label);
            btn.set(R.drawable.ic_phone, 0, 0, 0, BrandConfig.GREEN, false, "Call " + label);
            return;
        }
        switch (id) {
            case HomeTiles.WINDOWS: {
                btn.setCaption(Words.t("pulse_tile_windows"));
                boolean open = isWinOpen();
                btn.set(open ? R.drawable.ic_window_open : R.drawable.ic_window_closed,
                        open ? R.drawable.ic_arrow_down : R.drawable.ic_arrow_up,
                        0, 0, BrandConfig.ACCENT, open,
                        Words.t("pulse_tile_windows"));
                return;
            }
            case HomeTiles.MIRRORS: {
                boolean folded = st != null && st.mirrorsFolded == 1;
                btn.setCaption(folded ? Words.t("pulse_tile_unfold") : Words.t("pulse_tile_mirrors"));
                btn.set(R.drawable.ic_mirror, 0, 0, 0, BrandConfig.ACCENT, folded,
                        Words.t("pulse_tile_mirrors"));
                return;
            }
            case HomeTiles.TAILGATE: {
                btn.setCaption(Words.t("pulse_tile_tailgate"));
                if (now < tgMovingUntil) {
                    btn.set(R.drawable.ic_stop, 0, 0, 0, BrandConfig.WARN, true, Words.t("pulse_tile_tailgate"));
                } else {
                    boolean open = isTgOpen();
                    btn.set(open ? R.drawable.ic_tailgate_open : R.drawable.ic_tailgate_closed,
                            open ? R.drawable.ic_arrow_down : R.drawable.ic_arrow_up,
                            0, 0, BrandConfig.ACCENT, open,
                            Words.t("pulse_tile_tailgate"));
                }
                return;
            }
            case HomeTiles.CAR_WASH:
                btn.setCaption(Words.t("pulse_tile_car_wash"));
                btn.set(R.drawable.ic_mode_shield, 0, 0, 0, BrandConfig.ACCENT, false, Words.t("pulse_tile_car_wash"));
                return;
            case HomeTiles.PET_MODE:
                btn.setCaption(Words.t("pulse_tile_pet_mode"));
                btn.set(R.drawable.ic_mode_shield, 0, 0, 0, BrandConfig.GREEN, false, Words.t("pulse_tile_pet_mode"));
                return;
            case HomeTiles.VALET_MODE:
                btn.setCaption(Words.t("pulse_tile_valet"));
                btn.set(R.drawable.ic_mode_shield, 0, 0, 0, BrandConfig.WARN, false, Words.t("pulse_tile_valet"));
                return;
            case HomeTiles.SCREEN_CLEAN:
                btn.setCaption(Words.t("pulse_tile_clean"));
                btn.set(R.drawable.ic_mode_shield, 0, 0, 0, BrandConfig.ACCENT, false, Words.t("pulse_tile_clean"));
                return;
            case HomeTiles.ADAPTIVE: {
                boolean on = st != null && st.adaptiveLights == 1;
                btn.setCaption(Words.t("pulse_tile_adaptive"));
                btn.set(R.drawable.ic_adaptive_lights, 0, 0, 0, BrandConfig.ACCENT, on,
                        Words.t("pulse_tile_adaptive"));
                return;
            }
            case HomeTiles.REAR_DEF: {
                boolean on = st != null && st.defrostRear == 1;
                btn.setCaption(Words.t("pulse_tile_rear_def"));
                btn.set(R.drawable.ic_defrost_rear, 0, 0, 0, BrandConfig.WARN, on,
                        Words.t("pulse_tile_rear_def"));
                return;
            }
            case HomeTiles.HILL_CTRL: {
                tgMovingUntil = 0;
                boolean on = st != null && st.hillControl == 1;
                btn.setCaption(Words.t("pulse_tile_hill_ctrl"));
                btn.set(R.drawable.ic_hill_control, 0, 0, 0, BrandConfig.ACCENT, on,
                        Words.t("pulse_tile_hill_ctrl"));
                return;
            }
            case HomeTiles.FRONT_DEF: {
                boolean on = st != null && st.defrostFront == 1;
                btn.setCaption(Words.t("pulse_tile_front_def"));
                btn.set(R.drawable.ic_defrost_rear, 0, 0, 0, BrandConfig.WARN, on,
                        Words.t("pulse_tile_front_def"));
                return;
            }
            case HomeTiles.RECIRC: {
                boolean on = st != null && st.acCycleMode == 1;
                btn.setCaption(on ? Words.t("pulse_tile_recirc") : Words.t("pulse_tile_fresh"));
                btn.set(R.drawable.ic_cool, 0, 0, 0, BrandConfig.ACCENT, on,
                        Words.t("pulse_tile_recirc"));
                return;
            }
            case HomeTiles.AC_POWER: {
                boolean on = st != null && st.acOn == 1;
                btn.setCaption(Words.t("pulse_tile_ac"));
                btn.set(R.drawable.ic_power, 0, 0, 0, BrandConfig.GREEN, on,
                        Words.t("pulse_tile_ac"));
                return;
            }
            case HomeTiles.NIGHT_DIM: {
                boolean on = NagService.cabinSmart.isManualNightDim();
                btn.setCaption(on ? Words.t("pulse_tile_restore") : Words.t("pulse_tile_night"));
                btn.set(R.drawable.ic_adaptive_lights, 0, 0, 0, BrandConfig.WARN, on,
                        Words.t("pulse_tile_night"));
                return;
            }
            case HomeTiles.WHEEL_HEAT: {
                int w = NagService.wheelHeat;
                boolean on = w == Seats.WHEEL_LOW || w == Seats.WHEEL_MED || w == Seats.WHEEL_HIGH;
                btn.setCaption(Words.t("pulse_tile_wheel"));
                btn.set(R.drawable.ic_steering, 0, 0, 0, BrandConfig.WARN, on,
                        Words.t("pulse_tile_wheel"));
                return;
            }
            case HomeTiles.CABIN_REFRESH: {
                boolean on = NagService.isCabinRefreshActive();
                int sec = NagService.cabinSmart.cabinRefreshRemainingSec(android.os.SystemClock.elapsedRealtime());
                btn.setCaption(on && sec > 0 ? (Words.t("pulse_tile_defog") + " " + sec + "s") : Words.t("pulse_tile_defog"));
                btn.set(R.drawable.ic_defrost_rear, 0, 0, 0, BrandConfig.ACCENT, on,
                        Words.t("pulse_tile_defog"));
                return;
            }
            case HomeTiles.FAV_CONTACTS: {
                btn.setCaption(Words.t("pulse_tile_fav_call"));
                btn.set(R.drawable.ic_phone, 0, 0, 0, BrandConfig.GREEN, false,
                        Words.t("pulse_tile_fav_call"));
                return;
            }
            case HomeTiles.LIVE_DASH:
            default:
                btn.setCaption(Words.t("pulse_tile_live"));
                btn.set(R.drawable.ic_hill_control, 0, 0, 0, BrandConfig.ACCENT, false, Words.t("pulse_tile_live"));
                return;
        }
    }

    private void styleSeatBtn(IconTile btn, String who, int cur, boolean heatMode) {
        if (btn == null) return;
        boolean curIsHeat = (cur == Seats.HEAT_LOW || cur == Seats.HEAT_HIGH);
        boolean curIsFan = (cur == Seats.FAN_LOW || cur == Seats.FAN_HIGH);
        int level = (curIsHeat || curIsFan) ? Seats.pickLevel(cur) : 0;
        boolean active = level > 0;
        // Always reflect the true active mode (Heat vs Ventilation) so Heating is never displayed
        // as active Ventilation when toggling the mode chip, and vice versa.
        boolean showHeat = curIsHeat ? true : curIsFan ? false : heatMode;
        String state = level == 2 ? "high" : level == 1 ? "low" : "off";
        btn.set(showHeat ? R.drawable.ic_seat_heat : R.drawable.ic_seat_vent, 0,
                level, 2, showHeat ? BrandConfig.WARN : BrandConfig.ACCENT, active,
                who + " seat " + (showHeat ? "heat " : "ventilation ") + state);
    }

    private void renderMedia() {
        MediaWidgetHelper.TrackInfo info = MediaWidgetHelper.read(this);
        mediaTitle.setText(info.title);
        mediaArtist.setText(info.artist);
        String srcLabel = info.appName.isEmpty() ? "NOW PLAYING" : info.appName.toUpperCase(Locale.ROOT);
        if (info.sourceCount > 1) srcLabel += " ↻";
        mediaApp.setText(srcLabel);
        mediaPlayBtn.setText(info.playing ? "⏸" : "▶");
        if (mediaProgTrack != null && mediaProgFill != null && mediaProgRest != null) {
            float frac = info.hasSession ? MediaWidgetHelper.progressFraction() : -1f;
            if (frac >= 0f) {
                float clamped = Math.max(0f, Math.min(1f, frac));
                mediaProgTrack.setVisibility(View.VISIBLE);
                ((LinearLayout.LayoutParams) mediaProgFill.getLayoutParams()).weight = clamped;
                ((LinearLayout.LayoutParams) mediaProgRest.getLayoutParams()).weight = Math.max(0.0001f, 1f - clamped);
                mediaProgTrack.requestLayout();
            } else {
                mediaProgTrack.setVisibility(View.GONE);
            }
        }
        if (info.art != null) {
            mediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
            mediaArt.setPadding(0, 0, 0, 0);
            mediaArt.setImageBitmap(info.art);
        } else if (MediaWidgetHelper.isRadioTrack(info)) {
            int sz = dp(88);
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(sz, sz, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
            LiveDash.drawRadioIcon(cv, sz / 2f, sz / 2f, sz * 0.68f, BrandConfig.ACCENT);
            mediaArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
            mediaArt.setPadding(0, 0, 0, 0);
            mediaArt.setImageBitmap(bmp);
            mediaArt.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        } else if (info.packageName != null && !info.packageName.isEmpty()) {
            try {
                android.graphics.drawable.Drawable icon = getPackageManager().getApplicationIcon(info.packageName);
                mediaArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int pad = dp(12);
                mediaArt.setPadding(pad, pad, pad, pad);
                mediaArt.setImageDrawable(icon);
            } catch (Throwable t) {
                mediaArt.setImageDrawable(null);
            }
            mediaArt.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        } else {
            mediaArt.setImageDrawable(null);
            mediaArt.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        }
    }

    private void showDriverModal() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(pillBg(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.setMinimumWidth(dp(portrait ? 380 : 480));

        TextView title = txt("Driver Profiles", 20, BrandConfig.TEXT, true);
        box.addView(title);
        TextView sub = txt(Drivers.two(this)
                        ? "Tap a driver to switch nags, seat position, seat comfort, and start-up apps."
                        : "Set up a second driver in Pulse Hub to switch profiles with one tap.",
                13, BrandConfig.SUB, false);
        sub.setPadding(0, dp(4), 0, dp(16));
        box.addView(sub);

        int count = Drivers.two(this) ? 2 : 1;
        int cur = Drivers.current(this);
        boolean guestActive = Drivers.isGuest(this);
        for (int i = 1; i <= count; i++) {
            final int driverNum = i;
            boolean active = !guestActive && (i == cur);
            int col = driverAccentColor(i);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(pillBg(active ? BrandConfig.ACCENT_DEEP : BrandConfig.RAISED,
                    dp(14), active ? col : BrandConfig.LINE, dp(active ? 2 : 1)));
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            row.setClickable(true);

            int rC = (col >> 16) & 0xFF, gC = (col >> 8) & 0xFF, bC = col & 0xFF;
            boolean lightBg = (0.299 * rC + 0.587 * gC + 0.114 * bC) > 145;
            TextView badge = txt(Drivers.initials(this, i), 16, lightBg ? BrandConfig.BG : BrandConfig.TEXT, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(pillBg(col, dp(22), 0, 0));
            row.addView(badge, new LinearLayout.LayoutParams(dp(44), dp(44)));

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(14), 0, dp(10), 0);
            info.addView(txt(Drivers.name(this, i), 17, BrandConfig.TEXT, true));
            String meta = active ? "Active driver"
                    : (Drivers.seatSaved(this, i) ? "Tap to switch & move seat (in Park)" : "Tap to switch profile");
            info.addView(txt(meta, 13, active ? col : BrandConfig.SUB, false));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

            if (active) {
                TextView chk = txt("Active ✓", 13, col, true);
                row.addView(chk);
            }

            row.setOnClickListener(v -> {
                if (Drivers.isGuest(this) || driverNum != Drivers.current(this)) {
                    if (Drivers.isGuest(this) && driverNum == Drivers.current(this)) {
                        Drivers.setGuest(this, false);
                    } else {
                        NagService.switchDriver(this, driverNum, "launcher");
                    }
                    toast("Switched to " + Drivers.name(this, driverNum));
                    render();
                }
                dlg.dismiss();
            });

            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 1) rLp.topMargin = dp(10);
            box.addView(row, rLp);
        }

        // Guest Mode row (default settings, nothing saved or overwritten)
        LinearLayout gRow = new LinearLayout(this);
        gRow.setOrientation(LinearLayout.HORIZONTAL);
        gRow.setGravity(Gravity.CENTER_VERTICAL);
        int gCol = BrandConfig.WARN;
        gRow.setBackground(pillBg(guestActive ? BrandConfig.ACCENT_DEEP : BrandConfig.RAISED,
                dp(14), guestActive ? gCol : BrandConfig.LINE, dp(guestActive ? 2 : 1)));
        gRow.setPadding(dp(16), dp(14), dp(16), dp(14));
        gRow.setClickable(true);
        TextView gBadge = txt("G", 16, BrandConfig.BG, true);
        gBadge.setGravity(Gravity.CENTER);
        gBadge.setBackground(pillBg(gCol, dp(22), 0, 0));
        gRow.addView(gBadge, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout gInfo = new LinearLayout(this);
        gInfo.setOrientation(LinearLayout.VERTICAL);
        gInfo.setPadding(dp(14), 0, dp(10), 0);
        gInfo.addView(txt(Words.t("pulse_guest_mode"), 17, BrandConfig.TEXT, true));
        gInfo.addView(txt(Words.t(guestActive ? "pulse_guest_active" : "pulse_guest_sub"),
                13, guestActive ? gCol : BrandConfig.SUB, false));
        gRow.addView(gInfo, new LinearLayout.LayoutParams(0, -2, 1f));
        if (guestActive) {
            gRow.addView(txt(Words.t("pulse_guest_exit"), 13, gCol, true));
        }
        gRow.setOnClickListener(v -> {
            boolean next = !Drivers.isGuest(this);
            Drivers.setGuest(this, next);
            toast(Words.t(next ? "pulse_guest_active" : "pulse_guest_exit"));
            render();
            dlg.dismiss();
        });
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(-1, -2);
        gLp.topMargin = dp(10);
        box.addView(gRow, gLp);

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-1, -2);
        fLp.topMargin = dp(18);

        TextView manageBtn = topActionBtn(Drivers.two(this) ? "Manage Profiles" : "Set up 2nd Driver",
                BrandConfig.RAISED, BrandConfig.ACCENT, () -> {
                    dlg.dismiss();
                    Intent i = new Intent(this, MainActivity.class);
                    i.putExtra("open_drivers", true);
                    startActivity(i);
                });
        footer.addView(manageBtn);

        TextView closeBtn = topActionBtn("Close", BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss);
        addPill(footer, closeBtn);
        box.addView(footer, fLp);

        dlg.setContentView(box);
        dlg.show();
    }

    private void showQuickClimateDialog() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(pillBg(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        box.setPadding(dp(22), dp(18), dp(22), dp(18));
        box.setMinimumWidth(dp(portrait ? 390 : 540));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(txt(Words.t("pulse_qc_title"), 19, BrandConfig.TEXT, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView pmTv = txt("PM2.5 —", 13, BrandConfig.ACCENT_TEXT, true);
        hdr.addView(pmTv);
        box.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

        // Row 1: A/C, Front Defrost, Rear Defrost, Recirc, Sync
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(-1, -2);
        r1Lp.topMargin = dp(12);
        final TextView btnAc = dlgChip(Words.t("pulse_qc_ac_off"));
        final TextView btnDefF = dlgChip(Words.t("pulse_qc_front_def"));
        final TextView btnDefR = dlgChip(Words.t("pulse_qc_rear_def"));
        final TextView btnRec = dlgChip(Words.t("pulse_qc_recirc"));
        final TextView btnSync = dlgChip(Words.t("pulse_qc_sync"));
        addEqChip(r1, btnAc, false);
        addEqChip(r1, btnDefF, true);
        addEqChip(r1, btnDefR, true);
        addEqChip(r1, btnRec, true);
        addEqChip(r1, btnSync, true);
        box.addView(r1, r1Lp);

        // Row 1b: RHD Passenger (Left) / Driver (Right) Temperature (LO 17..33 HI, hold-to-repeat)
        TextView tempHdr = txt(Words.t("pulse_qc_temp_hdr"), 11, BrandConfig.SUB, true);
        tempHdr.setLetterSpacing(0.08f);
        tempHdr.setPadding(0, dp(12), 0, dp(5));
        box.addView(tempHdr);

        LinearLayout tRow = new LinearLayout(this);
        tRow.setOrientation(LinearLayout.HORIZONTAL);
        tRow.setGravity(Gravity.CENTER_VERTICAL);
        final TextView btnDepDn = dlgChip("−");
        final TextView depTempTv = txt(Words.t("pulse_qc_pass") + " —", 15, BrandConfig.TEXT, true);
        depTempTv.setGravity(Gravity.CENTER);
        final TextView btnDepUp = dlgChip("+");
        final TextView btnMainDn = dlgChip("−");
        final TextView mainTempTv = txt(Words.t("pulse_qc_drv") + " —", 15, BrandConfig.TEXT, true);
        mainTempTv.setGravity(Gravity.CENTER);
        final TextView btnMainUp = dlgChip("+");
        boolean lhd = LiveActivity.sideLeft(this);
        if (lhd) {
            tRow.addView(btnMainDn, new LinearLayout.LayoutParams(dp(50), -2));
            tRow.addView(mainTempTv, new LinearLayout.LayoutParams(0, -2, 1f));
            tRow.addView(btnMainUp, new LinearLayout.LayoutParams(dp(50), -2));
            tRow.addView(new View(this), new LinearLayout.LayoutParams(dp(14), 1));
            tRow.addView(btnDepDn, new LinearLayout.LayoutParams(dp(50), -2));
            tRow.addView(depTempTv, new LinearLayout.LayoutParams(0, -2, 1f));
            tRow.addView(btnDepUp, new LinearLayout.LayoutParams(dp(50), -2));
        } else {
            tRow.addView(btnDepDn, new LinearLayout.LayoutParams(dp(50), -2));
            tRow.addView(depTempTv, new LinearLayout.LayoutParams(0, -2, 1f));
            tRow.addView(btnDepUp, new LinearLayout.LayoutParams(dp(50), -2));
            tRow.addView(new View(this), new LinearLayout.LayoutParams(dp(14), 1));
            tRow.addView(btnMainDn, new LinearLayout.LayoutParams(dp(50), -2));
            tRow.addView(mainTempTv, new LinearLayout.LayoutParams(0, -2, 1f));
            tRow.addView(btnMainUp, new LinearLayout.LayoutParams(dp(50), -2));
        }
        box.addView(tRow, new LinearLayout.LayoutParams(-1, -2));

        // Row 2: Fan Speed (1..7, hold-to-repeat)
        TextView fanHdr = txt(Words.t("pulse_qc_fan_hdr"), 11, BrandConfig.SUB, true);
        fanHdr.setLetterSpacing(0.08f);
        fanHdr.setPadding(0, dp(14), 0, dp(6));
        box.addView(fanHdr);

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        final TextView btnFanDown = dlgChip("−");
        final TextView fanVal = txt(Words.t("pulse_qc_fan_idle"), 15, BrandConfig.TEXT, true);
        fanVal.setGravity(Gravity.CENTER);
        final TextView btnFanUp = dlgChip("+");
        r2.addView(btnFanDown, new LinearLayout.LayoutParams(dp(72), -2));
        r2.addView(fanVal, new LinearLayout.LayoutParams(0, -2, 1f));
        r2.addView(btnFanUp, new LinearLayout.LayoutParams(dp(72), -2));
        box.addView(r2, new LinearLayout.LayoutParams(-1, -2));

        // Row 3: Airflow / Wind Mode (1..5)
        TextView windHdr = txt(Words.t("pulse_qc_airflow_hdr"), 11, BrandConfig.SUB, true);
        windHdr.setLetterSpacing(0.08f);
        windHdr.setPadding(0, dp(14), 0, dp(6));
        box.addView(windHdr);

        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        final String[] windLabels = {
                Words.t("pulse_qc_wind_face"), Words.t("pulse_qc_wind_ff"),
                Words.t("pulse_qc_wind_foot"), Words.t("pulse_qc_wind_fd"),
                Words.t("pulse_qc_wind_def")
        };
        final TextView[] windBtns = new TextView[5];
        for (int i = 0; i < 5; i++) {
            windBtns[i] = dlgChip(windLabels[i]);
            addEqChip(r3, windBtns[i], i > 0);
        }
        box.addView(r3, new LinearLayout.LayoutParams(-1, -2));

        // Row 4: 50W Wireless Phone Charger Pad
        TextView padHdr = txt(Words.t("pulse_qc_pad_hdr"), 11, BrandConfig.SUB, true);
        padHdr.setLetterSpacing(0.08f);
        padHdr.setPadding(0, dp(14), 0, dp(6));
        box.addView(padHdr);

        final TextView btnPad = dlgChip(Words.t("pulse_qc_pad_off"));
        box.addView(btnPad, new LinearLayout.LayoutParams(-1, -2));

        // Row 5: Centre Screen Brightness (5%..100%)
        TextView scHdr = txt(Words.t("pulse_qc_br_hdr"), 11, BrandConfig.SUB, true);
        scHdr.setLetterSpacing(0.08f);
        scHdr.setPadding(0, dp(14), 0, dp(6));
        box.addView(scHdr);

        LinearLayout brRow = new LinearLayout(this);
        brRow.setOrientation(LinearLayout.HORIZONTAL);
        brRow.setGravity(Gravity.CENTER_VERTICAL);
        final TextView brLbl = txt(Words.f("pulse_qc_screen_pct", 50), 13, BrandConfig.TEXT, true);
        brRow.addView(brLbl, new LinearLayout.LayoutParams(dp(116), -2));
        final SeekBar brSeek = new SeekBar(this);
        brSeek.setMax(95); // 5..100%
        int curBr = NagService.pulseScreenBrightnessPct(this);
        if (curBr >= 5) {
            brSeek.setProgress(curBr - 5);
            brLbl.setText(Words.f("pulse_qc_screen_pct", curBr));
        }
        brSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                brLbl.setText(Words.f("pulse_qc_screen_pct", progress + 5));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                int p = sb.getProgress() + 5;
                NagService.pulseSetScreenBrightness(LauncherActivity.this, p);
            }
        });
        brRow.addView(brSeek, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView nightDimBtn = dlgChip(NagService.cabinSmart.isManualNightDim()
                ? Words.f("pulse_qc_restore_pct", NagService.cabinSmart.priorManualPct())
                : Words.t("pulse_qc_night5"));
        styleDlgChip(nightDimBtn, nightDimBtn.getText().toString(),
                NagService.cabinSmart.isManualNightDim(), BrandConfig.WARN);
        nightDimBtn.setOnClickListener(v -> {
            int nowPct = brSeek.getProgress() + 5;
            int target = NagService.cabinSmart.toggleManualNightDim(nowPct);
            NagService.pulseSetScreenBrightness(LauncherActivity.this, target);
            brSeek.setProgress(Math.max(0, Math.min(95, target - 5)));
            brLbl.setText(Words.f("pulse_qc_screen_pct", target));
            boolean dimmed = NagService.cabinSmart.isManualNightDim();
            styleDlgChip(nightDimBtn,
                    dimmed ? Words.f("pulse_qc_restore_pct", NagService.cabinSmart.priorManualPct())
                            : Words.t("pulse_qc_night5"),
                    dimmed, BrandConfig.WARN);
        });
        LinearLayout.LayoutParams ndLp = new LinearLayout.LayoutParams(-2, -2);
        ndLp.leftMargin = dp(8);
        brRow.addView(nightDimBtn, ndLp);
        box.addView(brRow, new LinearLayout.LayoutParams(-1, -2));

        final Runnable syncDlg = () -> {
            PulseFeatures.Telemetry t = NagService.pulseTelemetry;
            if (t != null && t.pm25In >= 0 && t.pm25Out >= 0) {
                pmTv.setText(Words.f("pulse_ln_pm25", t.pm25In, t.pm25Out));
            } else if (t != null && (t.pm25In >= 0 || t.pm25Out >= 0)) {
                String pIn = t.pm25In >= 0 ? String.valueOf(t.pm25In) : "—";
                String pOut = t.pm25Out >= 0 ? String.valueOf(t.pm25Out) : "—";
                pmTv.setText("PM2.5 " + pIn + " · " + pOut);
            } else {
                pmTv.setText("PM2.5 —");
            }
            boolean acOn = t != null && t.acOn == 1;
            boolean defF = t != null && t.defrostFront == 1;
            boolean defR = t != null && t.defrostRear == 1;
            boolean rec = t != null && t.acCycleMode == 1;
            boolean sync = t != null && t.acSync == 1;
            int fan = t != null ? t.acWindLevel : -1;
            int mode = t != null ? t.acWindMode : -1;
            boolean padOn = t != null && t.wirelessCharging == 1;

            styleDlgChip(btnAc, Words.t(acOn ? "pulse_qc_ac_on" : "pulse_qc_ac_off"), acOn, BrandConfig.ACCENT);
            styleDlgChip(btnDefF, Words.t("pulse_qc_front_def"), defF, BrandConfig.WARN);
            styleDlgChip(btnDefR, Words.t("pulse_qc_rear_def"), defR, BrandConfig.WARN);
            styleDlgChip(btnRec, Words.t(rec ? "pulse_qc_recirc" : "pulse_qc_fresh"), rec, BrandConfig.ACCENT);
            styleDlgChip(btnSync, Words.t(sync ? "pulse_qc_sync" : "pulse_qc_dual"), sync, BrandConfig.ACCENT);
            mainTempTv.setText(Words.t("pulse_qc_drv") + " " + PulseFeatures.acTempLabel(t != null ? t.mainTemp : -1));
            depTempTv.setText(Words.t("pulse_qc_pass") + " " + PulseFeatures.acTempLabel(t != null ? t.deputyTemp : -1));
            fanVal.setText(fan > 0 ? Words.f("pulse_qc_fan_lvl", fan) : Words.t("pulse_qc_fan_idle"));
            for (int i = 0; i < 5; i++) {
                styleDlgChip(windBtns[i], windLabels[i], mode == (i + 1), BrandConfig.ACCENT);
            }
            styleDlgChip(btnPad, Words.t(padOn ? "pulse_qc_pad_on" : "pulse_qc_pad_off"),
                    padOn, BrandConfig.GREEN);
        };

        btnAc.setOnClickListener(v -> {
            boolean cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.acOn == 1;
            boolean next = !cur;
            NagService.pulseToggleAc(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.acOn = next ? 1 : 0;
            syncDlg.run();
            toast("A/C → " + (next ? "ON" : "OFF"));
        });
        btnDefF.setOnClickListener(v -> {
            boolean cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.defrostFront == 1;
            boolean next = !cur;
            NagService.pulseSetDefrostFront(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.defrostFront = next ? 1 : 0;
            syncDlg.run();
            toast("Front Defrost → " + (next ? "ON" : "OFF"));
        });
        btnDefR.setOnClickListener(v -> {
            boolean cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.defrostRear == 1;
            boolean next = !cur;
            NagService.pulseSetDefrostRear(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.defrostRear = next ? 1 : 0;
            syncDlg.run();
            toast("Rear Defrost → " + (next ? "ON" : "OFF"));
        });
        btnRec.setOnClickListener(v -> {
            boolean cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.acCycleMode == 1;
            boolean next = !cur;
            NagService.pulseSetAcCycle(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.acCycleMode = next ? 1 : 0;
            syncDlg.run();
            toast(next ? "Air: Recirculate" : "Air: Fresh");
        });
        btnSync.setOnClickListener(v -> {
            boolean cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.acSync == 1;
            boolean next = !cur;
            NagService.pulseSetAcSync(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.acSync = next ? 1 : 0;
            syncDlg.run();
            toast(next ? "Climate: Synced" : "Climate: Dual Zone");
        });
        Runnable stepMainDn = () -> {
            int cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.mainTemp > 0
                    ? NagService.pulseTelemetry.mainTemp : 21;
            int next = PulseFeatures.clampAcTemp(cur - 1);
            NagService.pulseSetAcTemp(this, true, next);
            if (NagService.pulseTelemetry != null) {
                NagService.pulseTelemetry.mainTemp = next;
                if (NagService.pulseTelemetry.acSync == 1) NagService.pulseTelemetry.deputyTemp = next;
            }
            syncDlg.run();
        };
        Runnable stepMainUp = () -> {
            int cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.mainTemp > 0
                    ? NagService.pulseTelemetry.mainTemp : 21;
            int next = PulseFeatures.clampAcTemp(cur + 1);
            NagService.pulseSetAcTemp(this, true, next);
            if (NagService.pulseTelemetry != null) {
                NagService.pulseTelemetry.mainTemp = next;
                if (NagService.pulseTelemetry.acSync == 1) NagService.pulseTelemetry.deputyTemp = next;
            }
            syncDlg.run();
        };
        Runnable stepDepDn = () -> {
            int cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.deputyTemp > 0
                    ? NagService.pulseTelemetry.deputyTemp : 21;
            int next = PulseFeatures.clampAcTemp(cur - 1);
            NagService.pulseSetAcTemp(this, false, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.deputyTemp = next;
            syncDlg.run();
        };
        Runnable stepDepUp = () -> {
            int cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.deputyTemp > 0
                    ? NagService.pulseTelemetry.deputyTemp : 21;
            int next = PulseFeatures.clampAcTemp(cur + 1);
            NagService.pulseSetAcTemp(this, false, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.deputyTemp = next;
            syncDlg.run();
        };
        attachHoldRepeat(btnMainDn, stepMainDn);
        attachHoldRepeat(btnMainUp, stepMainUp);
        attachHoldRepeat(btnDepDn, stepDepDn);
        attachHoldRepeat(btnDepUp, stepDepUp);

        Runnable stepFanDn = () -> {
            int cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.acWindLevel > 0
                    ? NagService.pulseTelemetry.acWindLevel : 2;
            int next = Math.max(1, cur - 1);
            NagService.pulseSetAcWindLevel(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.acWindLevel = next;
            syncDlg.run();
        };
        Runnable stepFanUp = () -> {
            int cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.acWindLevel > 0
                    ? NagService.pulseTelemetry.acWindLevel : 1;
            int next = Math.min(7, cur + 1);
            NagService.pulseSetAcWindLevel(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.acWindLevel = next;
            syncDlg.run();
        };
        attachHoldRepeat(btnFanDown, stepFanDn);
        attachHoldRepeat(btnFanUp, stepFanUp);
        for (int i = 0; i < 5; i++) {
            final int modeVal = i + 1;
            windBtns[i].setOnClickListener(v -> {
                NagService.pulseSetAcWindMode(this, modeVal);
                if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.acWindMode = modeVal;
                syncDlg.run();
            });
        }
        btnPad.setOnClickListener(v -> {
            boolean cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.wirelessCharging == 1;
            boolean next = !cur;
            NagService.pulseSetWirelessCharging(this, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.wirelessCharging = next ? 1 : 0;
            syncDlg.run();
            toast("Wireless Charger → " + (next ? "ON" : "OFF"));
        });

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-1, -2);
        fLp.topMargin = dp(18);
        TextView openAc = topActionBtn(Words.t("pulse_qc_open_ac"), BrandConfig.RAISED, BrandConfig.ACCENT, () -> {
            dlg.dismiss();
            if (!LauncherStore.launchApp(this, "com.byd.airconditioning")) {
                LauncherStore.launchApp(this, "com.byd.hvac");
            }
        });
        footer.addView(openAc);
        TextView closeBtn = topActionBtn(Words.t("pulse_qc_close"), BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss);
        addPill(footer, closeBtn);
        box.addView(footer, fLp);

        syncDlg.run();
        dlg.setContentView(box);
        dlg.show();
    }

    private TextView dlgChip(String label) {
        TextView tv = txt(label, 13, BrandConfig.TEXT, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        tv.setPadding(dp(8), dp(11), dp(8), dp(11));
        tv.setSingleLine(true);
        tv.setClickable(true);
        return tv;
    }

    private void addEqChip(LinearLayout row, View v, boolean margin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (margin) lp.leftMargin = dp(7);
        row.addView(v, lp);
    }

    private void styleDlgChip(TextView tv, String label, boolean active, int accent) {
        tv.setText(label);
        if (active) {
            int bg = accent == BrandConfig.WARN ? 0xFF3A2408
                    : accent == BrandConfig.GREEN ? BrandConfig.GREEN_DEEP : BrandConfig.ACCENT_DEEP;
            tv.setTextColor(accent);
            tv.setBackground(pillBg(bg, dp(12), accent, dp(1)));
        } else {
            tv.setTextColor(BrandConfig.TEXT);
            tv.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        }
    }

    private int driverAccentColor(int driverNum) {
        int rawAmb = Drivers.ambientColour(this, driverNum);
        if (CabinLight.ok(rawAmb)) {
            int argb = CabinLight.argb(rawAmb);
            if (argb != CabinLight.NONE) return argb;
        }
        return DriverKeys.COLOURS[Drivers.colourIndex(this, driverNum)];
    }

    private int currentAccentColor(Trips.Reading r, boolean charging) {
        int mode = NagService.launcherAccentMode(this);
        if (mode == PulseFeatures.ACCENT_DRIVER) {
            return Drivers.two(this) ? driverAccentColor(Drivers.current(this)) : BrandConfig.ACCENT;
        }
        if (mode == PulseFeatures.ACCENT_PACE) {
            float kw = NagService.pulsePowerKw;
            if (Float.isNaN(kw) && NagService.pulseTelemetry != null) kw = NagService.pulseTelemetry.livePowerKw;
            return PulseFeatures.paceAccentColor(kw, charging);
        }
        return BrandConfig.ACCENT;
    }

    /** Press-and-hold auto-repeat for Climate temperature & fan step buttons. */
    private void attachHoldRepeat(View v, final Runnable step) {
        final Runnable repeater = new Runnable() {
            @Override
            public void run() {
                step.run();
                ui.postDelayed(this, 220L);
            }
        };
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == android.view.MotionEvent.ACTION_DOWN) {
                step.run();
                ui.removeCallbacks(repeater);
                ui.postDelayed(repeater, 450L);
                return true;
            }
            if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
                ui.removeCallbacks(repeater);
                return true;
            }
            return false;
        });
    }

    private void showAudioSourcePicker() {
        List<MediaWidgetHelper.SourceOption> sources = MediaWidgetHelper.listSources(this);
        if (sources.isEmpty()) {
            MediaWidgetHelper.openActiveApp(this);
            return;
        }
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(pillBg(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        box.setPadding(dp(22), dp(18), dp(22), dp(18));
        box.setMinimumWidth(dp(portrait ? 370 : 460));

        box.addView(txt("Audio Source", 19, BrandConfig.TEXT, true));
        TextView sub = txt("Pick which media source appears on the cockpit card.", 13, BrandConfig.SUB, false);
        sub.setPadding(0, dp(3), 0, dp(12));
        box.addView(sub);

        for (int i = 0; i < sources.size(); i++) {
            final MediaWidgetHelper.SourceOption opt = sources.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(pillBg(opt.active ? BrandConfig.ACCENT_DEEP : BrandConfig.RAISED,
                    dp(12), opt.active ? BrandConfig.ACCENT : BrandConfig.LINE, dp(1)));
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setClickable(true);

            LinearLayout meta = new LinearLayout(this);
            meta.setOrientation(LinearLayout.VERTICAL);
            meta.addView(txt(opt.appName + (opt.playing ? "  ▶" : ""), 15,
                    opt.active ? BrandConfig.ACCENT : BrandConfig.TEXT, true));
            TextView tTv = txt(opt.title, 13, BrandConfig.SUB, false);
            tTv.setSingleLine(true);
            tTv.setEllipsize(TextUtils.TruncateAt.END);
            meta.addView(tTv);
            row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));
            if (opt.active) row.addView(txt("Active ✓", 13, BrandConfig.ACCENT, true));

            row.setOnClickListener(v -> {
                MediaWidgetHelper.selectSource(this, opt.id);
                renderMedia();
                dlg.dismiss();
            });
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) rLp.topMargin = dp(8);
            box.addView(row, rLp);
        }

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-1, -2);
        fLp.topMargin = dp(14);
        footer.addView(topActionBtn("Open App", BrandConfig.RAISED, BrandConfig.ACCENT, () -> {
            dlg.dismiss();
            MediaWidgetHelper.openActiveApp(this);
        }));
        addPill(footer, topActionBtn("Close", BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss));
        box.addView(footer, fLp);

        dlg.setContentView(box);
        dlg.show();
    }

    private void showModesModal() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        final int[] timerChoices = {0, 15, 30, 60, 120};
        final int[] timerIdx = {0};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(pillBg(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        box.setPadding(dp(22), dp(18), dp(22), dp(18));
        box.setMinimumWidth(dp(portrait ? 390 : 560));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(txt("Car Modes & Appearance", 19, BrandConfig.TEXT, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView timerBtn = topActionBtn("Timer: Off", BrandConfig.RAISED, BrandConfig.ACCENT_TEXT, () -> {});
        timerBtn.setOnClickListener(v -> {
            timerIdx[0] = (timerIdx[0] + 1) % timerChoices.length;
            int mins = timerChoices[timerIdx[0]];
            timerBtn.setText(mins == 0 ? "Timer: Off" : ("Timer: " + mins + "m"));
        });
        hdr.addView(timerBtn);
        box.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

        boolean parkOk = isParkControlReady();

        // Row 1: Away / Pet & Car Wash
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(-1, -2);
        r1Lp.topMargin = dp(14);

        TextView bAway = dlgChip("Away / Pet");
        bAway.setAlpha(parkOk ? 1f : 0.45f);
        bAway.setOnClickListener(v -> {
            if (!isParkControlReady()) { toast("Away Mode is only available in Park"); return; }
            dlg.dismiss();
            Intent i = new Intent(this, PetModeActivity.class);
            i.putExtra(ModeScreenActivity.EXTRA_TIMER_MIN, timerChoices[timerIdx[0]]);
            startActivity(i);
        });
        TextView bWash = dlgChip("Car Wash");
        bWash.setAlpha(parkOk ? 1f : 0.45f);
        bWash.setOnClickListener(v -> {
            if (!isParkControlReady()) { toast("Car Wash Mode is only available in Park"); return; }
            dlg.dismiss();
            Intent i = new Intent(this, ModeScreenActivity.class);
            i.putExtra(ModeScreenActivity.EXTRA_MODE, PulseModes.MODE_CAR_WASH);
            startActivity(i);
        });
        addEqChip(r1, bAway, false);
        addEqChip(r1, bWash, true);
        box.addView(r1, r1Lp);

        // Row 2: Screen Clean & Valet / Guest (PIN-locked)
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(-1, -2);
        r2Lp.topMargin = dp(8);
        TextView bClean = dlgChip("Screen Clean");
        bClean.setOnClickListener(v -> {
            dlg.dismiss();
            Intent i = new Intent(this, ModeScreenActivity.class);
            i.putExtra(ModeScreenActivity.EXTRA_MODE, PulseModes.MODE_SCREEN_CLEAN);
            startActivity(i);
        });
        TextView bValet = dlgChip("Valet / Guest");
        bValet.setOnClickListener(v -> {
            dlg.dismiss();
            Intent i = new Intent(this, ModeScreenActivity.class);
            i.putExtra(ModeScreenActivity.EXTRA_MODE, PulseModes.MODE_VALET);
            i.putExtra(ModeScreenActivity.EXTRA_TIMER_MIN, timerChoices[timerIdx[0]]);
            startActivity(i);
        });
        addEqChip(r2, bClean, false);
        addEqChip(r2, bValet, true);
        box.addView(r2, r2Lp);

        // Row 3: Owner PIN & Dynamic Launcher Accent (Default / Driver / Pace)
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-1, -2);
        fLp.topMargin = dp(16);

        final TextView pinBtn = topActionBtn(PulseModes.hasPin(this) ? "PIN: Set" : "Set PIN",
                BrandConfig.RAISED, BrandConfig.ACCENT, () -> {});
        pinBtn.setOnClickListener(v -> PulseModes.showPinSetupDialog(this, () ->
                pinBtn.setText(PulseModes.hasPin(this) ? "PIN: Set" : "Set PIN")));
        footer.addView(pinBtn);

        final TextView accentBtn = topActionBtn(
                "Accent: " + PulseFeatures.ACCENT_WORDS[NagService.launcherAccentMode(this)],
                BrandConfig.RAISED, BrandConfig.TEXT, () -> {});
        accentBtn.setOnClickListener(v -> {
            int next = (NagService.launcherAccentMode(this) + 1) % PulseFeatures.ACCENT_WORDS.length;
            NagService.setLauncherAccentMode(this, next);
            accentBtn.setText("Accent: " + PulseFeatures.ACCENT_WORDS[next]);
            render();
        });
        addPill(footer, accentBtn);
        footer.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        footer.addView(topActionBtn("Close", BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss));
        box.addView(footer, fLp);

        dlg.setContentView(box);
        dlg.show();
    }

    private void showChargingMonitorDialog() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(pillBg(BrandConfig.CARD, dp(18), BrandConfig.GREEN, dp(1)));
        box.setPadding(dp(22), dp(18), dp(22), dp(18));
        box.setMinimumWidth(dp(portrait ? 380 : 540));

        // Header row: status title + SoC %
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        final TextView statusTv = txt(Words.t("pulse_ui_charging"), 18, BrandConfig.GREEN, true);
        final TextView socTv = txt("—%", 28, BrandConfig.TEXT, true);
        header.addView(statusTv, new LinearLayout.LayoutParams(0, -2, 1f));
        header.addView(socTv, new LinearLayout.LayoutParams(-2, -2));
        box.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // Charging bar
        final BatteryViews.Bar bar = new BatteryViews.Bar(this);
        bar.setLow(false);
        bar.setPlugged(true);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(9));
        barLp.topMargin = dp(8);
        box.addView(bar, barLp);

        // Car graphic with green charging halo
        final LiveViews.TyreCar carView = new LiveViews.TyreCar(this);
        LinearLayout.LayoutParams carLp = new LinearLayout.LayoutParams(-1, dp(portrait ? 150 : 140));
        carLp.topMargin = dp(10);
        carLp.bottomMargin = dp(8);
        box.addView(carView, carLp);

        // 2-column grid of charging stats
        final TextView powerVal = txt("—", 20, BrandConfig.GREEN, true);
        final TextView speedAddedVal = txt("—", 16, BrandConfig.TEXT, true);
        final TextView to80Val = txt("—", 20, BrandConfig.ACCENT_TEXT, true);
        final TextView toFullVal = txt("—", 20, BrandConfig.TEXT, true);
        final TextView rangeVal = txt("—", 18, BrandConfig.TEXT, true);
        final TextView realRangeVal = txt("—", 18, BrandConfig.TEXT, true);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(chargeStatCell(Words.t("charge_mon_power"), powerVal), new LinearLayout.LayoutParams(0, -2, 1f));
        View g1 = new View(this);
        row1.addView(g1, new LinearLayout.LayoutParams(dp(10), 1));
        row1.addView(chargeStatCell(Words.t("live_per_hour"), speedAddedVal), new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(row1, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(-1, -2);
        r2Lp.topMargin = dp(8);
        row2.addView(chargeStatCell(Words.t("charge_to_80"), to80Val), new LinearLayout.LayoutParams(0, -2, 1f));
        View g2 = new View(this);
        row2.addView(g2, new LinearLayout.LayoutParams(dp(10), 1));
        row2.addView(chargeStatCell(Words.t("live_to_full"), toFullVal), new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(row2, r2Lp);

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r3Lp = new LinearLayout.LayoutParams(-1, -2);
        r3Lp.topMargin = dp(8);
        row3.addView(chargeStatCell(Words.t("live_range"), rangeVal), new LinearLayout.LayoutParams(0, -2, 1f));
        View g3 = new View(this);
        row3.addView(g3, new LinearLayout.LayoutParams(dp(10), 1));
        row3.addView(chargeStatCell(Words.t("live_your_range"), realRangeVal), new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(row3, r3Lp);

        TextView noteTv = txt(Words.t("charge_mon_est_note"), 11, BrandConfig.DIM, false);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(-1, -2);
        noteLp.topMargin = dp(10);
        box.addView(noteTv, noteLp);

        // Footer buttons: Open Live + Close
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-1, -2);
        fLp.topMargin = dp(14);
        footer.addView(topActionBtn(Words.t("charge_mon_open_live"), BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT_TEXT, () -> {
            dlg.dismiss();
            startActivity(new Intent(this, LiveActivity.class));
        }));
        footer.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        footer.addView(topActionBtn(Words.t("pulse_ui_close"), BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss));
        box.addView(footer, fLp);

        final Runnable refreshDlg = new Runnable() {
            @Override public void run() {
                if (!dlg.isShowing()) return;
                Trips.Reading r = NagService.live;
                int soc = r != null ? r.soc : -1;
                int carRange = r != null ? r.range : -1;
                PulseFeatures.RealRange rr = PulseFeatures.calcRealRange(cachedTrips, r);
                float ckw = NagService.chargeKw;
                boolean activeChg = NagService.isActivelyCharging();
                boolean done = NagService.chargeDone;
                boolean plugged = NagService.plugged;

                if (done) {
                    statusTv.setText(Words.t("charge_mon_complete"));
                    statusTv.setTextColor(BrandConfig.GREEN);
                } else if (activeChg) {
                    statusTv.setText(Words.t("pulse_ui_charging"));
                    statusTv.setTextColor(BrandConfig.GREEN);
                } else if (plugged) {
                    statusTv.setText(Words.t("charge_mon_plugged"));
                    statusTv.setTextColor(BrandConfig.ORANGE);
                } else {
                    statusTv.setText(Words.t("charge_mon_title"));
                    statusTv.setTextColor(BrandConfig.SUB);
                }

                socTv.setText(soc >= 0 ? (soc + "%") : "—%");
                bar.set(-1, Math.max(0, soc), activeChg);

                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                if (t != null) {
                    carView.setCarState(t.doorMask, t.windowOpenPct, t.sunshadePct, t.lampsOn, plugged);
                } else {
                    carView.setCarState(0, 0, 0, false, plugged);
                }
                carView.setDrive(Float.NaN, false, activeChg ? BrandConfig.GREEN : BrandConfig.ACCENT);

                powerVal.setText(activeChg && !Float.isNaN(ckw)
                        ? String.format(Locale.US, "%.1f kW", ckw) : "—");
                powerVal.setTextColor(activeChg ? BrandConfig.GREEN : BrandConfig.SUB);

                int addKmH = activeChg ? Live.kmPerHour(ckw, rr.recentEff) : -1;
                speedAddedVal.setText(addKmH >= 0 ? ("+" + addKmH + " km/h") : "—");

                int to80 = activeChg ? Live.minutesToSoc(soc, 80, ckw, Trips.PACK_KWH) : -1;
                if (soc >= 80) {
                    to80Val.setText(Words.t("charge_mon_reached"));
                    to80Val.setTextColor(BrandConfig.GREEN);
                } else if (to80 > 0) {
                    to80Val.setText("~" + PulseFeatures.formatEta(to80));
                    to80Val.setTextColor(BrandConfig.ACCENT_TEXT);
                } else {
                    to80Val.setText("—");
                    to80Val.setTextColor(BrandConfig.SUB);
                }

                String etaFull = PulseFeatures.formatEta(NagService.chargeRestMin);
                toFullVal.setText(!etaFull.isEmpty() ? etaFull : "—");

                rangeVal.setText(carRange >= 0 ? (carRange + " km") : "—");
                realRangeVal.setText(rr.realKm >= 0 ? ("~" + rr.realKm + " km") : "—");

                box.postDelayed(this, 1000);
            }
        };

        dlg.setOnDismissListener(d -> box.removeCallbacks(refreshDlg));
        dlg.setContentView(box);
        dlg.show();
        box.post(refreshDlg);
    }

    private LinearLayout chargeStatCell(String label, TextView valueView) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        cell.setPadding(dp(12), dp(9), dp(12), dp(9));
        TextView lbl = txt(label, 11, BrandConfig.SUB, false);
        cell.addView(lbl, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(-1, -2);
        vLp.topMargin = dp(2);
        cell.addView(valueView, vLp);
        return cell;
    }

    private void showDriveModePicker() {
        final String[] labels = {"Normal", "Eco", "Sport", "Snow"};
        new android.app.AlertDialog.Builder(this)
                .setTitle("Drive Mode")
                .setItems(labels, (d, which) -> {
                    NagService.pulseSetDriveMode(this, which);
                    toast("Drive Mode → " + labels[which]);
                    render();
                })
                .show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
