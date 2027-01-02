package au.jaso.naglab;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Zero-key live weather client backed by Open-Meteo (https://open-meteo.com).
 * No API key required. Caches the latest reading + next 6 hourly forecasts for 20 min
 * in SharedPreferences so the Cockpit Hub top-bar pill renders instantly offline.
 */
final class OpenMeteoWeather {
    private static final String PREFS = "bydpulse_weather";
    private static final String KEY_JSON = "cache_json";
    private static final String KEY_AT = "cache_at";
    private static final long CACHE_MS = 20L * 60L * 1000L;
    private static final long MIN_RETRY_MS = 60L * 1000L;

    private static volatile boolean inFlight;
    private static volatile long lastTryMs;

    static final class Hour {
        final String time;
        final float tempC;
        final int code;
        final int rainPct;

        Hour(String time, float tempC, int code, int rainPct) {
            this.time = time;
            this.tempC = tempC;
            this.code = code;
            this.rainPct = rainPct;
        }
    }

    static final class Snapshot {
        final float tempC;
        final int code;
        final List<Hour> hours;

        Snapshot(float tempC, int code, List<Hour> hours) {
            this.tempC = tempC;
            this.code = code;
            this.hours = hours;
        }
    }

    private OpenMeteoWeather() {}

    static Snapshot cached(Context ctx) {
        try {
            String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, null);
            return raw == null ? null : parse(raw);
        } catch (Throwable t) {
            return null;
        }
    }

    static String pillText(Snapshot s) {
        if (s == null) return "—°";
        return iconFor(s.code) + " " + Math.round(s.tempC) + "°";
    }

    static String iconFor(int code) {
        if (code == 0) return "\u2600";        // sun
        if (code <= 2) return "\u26C5";        // partly cloudy
        if (code == 3) return "\u2601";        // cloudy
        if (code >= 45 && code <= 48) return "\uD83C\uDF2B"; // fog
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) return "\uD83C\uDF27"; // rain
        if ((code >= 71 && code <= 77) || (code >= 85 && code <= 86)) return "\u2744";       // snow
        if (code >= 95) return "\u26C8";       // thunderstorm
        return "\u2601";
    }

    static String labelFor(int code) {
        if (code == 0) return Words.t("pulse_weather_clear");
        if (code <= 2) return Words.t("pulse_weather_partly");
        if (code == 3) return Words.t("pulse_weather_cloudy");
        if (code >= 45 && code <= 48) return Words.t("pulse_weather_fog");
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) return Words.t("pulse_weather_rain");
        if ((code >= 71 && code <= 77) || (code >= 85 && code <= 86)) return Words.t("pulse_weather_snow");
        if (code >= 95) return Words.t("pulse_weather_storm");
        return Words.t("pulse_weather_cloudy");
    }

    static void refreshIfStale(final Context ctx, final Runnable onUpdated) {
        if (!NagService.weatherEnabled(ctx)) return;
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long at = p.getLong(KEY_AT, 0L);
        if (at > 0 && now - at < CACHE_MS) return;
        if (inFlight || now - lastTryMs < MIN_RETRY_MS) return;
        refreshNow(ctx, onUpdated);
    }

    static void refreshNow(final Context ctx, final Runnable onUpdated) {
        final Context app = ctx.getApplicationContext();
        final Location loc = lastLocation(app);
        if (loc == null) return;
        inFlight = true;
        lastTryMs = System.currentTimeMillis();
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String urlStr = String.format(Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                                + "&current=temperature_2m,weather_code"
                                + "&hourly=temperature_2m,weather_code,precipitation_probability"
                                + "&forecast_hours=8&timezone=auto",
                        loc.getLatitude(), loc.getLongitude());
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent", "BYDPulse-Weather/1.0");
                int code = conn.getResponseCode();
                if (code != 200) return;
                String body = readAll(conn.getInputStream());
                Snapshot snap = parse(body);
                if (snap == null) return;
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putString(KEY_JSON, body)
                        .putLong(KEY_AT, System.currentTimeMillis())
                        .apply();
                if (onUpdated != null) {
                    new Handler(Looper.getMainLooper()).post(onUpdated);
                }
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "weather: fetch failed: " + t.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
                inFlight = false;
            }
        }, "bydpulse-weather").start();
    }

    static void showForecastDialog(Context ctx) {
        Snapshot s = cached(ctx);
        String msg;
        if (s == null) {
            msg = lastLocation(ctx) == null
                    ? Words.t("pulse_weather_no_gps")
                    : Words.t("pulse_weather_loading");
            refreshNow(ctx, null);
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append(iconFor(s.code)).append("  ")
                    .append(Math.round(s.tempC)).append("°C  ·  ")
                    .append(labelFor(s.code)).append("\n\n");
            for (Hour h : s.hours) {
                sb.append(h.time).append("   ")
                        .append(iconFor(h.code)).append(" ")
                        .append(Math.round(h.tempC)).append("°C");
                if (h.rainPct > 0) sb.append("   (").append(h.rainPct).append("%)");
                sb.append('\n');
            }
            msg = sb.toString().trim();
        }
        new AlertDialog.Builder(ctx)
                .setTitle(Words.t("pulse_weather_forecast"))
                .setMessage(msg)
                .setPositiveButton(Words.t("pulse_common_close"), null)
                .show();
    }

    private static Snapshot parse(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONObject cur = root.optJSONObject("current");
            if (cur == null) return null;
            float temp = (float) cur.optDouble("temperature_2m", Double.NaN);
            if (Float.isNaN(temp)) return null;
            int wcode = cur.optInt("weather_code", 0);
            List<Hour> hours = new ArrayList<>();
            JSONObject hObj = root.optJSONObject("hourly");
            if (hObj != null) {
                JSONArray times = hObj.optJSONArray("time");
                JSONArray temps = hObj.optJSONArray("temperature_2m");
                JSONArray codes = hObj.optJSONArray("weather_code");
                JSONArray rains = hObj.optJSONArray("precipitation_probability");
                int n = times == null ? 0 : Math.min(6, times.length());
                for (int i = 0; i < n; i++) {
                    String rawT = times.optString(i, "");
                    int ti = rawT.indexOf('T');
                    String hhmm = ti >= 0 && rawT.length() >= ti + 6 ? rawT.substring(ti + 1, ti + 6) : rawT;
                    float ht = temps != null ? (float) temps.optDouble(i, temp) : temp;
                    int hc = codes != null ? codes.optInt(i, wcode) : wcode;
                    int hr = rains != null ? rains.optInt(i, 0) : 0;
                    hours.add(new Hour(hhmm, ht, hc, hr));
                }
            }
            return new Snapshot(temp, wcode, hours);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Location lastLocation(Context ctx) {
        try {
            LocationManager lm = ctx.getSystemService(LocationManager.class);
            if (lm == null) return null;
            Location best = null;
            String[] providers = {
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER
            };
            for (String p : providers) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (SecurityException ignored) {
                }
            }
            return best;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String readAll(InputStream in) throws Exception {
        try (InputStream s = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }
}
