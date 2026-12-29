package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Full-screen TYPE_APPLICATION_OVERLAY lock shield for Valet / Guest Mode.
 *
 * Unlike a normal Activity, a system overlay sits above BYD's Home launcher,
 * status bar, and bottom dock — so pressing Home or swiping from any edge
 * cannot bypass the PIN lock.
 *
 * Safety: automatically steps aside within 500 ms whenever Reverse gear is
 * engaged or an allowed safety/comms app (360° Camera, BYD Phone / active call)
 * is in the foreground, and snaps straight back when leaving it.
 */
final class ValetOverlay {
    private static ValetOverlay instance;

    private final Context app;
    private final WindowManager wm;
    private final Foreground fg;
    private final Handler h = new Handler(Looper.getMainLooper());

    private FrameLayout shieldRoot;
    private TextView badgeTv, statsTv, timerTv;
    private TextView acBtn, syncBtn, passTempTv, drvTempTv;
    private LinearLayout actionsRow;
    private LinearLayout pinPanel;
    private TextView pinDotsTv, pinErrTv;
    private StringBuilder pinBuf = new StringBuilder();

    private TextView returnPill;
    private long tempAppGraceUntilMs = 0L;
    private boolean shieldHidden = false;
    private boolean destroyed = false;

    // 10-second emergency override hold on the top badge
    private boolean emergencyHolding = false;
    private int emergencyHoldSec = 0;
    private final Runnable emergencyTick = new Runnable() {
        @Override
        public void run() {
            if (!emergencyHolding || destroyed) return;
            emergencyHoldSec++;
            int left = 10 - emergencyHoldSec;
            if (left <= 0) {
                emergencyHolding = false;
                dismiss(false, true);
                return;
            }
            if (emergencyHoldSec >= 3 && badgeTv != null) {
                badgeTv.setText("EMERGENCY EXIT IN " + left + "S…");
            }
            h.postDelayed(this, 1_000L);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (destroyed || PulseModes.activeMode != PulseModes.MODE_VALET) {
                dismiss(false);
                return;
            }
            PulseModes.tickTelemetry(app);
            if (PulseModes.isTimerExpired()) {
                dismiss(true);
                return;
            }
            updateVisibilityForSafety();
            renderStats();
            h.postDelayed(this, 500L);
        }
    };

    private ValetOverlay(Context ctx) {
        this.app = ctx.getApplicationContext();
        this.wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        this.fg = new Foreground(app);
    }

    static boolean start(Context ctx, int timerMin) {
        if (!Settings.canDrawOverlays(ctx)) return false;
        if (instance != null) {
            instance.showShield();
            return true;
        }
        PulseModes.startSession(PulseModes.MODE_VALET, timerMin);
        ValetOverlay ov = new ValetOverlay(ctx);
        if (!ov.attach()) {
            PulseModes.activeMode = PulseModes.MODE_NONE;
            return false;
        }
        instance = ov;
        return true;
    }

    static void ensureVisible(Context ctx) {
        ValetOverlay ov = instance;
        if (ov != null && PulseModes.activeMode == PulseModes.MODE_VALET) {
            ov.tempAppGraceUntilMs = 0L;
            ov.showShield();
        }
    }

    static boolean isRunning() {
        return instance != null && !instance.destroyed;
    }

