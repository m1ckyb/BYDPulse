package au.jaso.naglab;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Locale;

/**
 * Pure-Java ABRP (A Better Routeplanner) Iternio Telemetry API payload builder,
 * push-cadence planner, and local phone-to-car setup form parser.
 *
 * No Android imports — unit-tested in AbrpTelemetryTest.
 */
final class AbrpTelemetry {
    static final String ENDPOINT = "https://api.iternio.com/1/tlm/send";
    static final String DEFAULT_API_KEY = "32b2162f-9599-4647-8139-66e9f9528370";
    static final int SETUP_PORT = 8766;

    static final long DRIVING_MS = 10_000L;
    static final long CHARGING_MS = 30_000L;
    static final long PARKED_MS = 300_000L;

    private AbrpTelemetry() {
    }

    /** True when a telemetry push is due based on vehicle state and last push time. */
    static boolean shouldPush(long nowMs, long lastPushMs, float lastSoc, float curSoc,
                              boolean driving, boolean charging, boolean inFlight) {
        if (inFlight) return false;
        if (Float.isNaN(curSoc) || curSoc < 0f || curSoc > 100f) return false;
        if (lastPushMs <= 0L) return true;
        long elapsed = nowMs - lastPushMs;
        if (elapsed < 0L) return true;
        long interval = driving ? DRIVING_MS : (charging ? CHARGING_MS : PARKED_MS);
        if (elapsed >= interval) return true;
        // Also push early when SoC changes by >= 1% (at most once every 10 s)
        return !Float.isNaN(lastSoc) && Math.abs(curSoc - lastSoc) >= 1.0f && elapsed >= DRIVING_MS;
    }

    /** Builds the Iternio telemetry send URL with URL-encoded api_key and user token. */
    static String buildUrl(String apiKey, String token) {
        String key = (apiKey == null || apiKey.trim().isEmpty()) ? DEFAULT_API_KEY : apiKey.trim();
        String tok = token == null ? "" : token.trim();
        return ENDPOINT + "?api_key=" + urlEncode(key) + "&token=" + urlEncode(tok);
    }

