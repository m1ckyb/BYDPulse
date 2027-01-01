package au.jaso.naglab;

/** Pure-Java unit tests for AbrpTelemetry (ABRP payload builder, cadence, and local QR setup form). */
public final class AbrpTelemetryTest {
    private static int fails;

    public static void main(String[] args) {
        // 1. Driving payload with GPS + temps + odometer
        String drv = AbrpTelemetry.buildJson(1767225600L, 78.5f, 18.25f, 82.4f,
                false, false, false, 24.5f, 29.0f, 14520.3f,
                -27.470500, 153.026000, 42.5, 180.0f);
        has(drv, "\"utc\":1767225600");
        has(drv, "\"soc\":78.5");
        has(drv, "\"power\":18.25");
        has(drv, "\"speed\":82.4");
        has(drv, "\"is_charging\":false");
        has(drv, "\"is_parked\":false");
        has(drv, "\"ext_temp\":24.5");
        has(drv, "\"batt_temp\":29.0");
        has(drv, "\"odometer\":14520.3");
        has(drv, "\"lat\":-27.470500");
        has(drv, "\"lon\":153.026000");
        has(drv, "\"elevation\":42.5");
        has(drv, "\"heading\":180.0");
        lacks(drv, "\"is_dcfc\"");

        // 2. DC fast charging payload (negative power, is_dcfc true, no GPS)
        String chg = AbrpTelemetry.buildJson(1767225600L, 42.0f, -112.40f, 0.0f,
                true, true, true, Float.NaN, Float.NaN, Float.NaN,
                Double.NaN, Double.NaN, Double.NaN, Float.NaN);
        has(chg, "\"power\":-112.40");
        has(chg, "\"is_charging\":true");
        has(chg, "\"is_dcfc\":true");
        has(chg, "\"is_parked\":true");
        lacks(chg, "\"lat\"");
        lacks(chg, "\"ext_temp\"");
        lacks(chg, "\"odometer\"");

        // 3. Push cadence rules
        eq(AbrpTelemetry.shouldPush(10_000, 0, Float.NaN, 80f, true, false, false), true);
        eq(AbrpTelemetry.shouldPush(10_000, 0, Float.NaN, 80f, true, false, true), false); // inFlight
        eq(AbrpTelemetry.shouldPush(10_000, 0, Float.NaN, Float.NaN, true, false, false), false); // bad SoC
        eq(AbrpTelemetry.shouldPush(15_000, 10_000, 80f, 80f, true, false, false), false); // 5s < 10s driving
        eq(AbrpTelemetry.shouldPush(20_000, 10_000, 80f, 80f, true, false, false), true);  // 10s driving
        eq(AbrpTelemetry.shouldPush(25_000, 10_000, 80f, 80f, false, true, false), false); // 15s < 30s charging
        eq(AbrpTelemetry.shouldPush(40_000, 10_000, 80f, 80f, false, true, false), true);  // 30s charging
        eq(AbrpTelemetry.shouldPush(60_000, 10_000, 80f, 80f, false, false, false), false); // 50s < 5m parked
        eq(AbrpTelemetry.shouldPush(60_000, 10_000, 80f, 79f, false, false, false), true);  // >=1% SoC drop pushes early
        eq(AbrpTelemetry.shouldPush(310_000, 10_000, 80f, 80f, false, false, false), true); // 5m parked

        // 4. URL building, status parsing, token masking
        String urlDefault = AbrpTelemetry.buildUrl("", "my-tok-123");
        has(urlDefault, "api_key=" + AbrpTelemetry.DEFAULT_API_KEY);
        has(urlDefault, "token=my-tok-123");
        String urlCustom = AbrpTelemetry.buildUrl("custom-key", "tok+1");
        has(urlCustom, "api_key=custom-key");
        has(urlCustom, "token=tok%2B1");

        eq(AbrpTelemetry.parseStatus("{\"status\":\"ok\"}"), true);
        eq(AbrpTelemetry.parseStatus("{\"status\": \"ok\", \"result\": {}}"), true);
        eq(AbrpTelemetry.parseStatus("{\"status\":\"error\"}"), false);
        eq(AbrpTelemetry.parseStatus(null), false);

        eq(AbrpTelemetry.maskToken("12345678-abcd-efgh-ijkl"), "1234…ijkl");
        eq(AbrpTelemetry.maskToken("short"), "••••");
        eq(AbrpTelemetry.maskToken(""), "");

        // 5. Local phone-to-car setup form parser & HTML
        String form = "token=12345678-abcd-9999&api_key=custom%2Dkey+1";
        eq(AbrpTelemetry.parseFormField(form, "token"), "12345678-abcd-9999");
        eq(AbrpTelemetry.parseFormField(form, "api_key"), "custom-key 1");
        eq(AbrpTelemetry.parseFormField(form, "missing"), "");

        String html = AbrpTelemetry.setupPageHtml("1234…9999", "", true);
        has(html, "Saved to BYD Pulse");
        has(html, "1234…9999");
        has(html, "action='/abrp'");

        if (fails > 0) {
            System.out.println("AbrpTelemetryTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("AbrpTelemetryTest: ok");
    }

    private static void eq(Object got, Object want) {
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }

    private static void has(String s, String sub) {
        if (s == null || !s.contains(sub)) {
            fails++;
            System.out.println("FAIL expected '" + sub + "' in " + s);
        }
    }

    private static void lacks(String s, String sub) {
        if (s != null && s.contains(sub)) {
            fails++;
            System.out.println("FAIL did not expect '" + sub + "' in " + s);
        }
    }
}
