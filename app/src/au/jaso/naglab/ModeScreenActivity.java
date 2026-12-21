package au.jaso.naglab;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Fullscreen Mode controller for:
 *  - Screen Clean Mode (pure black touch-blocker, 3-second hold to exit)
 *  - Car Wash Mode (Park-only: closes windows/sunshade, recirc ON, folds mirrors; 1-tap restore)
 *  - Valet / Kids / Guest Mode (PIN-locked cockpit, volume cap, live speed/distance/door log,
 *    always allowing Reverse/360 camera & phone calls)
 */
public class ModeScreenActivity extends Activity {
    static final String EXTRA_MODE = "pulse_mode";
    static final String EXTRA_TIMER_MIN = "pulse_timer_min";

    private final Handler h = new Handler(Looper.getMainLooper());
    private int mode = PulseModes.MODE_SCREEN_CLEAN;
    private TextView statusTv, statsTv, timerTv, holdBtn;
    private int holdTicks;
    private boolean holding;
    private boolean allowTempApp;
    private View topSwipeGuard;
    private WindowManager guardWm;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            PulseModes.tickTelemetry(ModeScreenActivity.this);
            if (PulseModes.isTimerExpired()) {
                finishMode(true);
                return;
            }
            render();
            h.postDelayed(this, 1_000L);
        }
    };

    private final Runnable holdTick = new Runnable() {
        @Override
        public void run() {
            if (!holding) return;
            holdTicks++;
            int left = 3 - holdTicks;
            if (left <= 0) {
                holding = false;
                PulseModes.activeMode = PulseModes.MODE_NONE;
                Toast.makeText(ModeScreenActivity.this, "Screen Clean Mode off", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            if (holdBtn != null) holdBtn.setText("Hold " + left + "s…");
            h.postDelayed(this, 1_000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);

        mode = getIntent().getIntExtra(EXTRA_MODE, PulseModes.MODE_SCREEN_CLEAN);
        int timerMin = getIntent().getIntExtra(EXTRA_TIMER_MIN, 0);
        if (mode == PulseModes.MODE_VALET && ValetOverlay.start(this, timerMin)) {
            finish();
            return;
        }
        PulseModes.startSession(mode, timerMin);

        if (mode == PulseModes.MODE_CAR_WASH) {
            applyCarWashEnter();
            setContentView(buildCarWashUi());
        } else if (mode == PulseModes.MODE_SCREEN_CLEAN) {
            setContentView(buildScreenCleanUi());
        } else {
            setContentView(buildRestrictedModeUi());
            installTopSwipeGuard();
        }
        applyImmersive();
        render();
        h.postDelayed(tick, 1_000L);
    }

    @Override
    protected void onResume() {
        super.onResume();
        allowTempApp = false;
        applyImmersive();
        render();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Prevent bypassing Valet / Guest PIN via swipe-up Home / Recents or top-bar pull-down
        if (mode == PulseModes.MODE_VALET && PulseModes.activeMode == PulseModes.MODE_VALET
                && !allowTempApp && !isFinishing()) {
            h.postDelayed(() -> {
                if (PulseModes.activeMode == PulseModes.MODE_VALET && !allowTempApp && !isFinishing()) {
                    try {
                        Intent back = new Intent(ModeScreenActivity.this, ModeScreenActivity.class);
                        back.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        startActivity(back);
                    } catch (Throwable ignored) {}
                }
            }, 300L);
        }
    }

    @Override
    protected void onDestroy() {
        removeTopSwipeGuard();
        h.removeCallbacks(tick);
        h.removeCallbacks(holdTick);
        super.onDestroy();
    }

    private void installTopSwipeGuard() {
        if (topSwipeGuard != null) return;
        try {
            if (!android.provider.Settings.canDrawOverlays(this)) return;
            guardWm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (guardWm == null) return;
            View strip = new View(this);
            strip.setBackgroundColor(0x01000000); // intercepts top-edge pull-down swipe
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    dp(56),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP;
            guardWm.addView(strip, lp);
            topSwipeGuard = strip;
        } catch (Throwable ignored) {
            topSwipeGuard = null;
        }
    }

    private void removeTopSwipeGuard() {
        if (topSwipeGuard != null && guardWm != null) {
            try {
                guardWm.removeView(topSwipeGuard);
            } catch (Throwable ignored) {}
        }
        topSwipeGuard = null;
    }

    @Override
    public void onBackPressed() {
        if (mode == PulseModes.MODE_SCREEN_CLEAN) return; // require 3s hold
        if (mode == PulseModes.MODE_CAR_WASH) {
            exitCarWash();
            return;
        }
        PulseModes.requirePin(this, "Unlock " + PulseModes.modeName(mode), () -> finishMode(false));
    }

    private void applyCarWashEnter() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        PulseModes.washPriorRecirc = t != null ? t.acCycleMode : -1;
        PulseModes.washPriorMirrors = t != null ? t.mirrorsFolded : -1;
        NagService.pulseWindows(this, 0);
        NagService.pulseShadePercent(this, 0);
        NagService.pulseSetAcCycle(this, true);
        NagService.pulseSetMirrorsFolded(this, true);
        NagService.pulseRefreshTelemetry(this);
    }

    private void exitCarWash() {
        if (PulseModes.washPriorRecirc == 0) {
            NagService.pulseSetAcCycle(this, false);
        }
        NagService.pulseSetMirrorsFolded(this, false);
        PulseModes.activeMode = PulseModes.MODE_NONE;
        PulseModes.endsAtMs = 0L;
        Toast.makeText(this, "Car Wash Mode off — mirrors unfolding & air restored", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void finishMode(boolean expired) {
        String sum = PulseModes.endSessionSummary();
        Toast.makeText(this, expired ? ("Timer ended · " + sum) : sum, Toast.LENGTH_LONG).show();
        finish();
    }

    private View buildScreenCleanUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        root.setClickable(true);

        TextView hint = txt("Screen Clean Mode — wipe freely", 16, 0xFF334155, false);
        FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        root.addView(hint, hLp);

        holdBtn = txt("Hold 3s to Exit", 15, 0xFF94A3B8, true);
        holdBtn.setBackground(pill(0xFF111827, dp(14), 0xFF334155, dp(1)));
        holdBtn.setPadding(dp(22), dp(14), dp(22), dp(14));
        holdBtn.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                holding = true;
                holdTicks = 0;
                holdBtn.setText("Hold 3s…");
                h.removeCallbacks(holdTick);
                h.postDelayed(holdTick, 1_000L);
                return true;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                holding = false;
                h.removeCallbacks(holdTick);
                holdBtn.setText("Hold 3s to Exit");
                return true;
            }
            return false;
        });
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        bLp.rightMargin = dp(32);
        bLp.bottomMargin = dp(28);
        root.addView(holdBtn, bLp);
        return root;
    }

    private View buildCarWashUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(BrandConfig.BG);
        root.setPadding(dp(44), dp(28), dp(44), dp(28));

        TextView badge = txt("CAR WASH MODE  ·  PARK ONLY", 15, BrandConfig.ACCENT, true);
        badge.setBackground(pill(BrandConfig.ACCENT_DEEP, dp(99), BrandConfig.ACCENT, dp(1)));
        badge.setPadding(dp(20), dp(8), dp(20), dp(8));
        root.addView(badge, new LinearLayout.LayoutParams(-2, -2));

        TextView title = txt("Car Sealed for Wash", 44, BrandConfig.TEXT, true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(-2, -2);
        tLp.topMargin = dp(18);
        root.addView(title, tLp);

        statusTv = txt("Checking car state…", 20, BrandConfig.GREEN, true);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setLineSpacing(dp(6), 1f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-1, -2);
        sLp.topMargin = dp(20);
        root.addView(statusTv, sLp);

        TextView exitBtn = btn("Exit Car Wash (Unfold Mirrors & Restore)", BrandConfig.ACCENT_DEEP,
                BrandConfig.ACCENT, BrandConfig.ACCENT, this::exitCarWash);
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(-2, -2);
        eLp.topMargin = dp(34);
        root.addView(exitBtn, eLp);
        return root;
    }

    private View buildRestrictedModeUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(BrandConfig.BG);
        root.setPadding(dp(44), dp(28), dp(44), dp(28));

        String titleStr = PulseModes.modeName(mode).toUpperCase(Locale.ROOT);
        TextView badge = txt(titleStr + (PulseModes.hasPin(this) ? "  ·  PIN LOCKED" : "  ·  ACTIVE"),
                15, BrandConfig.WARN, true);
        badge.setBackground(pill(0xFF3A2408, dp(99), BrandConfig.WARN, dp(1)));
        badge.setPadding(dp(20), dp(8), dp(20), dp(8));
        root.addView(badge, new LinearLayout.LayoutParams(-2, -2));

        TextView title = txt(PulseModes.modeName(mode) + " Active", 40, BrandConfig.TEXT, true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(-2, -2);
        tLp.topMargin = dp(16);
        root.addView(title, tLp);

        timerTv = txt("", 18, BrandConfig.ACCENT_TEXT, true);
        LinearLayout.LayoutParams tmLp = new LinearLayout.LayoutParams(-2, -2);
        tmLp.topMargin = dp(6);
        root.addView(timerTv, tmLp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(pill(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        card.setPadding(dp(28), dp(20), dp(28), dp(20));
        statsTv = txt("Max Speed: 0 km/h  ·  Distance: 0.0 km  ·  Doors Opened: 0", 20, BrandConfig.TEXT, true);
        statsTv.setGravity(Gravity.CENTER);
        card.addView(statsTv);
        TextView safeNote = txt("Reverse camera, 360° camera, and phone calls remain available.", 15, BrandConfig.SUB, false);
        safeNote.setPadding(0, dp(8), 0, 0);
        card.addView(safeNote);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-1, -2);
        cLp.topMargin = dp(20);
        root.addView(card, cLp);

        // Always-allowed quick actions + PIN Unlock
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-2, -2);
        rLp.topMargin = dp(28);

        row.addView(btn("360° Camera", BrandConfig.RAISED, BrandConfig.TEXT, BrandConfig.LINE, () -> {
            allowTempApp = true;
            LauncherStore.launchApp(this, "com.byd.avm");
        }));

        TextView phoneBtn = btn("Phone", BrandConfig.RAISED, BrandConfig.TEXT, BrandConfig.LINE, () -> {
            allowTempApp = true;
            if (!LauncherStore.launchApp(this, "com.byd.bluetoothcall")
                    && !LauncherStore.launchApp(this, "com.byd.btphone")) {
                try {
                    startActivity(new Intent(Intent.ACTION_DIAL));
                } catch (Throwable ignored) {}
            }
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(-2, -2);
        pLp.leftMargin = dp(14);
        row.addView(phoneBtn, pLp);

        TextView unlockBtn = btn(PulseModes.hasPin(this) ? "Unlock with PIN" : "End Mode",
                BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, BrandConfig.ACCENT,
                () -> PulseModes.requirePin(this, "Unlock " + PulseModes.modeName(mode), () -> finishMode(false)));
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(-2, -2);
        uLp.leftMargin = dp(14);
        row.addView(unlockBtn, uLp);

        root.addView(row, rLp);
        return root;
    }

    private void render() {
        if (mode == PulseModes.MODE_CAR_WASH && statusTv != null) {
            PulseFeatures.Telemetry t = NagService.pulseTelemetry;
            String win = t != null && t.windowOpenPct >= 0 ? (t.windowOpenPct == 0 ? "Closed ✓" : t.windowOpenPct + "%") : "Closing…";
            String sh = t != null && t.sunshadePct >= 0 ? (t.sunshadePct == 0 ? "Closed ✓" : t.sunshadePct + "%") : "Closing…";
            String rec = t != null && t.acCycleMode == 1 ? "Recirculate ✓" : "Setting…";
            String mir = t != null && t.mirrorsFolded == 1 ? "Folded ✓" : (t != null && t.mirrorsFolded == 0 ? "Folding…" : "—");
            statusTv.setText("Windows: " + win + "   ·   Sunshade: " + sh
                    + "\nA/C Air: " + rec + "   ·   Mirrors: " + mir);
        } else if (statsTv != null) {
            statsTv.setText(String.format(Locale.US,
                    "Max Speed: %.0f km/h  ·  Distance: %.1f km  ·  Doors Opened: %d",
                    PulseModes.maxSpeedKmh, PulseModes.distanceKm, PulseModes.doorsOpened));
            if (timerTv != null) {
                String rem = PulseModes.remainingTimerText();
                timerTv.setText(rem);
                timerTv.setVisibility(rem.isEmpty() ? View.GONE : View.VISIBLE);
            }
        }
    }

    private void applyImmersive() {
        try {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        } catch (Throwable ignored) {}
    }

    private TextView txt(String s, int sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView btn(String label, int bg, int fg, int stroke, Runnable onClick) {
        TextView b = txt(label, 17, fg, true);
        b.setBackground(pill(bg, dp(12), stroke, dp(1)));
        b.setPadding(dp(24), dp(14), dp(24), dp(14));
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private GradientDrawable pill(int fill, int r, int stroke, int sw) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(r);
        if (sw > 0) d.setStroke(sw, stroke);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