    /**
     * Builds the JSON body {"tlm":{...}} following ABRP's convention:
     * - power: negative when charging into battery, positive when discharging/driving (negative for regen)
     * - Optional fields (ext_temp, batt_temp, odometer, lat/lon/elevation/heading) omitted when NaN/invalid.
     */
    static String buildJson(long utcSec, float soc, float powerKw, float speedKmh,
                            boolean charging, boolean dcfc, boolean parked,
                            float extTemp, float battTemp, float odoKm,
                            double lat, double lon, double elev, float heading) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"tlm\":{\"utc\":").append(utcSec);
        if (!Float.isNaN(soc) && soc >= 0f && soc <= 100f) {
            sb.append(",\"soc\":").append(fmt1(soc));
        }
        if (!Float.isNaN(powerKw) && !Float.isInfinite(powerKw)) {
            sb.append(",\"power\":").append(fmt2(powerKw));
        }
        if (!Float.isNaN(speedKmh) && speedKmh >= 0f && speedKmh < 400f) {
            sb.append(",\"speed\":").append(fmt1(speedKmh));
        }
        sb.append(",\"is_charging\":").append(charging ? "true" : "false");
        if (charging) {
            sb.append(",\"is_dcfc\":").append(dcfc ? "true" : "false");
        }
        sb.append(",\"is_parked\":").append(parked ? "true" : "false");
        if (!Float.isNaN(extTemp) && extTemp > -60f && extTemp < 85f) {
            sb.append(",\"ext_temp\":").append(fmt1(extTemp));
        }
        if (!Float.isNaN(battTemp) && battTemp > -60f && battTemp < 95f) {
            sb.append(",\"batt_temp\":").append(fmt1(battTemp));
        }
        if (!Float.isNaN(odoKm) && odoKm > 0f && odoKm < 2_000_000f) {
            sb.append(",\"odometer\":").append(fmt1(odoKm));
        }
        if (!Double.isNaN(lat) && !Double.isNaN(lon)
                && lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0
                && (Math.abs(lat) > 0.0001 || Math.abs(lon) > 0.0001)) {
            sb.append(",\"lat\":").append(String.format(Locale.US, "%.6f", lat));
            sb.append(",\"lon\":").append(String.format(Locale.US, "%.6f", lon));
            if (!Double.isNaN(elev) && elev > -500.0 && elev < 9000.0) {
                sb.append(",\"elevation\":").append(String.format(Locale.US, "%.1f", elev));
            }
            if (!Float.isNaN(heading) && heading >= 0f && heading <= 360f) {
                sb.append(",\"heading\":").append(fmt1(heading));
            }
        }
        sb.append("}}");
        return sb.toString();
    }

    /** True when ABRP's JSON response reports status == "ok". */
    static boolean parseStatus(String json) {
        if (json == null) return false;
        String compact = json.replace(" ", "");
        return compact.contains("\"status\":\"ok\"");
    }

    /** Masks a token for safe display/logging (never reveals the full secret). */
    static String maskToken(String token) {
        if (token == null) return "";
        String t = token.trim();
        if (t.isEmpty()) return "";
        if (t.length() <= 8) return "••••";
        return t.substring(0, 4) + "…" + t.substring(t.length() - 4);
    }

    /** Extracts a URL-encoded form field value from an application/x-www-form-urlencoded body. */
    static String parseFormField(String body, String key) {
        if (body == null || key == null || key.isEmpty()) return "";
        String[] pairs = body.split("&");
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String k = urlDecode(pair.substring(0, eq));
            if (key.equals(k)) {
                return urlDecode(pair.substring(eq + 1)).trim();
            }
        }
        return "";
    }

    /** Compact mobile-friendly HTML page served on the car's Wi-Fi IP for easy phone paste. */
    static String setupPageHtml(String maskedToken, String customApiKey, boolean saved) {
        String status = saved
                ? "<div class='ok'>Saved to BYD Pulse! You can close this page and tap Test Connection on the car screen.</div>"
                : "";
        String current = (maskedToken != null && !maskedToken.isEmpty())
                ? "<p class='sub'>Current token: <code>" + escHtml(maskedToken) + "</code></p>"
                : "<p class='sub'>No token saved yet.</p>";
        String keyVal = customApiKey == null ? "" : escHtml(customApiKey);
        return "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>BYD Pulse — ABRP Setup</title>"
                + "<style>"
                + "body{font-family:-apple-system,system-ui,sans-serif;background:#0b1120;color:#f1f5f9;margin:0;padding:20px;}"
                + ".card{max-width:460px;margin:0 auto;background:#111c33;border:1px solid #24344f;border-radius:16px;padding:20px;}"
                + "h1{font-size:20px;margin:0 0 6px;color:#38bdf8;}p.sub{color:#94a3b8;font-size:13px;margin:0 0 14px;}"
                + "label{display:block;font-size:13px;font-weight:600;margin:12px 0 6px;}"
                + "input{width:100%;box-sizing:border-box;padding:12px;border-radius:10px;border:1px solid #334155;background:#050812;color:#f1f5f9;font-size:15px;}"
                + "button{width:100%;margin-top:16px;padding:14px;border:0;border-radius:12px;background:#00f0ff;color:#050812;font-weight:700;font-size:15px;cursor:pointer;}"
                + ".ok{background:#0a261c;border:1px solid #10b981;color:#6ee7b7;padding:12px;border-radius:10px;margin-bottom:14px;font-size:14px;}"
                + "code{background:#050812;padding:2px 6px;border-radius:6px;}"
                + "</style></head><body><div class='card'>"
                + "<h1>BYD Pulse — ABRP Live Telemetry</h1>"
                + "<p class='sub'>Paste your ABRP Generic User Token from the ABRP app (Settings &rarr; Car &rarr; Live Data &rarr; Generic).</p>"
                + status + current
                + "<form method='POST' action='/abrp'>"
                + "<label for='token'>ABRP Generic User Token</label>"
                + "<input id='token' name='token' type='text' autocomplete='off' autocapitalize='off' spellcheck='false' placeholder='e.g. 12345678-abcd-...' required>"
                + "<label for='api_key'>Custom ABRP API Key (optional — leave blank for default)</label>"
                + "<input id='api_key' name='api_key' type='text' autocomplete='off' autocapitalize='off' spellcheck='false' value='" + keyVal + "' placeholder='Default community key'>"
                + "<button type='submit'>Save to Car</button>"
                + "</form></div></body></html>";
    }

    private static String escHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String fmt1(float v) {
        return String.format(Locale.US, "%.1f", v);
    }

    private static String fmt2(float v) {
        return String.format(Locale.US, "%.2f", v);
    }

    private static String urlEncode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }

    private static String urlDecode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
