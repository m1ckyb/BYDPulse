package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.Locale;

/**
 * Crisp Cyber-Obsidian vector icons for the Beta Launcher v2 floating glass dock.
 *
 * Replaces BYD's mismatched white-box OEM icons (Settings, A/C, My Car, Browser, Radio, Phone,
 * Who's Driving?) with uniform translucent cyan/slate automotive vector icons, while letting
 * 3rd-party apps (Android Auto, Waze, Spotify, YouTube, etc.) keep their real app icons.
 */
final class LauncherDockIcons {
    static final int NONE = 0;
    static final int APPS = 1;
    static final int PULSE_WAVE = 2;
    static final int SETTINGS = 3;
    static final int AC = 4;
    static final int MY_CAR = 5;
    static final int BROWSER = 6;
    static final int RADIO = 7;
    static final int PHONE = 8;
    static final int DRIVERS = 9;

    private LauncherDockIcons() {}

    /** Match a pinned dock entry to a clean vector icon, or NONE to keep the real 3rd-party app icon. */
    static int match(String pkg, String label) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        String l = label == null ? "" : label.toLowerCase(Locale.ROOT).trim();

        if (p.contains("bydpulse.driver") || p.contains("naglab.driver")
                || l.contains("who's driving") || l.equals("drivers") || l.equals("driver")) {
            return DRIVERS;
        }
        if (p.equals("com.android.settings") || p.endsWith(".settings") || l.equals("settings")) {
            return SETTINGS;
        }
        if (p.contains(".ac") || p.contains("aircondition") || p.contains("hvac")
                || l.equals("a/c") || l.equals("ac") || l.equals("climate")) {
            return AC;
        }
        if (p.contains("carsettings") || p.contains("byd.car") || p.contains("vehicle")
                || l.equals("my car") || l.equals("vehicle")) {
            return MY_CAR;
        }
        if (p.contains("browser") || l.equals("browser")) {
            return BROWSER;
        }
        if (p.contains("radio") || p.contains("fmradio") || l.equals("radio")) {
            return RADIO;
        }
        if (p.equals(LauncherStore.VIRTUAL_FAV_CONTACTS)
                || p.startsWith(LauncherStore.VIRTUAL_FAV_CALL_PREFIX)
                || p.contains("dialer") || p.contains("btphone")
                || l.equals("phone") || l.equals("fav contacts")) {
            return PHONE;
        }
        return NONE;
    }

    static final class GlyphView extends View {
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlyphView(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float u = Math.min(w, h) / 24f;
            float cx = w * 0.5f, cy = h * 0.5f;
            p.setStrokeWidth(Math.max(2f, 1.9f * u));
            Path path = new Path();

            switch (kind) {
                case APPS: {
                    float s = 6.2f * u, g = 2.0f * u, r = 1.6f * u;
                    c.drawRoundRect(new RectF(cx - g - s, cy - g - s, cx - g, cy - g), r, r, p);
                    c.drawRoundRect(new RectF(cx + g, cy - g - s, cx + g + s, cy - g), r, r, p);
                    c.drawRoundRect(new RectF(cx - g - s, cy + g, cx - g, cy + g + s), r, r, p);
                    c.drawRoundRect(new RectF(cx + g, cy + g, cx + g + s, cy + g + s), r, r, p);
                    break;
                }
                case PULSE_WAVE:
                    path.moveTo(cx - 10 * u, cy);
                    path.lineTo(cx - 5 * u, cy);
                    path.lineTo(cx - 2 * u, cy - 8 * u);
                    path.lineTo(cx + 2 * u, cy + 8 * u);
                    path.lineTo(cx + 5 * u, cy);
                    path.lineTo(cx + 10 * u, cy);
                    c.drawPath(path, p);
                    break;
                case SETTINGS:
                    c.drawCircle(cx, cy, 4.0f * u, p);
                    for (int deg = 0; deg < 360; deg += 45) {
                        double rad = Math.toRadians(deg);
                        c.drawLine(cx + (float) (Math.cos(rad) * 6.5f * u), cy + (float) (Math.sin(rad) * 6.5f * u),
                                cx + (float) (Math.cos(rad) * 9.3f * u), cy + (float) (Math.sin(rad) * 9.3f * u), p);
                    }
                    break;
                case AC:
                    // Crisp climate snowflake / fan blades
                    for (int deg = 0; deg < 180; deg += 60) {
                        double rad = Math.toRadians(deg);
                        float dx = (float) (Math.cos(rad) * 8.5f * u);
                        float dy = (float) (Math.sin(rad) * 8.5f * u);
                        c.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, p);
                    }
                    c.drawCircle(cx, cy, 2.6f * u, p);
                    break;
                case MY_CAR:
                    c.drawRoundRect(new RectF(cx - 8.5f * u, cy - 2f * u, cx + 8.5f * u, cy + 5.5f * u), 2.5f * u, 2.5f * u, p);
                    path.moveTo(cx - 6f * u, cy - 2f * u);
                    path.lineTo(cx - 3.5f * u, cy - 7f * u);
                    path.lineTo(cx + 3.5f * u, cy - 7f * u);
                    path.lineTo(cx + 6f * u, cy - 2f * u);
                    c.drawPath(path, p);
                    c.drawCircle(cx - 4.5f * u, cy + 6.2f * u, 1.8f * u, p);
                    c.drawCircle(cx + 4.5f * u, cy + 6.2f * u, 1.8f * u, p);
                    break;
                case BROWSER:
                    c.drawCircle(cx, cy, 8.5f * u, p);
                    c.drawOval(new RectF(cx - 4.2f * u, cy - 8.5f * u, cx + 4.2f * u, cy + 8.5f * u), p);
                    c.drawLine(cx - 8.2f * u, cy, cx + 8.2f * u, cy, p);
                    break;
                case RADIO:
                    c.drawCircle(cx, cy + 2.5f * u, 2.2f * u, p);
                    c.drawArc(new RectF(cx - 5.5f * u, cy - 3f * u, cx + 5.5f * u, cy + 8f * u), 210, 120, false, p);
                    c.drawArc(new RectF(cx - 9f * u, cy - 6.5f * u, cx + 9f * u, cy + 11.5f * u), 210, 120, false, p);
                    break;
                case PHONE:
                    path.moveTo(cx - 6.5f * u, cy - 7f * u);
                    path.quadTo(cx - 8f * u, cy + 2f * u, cx + 7f * u, cy + 7.5f * u);
                    c.drawPath(path, p);
                    c.drawCircle(cx - 6f * u, cy - 6.5f * u, 2.2f * u, p);
                    c.drawCircle(cx + 6.5f * u, cy + 6.5f * u, 2.2f * u, p);
                    break;
                case DRIVERS:
                    c.drawCircle(cx, cy - 4.2f * u, 3.6f * u, p);
                    path.moveTo(cx - 7.5f * u, cy + 8f * u);
                    path.quadTo(cx - 7.5f * u, cy + 1.5f * u, cx, cy + 1.5f * u);
                    path.quadTo(cx + 7.5f * u, cy + 1.5f * u, cx + 7.5f * u, cy + 8f * u);
                    c.drawPath(path, p);
                    break;
            }
        }
    }
}