    private boolean attach() {
        if (wm == null) return false;
        try {
            shieldRoot = buildShieldView();
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.OPAQUE);
            lp.gravity = Gravity.TOP | Gravity.START;
            wm.addView(shieldRoot, lp);

            returnPill = txt("Return to Valet", 15, BrandConfig.WARN, true);
            returnPill.setBackground(pill(0xEE1E1408, dp(99), BrandConfig.WARN, dp(2)));
            returnPill.setPadding(dp(20), dp(12), dp(20), dp(12));
            returnPill.setVisibility(View.GONE);
            returnPill.setOnClickListener(v -> {
                tempAppGraceUntilMs = 0L;
                showShield();
            });
            WindowManager.LayoutParams plp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            plp.gravity = Gravity.TOP | Gravity.END;
            plp.x = dp(24);
            plp.y = dp(64);
            wm.addView(returnPill, plp);

            renderStats();
            h.postDelayed(tick, 500L);
            return true;
        } catch (Throwable t) {
            removeViews();
            return false;
        }
    }

    private void updateVisibilityForSafety() {
        Trips.Reading r = NagService.live;
        boolean inReverse = r != null && r.gear == 2;
        boolean inGrace = SystemClock.elapsedRealtime() < tempAppGraceUntilMs;
        String front = fg.front(System.currentTimeMillis());
        boolean allowedFront = isAllowedPackage(front);

        if (inReverse || inGrace || allowedFront) {
            if (!shieldHidden) {
                shieldHidden = true;
                if (shieldRoot != null) shieldRoot.setVisibility(View.GONE);
            }
            if (returnPill != null) {
                returnPill.setVisibility(inReverse ? View.GONE : View.VISIBLE);
            }
        } else {
            showShield();
        }
    }

    private void showShield() {
        if (destroyed) return;
        shieldHidden = false;
        if (shieldRoot != null) shieldRoot.setVisibility(View.VISIBLE);
        if (returnPill != null) returnPill.setVisibility(View.GONE);
    }

    private static boolean isAllowedPackage(String pkg) {
        if (pkg == null) return false;
        return "com.byd.avm".equals(pkg)
                || "com.byd.bluetoothcall".equals(pkg)
                || "com.byd.btphone".equals(pkg)
                || "com.android.incallui".equals(pkg)
                || "com.android.dialer".equals(pkg)
                || "com.android.server.telecom".equals(pkg);
    }

    private void dismiss(boolean expired) {
        dismiss(expired, false);
    }

    private void dismiss(boolean expired, boolean emergency) {
        if (destroyed) return;
        destroyed = true;
        emergencyHolding = false;
        h.removeCallbacks(emergencyTick);
        h.removeCallbacks(tick);
        removeViews();
        if (instance == this) instance = null;
        if (PulseModes.activeMode == PulseModes.MODE_VALET) {
            String sum = PulseModes.endSessionSummary();
            String msg = emergency ? ("Emergency override · " + sum)
                    : (expired ? ("Timer ended · " + sum) : sum);
            Toast.makeText(app, msg, Toast.LENGTH_LONG).show();
        }
    }

    private void removeViews() {
        if (wm != null) {
            if (shieldRoot != null) {
                try { wm.removeView(shieldRoot); } catch (Throwable ignored) {}
                shieldRoot = null;
            }
            if (returnPill != null) {
                try { wm.removeView(returnPill); } catch (Throwable ignored) {}
                returnPill = null;
            }
        }
    }

    private FrameLayout buildShieldView() {
        FrameLayout frame = new FrameLayout(app) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    return true; // swallow Back key
                }
                return super.dispatchKeyEvent(event);
            }
        };
        frame.setBackgroundColor(BrandConfig.BG);
        frame.setClickable(true);
        frame.setFocusable(true);
        frame.setFocusableInTouchMode(true);

        LinearLayout root = new LinearLayout(app);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(44), dp(28), dp(44), dp(28));

        final String defaultBadge = "VALET / GUEST MODE" + (PulseModes.hasPin(app) ? "  ·  PIN LOCKED" : "  ·  ACTIVE");
        badgeTv = txt(defaultBadge, 15, BrandConfig.WARN, true);
        badgeTv.setBackground(pill(0xFF3A2408, dp(99), BrandConfig.WARN, dp(1)));
        badgeTv.setPadding(dp(20), dp(8), dp(20), dp(8));
        badgeTv.setClickable(true);
        badgeTv.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                emergencyHolding = true;
                emergencyHoldSec = 0;
                h.removeCallbacks(emergencyTick);
                h.postDelayed(emergencyTick, 1_000L);
                return true;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                emergencyHolding = false;
                emergencyHoldSec = 0;
                h.removeCallbacks(emergencyTick);
                badgeTv.setText(defaultBadge);
                return true;
            }
            return false;
        });
        root.addView(badgeTv, new LinearLayout.LayoutParams(-2, -2));

        TextView title = txt("Valet / Guest Mode Active", 38, BrandConfig.TEXT, true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(-2, -2);
        tLp.topMargin = dp(14);
        root.addView(title, tLp);

        timerTv = txt("", 18, BrandConfig.ACCENT_TEXT, true);
        LinearLayout.LayoutParams tmLp = new LinearLayout.LayoutParams(-2, -2);
        tmLp.topMargin = dp(4);
        root.addView(timerTv, tmLp);

        LinearLayout card = new LinearLayout(app);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(pill(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        card.setPadding(dp(28), dp(18), dp(28), dp(18));
        statsTv = txt("Max Speed: 0 km/h  ·  Distance: 0.0 km  ·  Doors Opened: 0", 19, BrandConfig.TEXT, true);
        statsTv.setGravity(Gravity.CENTER);
        card.addView(statsTv);
        TextView safeNote = txt("Reverse camera, 360° camera, and phone calls remain available.", 15, BrandConfig.SUB, false);
        safeNote.setPadding(0, dp(6), 0, 0);
        card.addView(safeNote);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-1, -2);
        cLp.topMargin = dp(18);
        root.addView(card, cLp);

        // Climate controls strip (A/C power, Pass L temp, Sync, Drv R temp — RHD layout)
        LinearLayout climateBar = new LinearLayout(app);
        climateBar.setOrientation(LinearLayout.HORIZONTAL);
        climateBar.setGravity(Gravity.CENTER);
        climateBar.setBackground(pill(BrandConfig.CARD, dp(16), BrandConfig.LINE, dp(1)));
        climateBar.setPadding(dp(18), dp(12), dp(18), dp(12));

        acBtn = chipBtn("A/C OFF", () -> {
            boolean cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.acOn == 1;
            boolean next = !cur;
            NagService.pulseToggleAc(app, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.acOn = next ? 1 : 0;
            renderStats();
        });
        climateBar.addView(acBtn);

        boolean lhd = LiveActivity.sideLeft(app);
        passTempTv = txt("—", 18, BrandConfig.TEXT, true);
        LinearLayout passBox = tempStepper("Pass", passTempTv, () -> stepTemp(false, -1), () -> stepTemp(false, 1));
        drvTempTv = txt("—", 18, BrandConfig.TEXT, true);
        LinearLayout drvBox = tempStepper("Drv", drvTempTv, () -> stepTemp(true, -1), () -> stepTemp(true, 1));

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(-2, -2);
        leftLp.leftMargin = dp(18);
        climateBar.addView(lhd ? drvBox : passBox, leftLp);

        syncBtn = chipBtn("Sync", () -> {
            boolean cur = NagService.pulseTelemetry != null && NagService.pulseTelemetry.acSync == 1;
            boolean next = !cur;
            NagService.pulseSetAcSync(app, next);
            if (NagService.pulseTelemetry != null) NagService.pulseTelemetry.acSync = next ? 1 : 0;
            renderStats();
        });
        LinearLayout.LayoutParams syncLp = new LinearLayout.LayoutParams(-2, -2);
        syncLp.leftMargin = dp(18);
        climateBar.addView(syncBtn, syncLp);

        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(-2, -2);
        rightLp.leftMargin = dp(18);
        climateBar.addView(lhd ? passBox : drvBox, rightLp);

        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(-2, -2);
        clLp.topMargin = dp(14);
        root.addView(climateBar, clLp);

        // Action buttons row
        actionsRow = new LinearLayout(app);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-2, -2);
        rLp.topMargin = dp(24);

        actionsRow.addView(btn("360° Camera", BrandConfig.RAISED, BrandConfig.TEXT, BrandConfig.LINE, () -> {
            tempAppGraceUntilMs = SystemClock.elapsedRealtime() + 3_500L;
            shieldHidden = true;
            if (shieldRoot != null) shieldRoot.setVisibility(View.GONE);
            if (returnPill != null) returnPill.setVisibility(View.VISIBLE);
            LauncherStore.launchApp(app, "com.byd.avm");
        }));

        TextView phoneBtn = btn("Phone", BrandConfig.RAISED, BrandConfig.TEXT, BrandConfig.LINE, () -> {
            tempAppGraceUntilMs = SystemClock.elapsedRealtime() + 3_500L;
            shieldHidden = true;
            if (shieldRoot != null) shieldRoot.setVisibility(View.GONE);
            if (returnPill != null) returnPill.setVisibility(View.VISIBLE);
            if (!LauncherStore.launchApp(app, "com.byd.bluetoothcall")
                    && !LauncherStore.launchApp(app, "com.byd.btphone")) {
                try {
                    Intent i = new Intent(Intent.ACTION_DIAL);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    app.startActivity(i);
                } catch (Throwable ignored) {}
            }
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(-2, -2);
        pLp.leftMargin = dp(14);
        actionsRow.addView(phoneBtn, pLp);

        TextView unlockBtn = btn(PulseModes.hasPin(app) ? "Unlock with PIN" : "End Mode",
                BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, BrandConfig.ACCENT, () -> {
                    if (!PulseModes.hasPin(app)) {
                        dismiss(false);
                    } else {
                        pinBuf.setLength(0);
                        updatePinDots();
                        if (pinErrTv != null) pinErrTv.setVisibility(View.GONE);
                        actionsRow.setVisibility(View.GONE);
                        pinPanel.setVisibility(View.VISIBLE);
                    }
                });
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(-2, -2);
        uLp.leftMargin = dp(14);
        actionsRow.addView(unlockBtn, uLp);
        root.addView(actionsRow, rLp);

        // Built-in touch PIN keypad (shown inside overlay when unlocking)
        pinPanel = buildPinKeypad();
        pinPanel.setVisibility(View.GONE);
        LinearLayout.LayoutParams kLp = new LinearLayout.LayoutParams(-2, -2);
        kLp.topMargin = dp(18);
        root.addView(pinPanel, kLp);

        frame.addView(root, new FrameLayout.LayoutParams(-1, -1));
        return frame;
    }

    private LinearLayout buildPinKeypad() {
        LinearLayout box = new LinearLayout(app);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(pill(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        box.setPadding(dp(24), dp(16), dp(24), dp(16));

        pinDotsTv = txt("○  ○  ○  ○", 26, BrandConfig.ACCENT, true);
        pinDotsTv.setGravity(Gravity.CENTER);
        box.addView(pinDotsTv);

        pinErrTv = txt("Wrong PIN", 14, 0xFFEF4444, true);
        pinErrTv.setGravity(Gravity.CENTER);
        pinErrTv.setVisibility(View.GONE);
        box.addView(pinErrTv);

        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"Cancel", "0", "⌫"}
        };
        for (String[] rowKeys : rows) {
            LinearLayout row = new LinearLayout(app);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
            rl.topMargin = dp(8);
            for (int c = 0; c < rowKeys.length; c++) {
                final String k = rowKeys[c];
                TextView key = txt(k, "Cancel".equals(k) ? 14 : 20,
                        "Cancel".equals(k) ? BrandConfig.SUB : BrandConfig.TEXT, true);
                key.setGravity(Gravity.CENTER);
                key.setBackground(pill(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
                key.setClickable(true);
                key.setOnClickListener(v -> onPinKey(k));
                LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(dp(92), dp(52));
                if (c > 0) kl.leftMargin = dp(10);
                row.addView(key, kl);
            }
            box.addView(row, rl);
        }
        return box;
    }

    private void onPinKey(String k) {
        if ("Cancel".equals(k)) {
            pinBuf.setLength(0);
            pinPanel.setVisibility(View.GONE);
            actionsRow.setVisibility(View.VISIBLE);
            return;
        }
        if ("⌫".equals(k)) {
            if (pinBuf.length() > 0) pinBuf.setLength(pinBuf.length() - 1);
            if (pinErrTv != null) pinErrTv.setVisibility(View.GONE);
            updatePinDots();
            return;
        }
        if (pinBuf.length() < 4) {
            pinBuf.append(k);
            if (pinErrTv != null) pinErrTv.setVisibility(View.GONE);
            updatePinDots();
            if (pinBuf.length() == 4) {
                if (PulseModes.checkPin(app, pinBuf.toString())) {
                    dismiss(false);
                } else {
                    pinBuf.setLength(0);
                    updatePinDots();
                    if (pinErrTv != null) pinErrTv.setVisibility(View.VISIBLE);
                }
            }
        }
    }

    private void updatePinDots() {
        if (pinDotsTv == null) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            if (i > 0) sb.append("  ");
            sb.append(i < pinBuf.length() ? "●" : "○");
        }
        pinDotsTv.setText(sb.toString());
    }

    private void renderStats() {
        if (statsTv != null) {
            statsTv.setText(String.format(Locale.US,
                    "Max Speed: %.0f km/h  ·  Distance: %.1f km  ·  Doors Opened: %d",
                    PulseModes.maxSpeedKmh, PulseModes.distanceKm, PulseModes.doorsOpened));
        }
        if (timerTv != null) {
            String rem = PulseModes.remainingTimerText();
            timerTv.setText(rem);
            timerTv.setVisibility(rem.isEmpty() ? View.GONE : View.VISIBLE);
        }
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        boolean acOn = t != null && t.acOn == 1;
        boolean synced = t != null && t.acSync == 1;
        if (acBtn != null) {
            acBtn.setText(acOn ? "A/C ON" : "A/C OFF");
            acBtn.setTextColor(acOn ? BrandConfig.ACCENT : BrandConfig.SUB);
            acBtn.setBackground(pill(acOn ? BrandConfig.ACCENT_DEEP : BrandConfig.RAISED, dp(10),
                    acOn ? BrandConfig.ACCENT : BrandConfig.LINE, dp(1)));
        }
        if (syncBtn != null) {
            syncBtn.setText(synced ? "Sync ON" : "Dual");
            syncBtn.setTextColor(synced ? BrandConfig.ACCENT : BrandConfig.SUB);
            syncBtn.setBackground(pill(synced ? BrandConfig.ACCENT_DEEP : BrandConfig.RAISED, dp(10),
                    synced ? BrandConfig.ACCENT : BrandConfig.LINE, dp(1)));
        }
        if (passTempTv != null) {
            int dep = t != null ? (synced && t.mainTemp > 0 ? t.mainTemp : t.deputyTemp) : 0;
            passTempTv.setText(PulseFeatures.acTempLabel(dep));
        }
        if (drvTempTv != null) {
            int main = t != null ? t.mainTemp : 0;
            drvTempTv.setText(PulseFeatures.acTempLabel(main));
        }
    }

    private void stepTemp(boolean driverSide, int delta) {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        int cur = 21;
        if (t != null) {
            int raw = driverSide ? t.mainTemp : t.deputyTemp;
            if (raw > 0) cur = raw;
        }
        int next = PulseFeatures.clampAcTemp(cur + delta);
        NagService.pulseSetAcTemp(app, driverSide, next);
        if (t != null) {
            if (driverSide) {
                t.mainTemp = next;
                if (t.acSync == 1) t.deputyTemp = next;
            } else {
                t.deputyTemp = next;
            }
        }
        renderStats();
    }

    private TextView chipBtn(String label, Runnable onClick) {
        TextView b = txt(label, 15, BrandConfig.TEXT, true);
        b.setBackground(pill(BrandConfig.RAISED, dp(10), BrandConfig.LINE, dp(1)));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private LinearLayout tempStepper(String label, TextView valTv, Runnable onDn, Runnable onUp) {
        LinearLayout box = new LinearLayout(app);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        TextView lbl = txt(label, 13, BrandConfig.SUB, true);
        lbl.setPadding(0, 0, dp(8), 0);
        box.addView(lbl);

        TextView dn = txt("−", 20, BrandConfig.TEXT, true);
        dn.setGravity(Gravity.CENTER);
        dn.setBackground(pill(BrandConfig.RAISED, dp(10), BrandConfig.LINE, dp(1)));
        dn.setClickable(true);
        dn.setOnClickListener(v -> onDn.run());
        box.addView(dn, new LinearLayout.LayoutParams(dp(44), dp(42)));

        valTv.setGravity(Gravity.CENTER);
        valTv.setMinWidth(dp(58));
        valTv.setPadding(dp(6), 0, dp(6), 0);
        box.addView(valTv);

        TextView up = txt("+", 20, BrandConfig.TEXT, true);
        up.setGravity(Gravity.CENTER);
        up.setBackground(pill(BrandConfig.RAISED, dp(10), BrandConfig.LINE, dp(1)));
        up.setClickable(true);
        up.setOnClickListener(v -> onUp.run());
        box.addView(up, new LinearLayout.LayoutParams(dp(44), dp(42)));
        return box;
    }

    private TextView txt(String s, int sp, int color, boolean bold) {
        TextView tv = new TextView(app);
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
        return Math.round(v * app.getResources().getDisplayMetrics().density);
    }
}
