package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Minimal, draggable floating "BYD Pulse" shortcut pill that appears ONLY when BYD's stock
 * home launcher is in the foreground (and hides automatically in BYD Pulse, CarPlay/AA, Maps,
 * or any other app).
 *
 * Built specifically for drivers who keep BYD's stock home screen as default so they don't have
 * to re-pin BYD Pulse to BYD's bottom dock bar after every APK update.
 */
final class PulseHomeButton {
    static final String KEY_ENABLED = "pulse_stock_home_btn";
    private static final String KEY_X = "pulse_stock_home_btn_x";
    private static final String KEY_Y = "pulse_stock_home_btn_y";

    private final Context app;
    private final WindowManager wm;
    private View view;
    private WindowManager.LayoutParams lp;
    private boolean attached;
    private String lastFront;
    private java.util.Set<String> lastOemHomes;

    PulseHomeButton(Context c) {
        this.app = c.getApplicationContext();
        this.wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    }

    /** Pure-Java visibility rule (unit-tested in HomeGuardTest). */
    static boolean shouldShow(boolean enabled, String frontPkg,
                              java.util.Set<String> oemHomePkgs, String myPkg) {
        return HomeGuard.stockHomeButtonShouldShow(enabled, frontPkg, oemHomePkgs, myPkg);
    }

    static boolean isEnabled(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, on).apply();
    }

    /** Called from NagService on the main thread when the foreground app changes. */
    void front(String frontPkg, java.util.Set<String> oemHomePkgs) {
        lastFront = frontPkg;
        lastOemHomes = oemHomePkgs;
        sync();
    }

    /** Show or hide the pill on the main thread according to current prefs and foreground state. */
    void sync() {
        java.util.Set<String> oem = lastOemHomes != null ? lastOemHomes : LauncherStore.oemHomePackages(app);
        boolean show = QuickButton.allowed(app)
                && shouldShow(isEnabled(app), lastFront, oem, app.getPackageName());
        if (show) showView();
        else hide();
    }

    void hide() {
        if (!attached || view == null || wm == null) return;
        try {
            wm.removeViewImmediate(view);
        } catch (Throwable ignored) {
        }
        attached = false;
    }

    private void showView() {
        if (attached || wm == null) return;
        try {
            if (view == null) view = buildPill();
            if (lp == null) {
                int type = Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE;
                lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.START;
                SharedPreferences p = app.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
                int dmW = app.getResources().getDisplayMetrics().widthPixels;
                int dmH = app.getResources().getDisplayMetrics().heightPixels;
                boolean lhd = LiveActivity.sideLeft(app);
                int defX = lhd ? dp(24) : Math.max(dp(24), dmW - dp(188));
                int defY = Math.max(dp(64), dmH - dp(156));
                lp.x = p.getInt(KEY_X, defX);
                lp.y = p.getInt(KEY_Y, defY);
            }
            wm.addView(view, lp);
            attached = true;
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "pulse-home-btn: addView failed: " + t.getMessage());
            attached = false;
        }
    }

    private View buildPill() {
        LinearLayout pill = new LinearLayout(app);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(11), dp(18), dp(11));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));
        bg.setColor(BrandConfig.isLight ? 0xF0FFFFFF : 0xEB0F172A);
        bg.setStroke(dp(1.5f), BrandConfig.ACCENT);
        pill.setBackground(bg);
        pill.setElevation(dp(8));

        TextView dot = new TextView(app);
        dot.setText("⚡");
        dot.setTextSize(15);
        dot.setTextColor(BrandConfig.ACCENT);
        dot.setPadding(0, 0, dp(7), 0);
        pill.addView(dot);

        TextView lbl = new TextView(app);
        lbl.setText("BYD Pulse");
        lbl.setTextSize(14);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        lbl.setTextColor(BrandConfig.isLight ? 0xFF0F172A : 0xFFF1F5F9);
        pill.addView(lbl);

        final int slop = dp(10);
        pill.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float downX, downY;
            private boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (lp == null || wm == null) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = lp.x;
                        startY = lp.y;
                        downX = e.getRawX();
                        downY = e.getRawY();
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(e.getRawX() - downX);
                        int dy = Math.round(e.getRawY() - downY);
                        if (!dragged && (Math.abs(dx) > slop || Math.abs(dy) > slop)) dragged = true;
                        if (dragged) {
                            lp.x = Math.max(0, startX + dx);
                            lp.y = Math.max(0, startY + dy);
                            try {
                                wm.updateViewLayout(v, lp);
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragged) {
                            app.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                                    .putInt(KEY_X, lp.x).putInt(KEY_Y, lp.y).apply();
                        } else {
                            openPulse();
                        }
                        return true;
                }
                return false;
            }
        });
        return pill;
    }

    private void openPulse() {
        try {
            Intent i = new Intent(app, LauncherActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            app.startActivity(i);
            hide();
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "pulse-home-btn: launch failed: " + t.getMessage());
        }
    }

    private int dp(float v) {
        return Math.round(v * app.getResources().getDisplayMetrics().density);
    }
}
