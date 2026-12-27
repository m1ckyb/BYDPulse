package au.jaso.naglab;

/**
 * Pure-Java registry of NSW Average Speed (Point-to-Point) Camera corridors (both All-Vehicle and
 * Heavy-Vehicle zones, bidirectional) plus geodesic math helpers.
 *
 * Gantry coordinates are sourced from OpenStreetMap (OSM) NSW average-speed / Safe-T-Cam gantries
 * and Sydney motorway tunnel portals, cross-checked against Transport for NSW enforcement lengths.
 */
final class AvgSpeedZones {

    static final class Zone {
        final String id;
        final String road;
        final String endAName;
        final String endBName;
        final int limitKmh;
        final double distanceKm;
        final double latA, lonA;
        final double latB, lonB;
        final boolean allVehicles;
        final boolean bidirectional;

        Zone(String id, String road, String endAName, String endBName,
             int limitKmh, double distanceKm,
             double latA, double lonA, double latB, double lonB,
             boolean allVehicles) {
            this(id, road, endAName, endBName, limitKmh, distanceKm,
                    latA, lonA, latB, lonB, allVehicles, true);
        }

        Zone(String id, String road, String endAName, String endBName,
             int limitKmh, double distanceKm,
             double latA, double lonA, double latB, double lonB,
             boolean allVehicles, boolean bidirectional) {
            this.id = id;
            this.road = road;
            this.endAName = endAName;
            this.endBName = endBName;
            this.limitKmh = limitKmh;
            this.distanceKm = distanceKm;
            this.latA = latA;
            this.lonA = lonA;
            this.latB = latB;
            this.lonB = lonB;
            this.allVehicles = allVehicles;
            this.bidirectional = bidirectional;
        }

        String label(boolean aToB) {
            return road + ": " + (aToB ? (endAName + " → " + endBName) : (endBName + " → " + endAName));
        }

        double entryLat(boolean aToB) { return aToB ? latA : latB; }
        double entryLon(boolean aToB) { return aToB ? lonA : lonB; }
        double exitLat(boolean aToB)  { return aToB ? latB : latA; }
        double exitLon(boolean aToB)  { return aToB ? lonB : lonA; }

        double corridorBearing(boolean aToB) {
            return aToB ? bearingDeg(latA, lonA, latB, lonB) : bearingDeg(latB, lonB, latA, lonA);
        }
    }

    /** All built-in NSW, ACT & VIC Average Speed Camera corridors (37 corridors / 73 directional zones). */
    static final Zone[] NSW = {
            // --- Major Light + Heavy Vehicle Regional Corridors ---
            new Zone("pac_kew_lake_innes", "Pacific Hwy", "Kew", "Lake Innes",
                    110, 15.0, -31.617204, 152.727640, -31.515619, 152.794838, true),
            new Zone("hume_gundagai_coolac", "Hume Hwy", "Gundagai", "Coolac",
                    110, 16.0, -35.007644, 148.111319, -34.905773, 148.185100, true),
            new Zone("act_hindmarsh_dr", "Hindmarsh Dr (ACT)", "Yamba Dr", "Dalrymple St",
                    80, 2.5, -35.346800, 149.108500, -35.344300, 149.135500, true),
            new Zone("picton_rd_wilton_cataract", "Picton Rd", "Picton / Wilton", "Wollongong / Cataract",
                    100, 17.0, -34.272523, 150.714084, -34.373065, 150.829590, false),

            // --- Sydney Motorway Tunnels (All Vehicles, 80 km/h — tunnel-safe odometer tracking) ---
            new Zone("syd_northconnex", "NorthConnex", "West Pennant Hills", "Wahroonga",
                    80, 9.0, -33.759423, 151.046626, -33.711614, 151.115387, true),
            new Zone("syd_m4_east", "M4 East Tunnel", "Homebush", "Haberfield",
                    80, 6.5, -33.861273, 151.080958, -33.879532, 151.160493, true),
            new Zone("syd_m5_east", "M5 East Tunnel", "Kingsgrove", "Arncliffe",
                    80, 4.0, -33.937833, 151.115000, -33.937833, 151.153054, true),
            new Zone("syd_m8", "M8 Tunnel", "Kingsgrove", "St Peters",
                    80, 9.0, -33.937200, 151.106000, -33.912500, 151.179500, true),
            new Zone("syd_m4_m8_link", "M4-M8 Link Tunnel", "Haberfield", "St Peters",
                    80, 7.5, -33.879532, 151.160493, -33.912500, 151.179500, true),

            // --- Regional NSW Highway Corridors (Heavy & Dual-Enforcement) ---
            new Zone("hume_coolac_bowning", "Hume Hwy", "Coolac", "Bowning",
                    110, 72.0, -34.905773, 148.185100, -34.790991, 148.863515, false),
            new Zone("hume_goulburn_marulan", "Hume Hwy", "Goulburn", "Marulan",
                    110, 23.0, -34.821166, 149.599584, -34.704587, 150.014940, false),
            new Zone("pac_nabiac_kiwarrak", "Pacific Hwy", "Nabiac", "Kiwarrak",
                    110, 16.5, -31.968441, 152.464033, -31.860662, 152.600385, false),
            new Zone("pac_lake_innes_telegraph", "Pacific Hwy", "Lake Innes", "Telegraph Point",
                    110, 14.5, -31.515619, 152.794838, -31.385236, 152.806771, false),
            new Zone("pac_telegraph_kempsey", "Pacific Hwy", "Telegraph Point", "Kempsey",
                    110, 34.0, -31.385236, 152.806771, -31.085298, 152.871660, false),
            new Zone("pac_ballina_wardell", "Pacific Mwy", "Ballina", "Wardell",
                    110, 9.5, -28.834940, 153.528296, -28.900092, 153.480274, false),
            new Zone("gwh_victoria_pass", "Great Western Hwy", "Mt Victoria", "Victoria Pass",
                    60, 2.0, -33.582770, 150.240400, -33.579900, 150.222775, false),
            new Zone("gwh_mt_vic_hartley", "Great Western Hwy", "Mt Victoria", "Hartley",
                    80, 10.0, -33.582953, 150.240687, -33.530793, 150.153765, false),
            new Zone("gwh_hartley_lithgow", "Great Western Hwy", "Hartley", "Marrangaroo",
                    100, 24.0, -33.530793, 150.153765, -33.437058, 149.928255, false),
            new Zone("gwh_marrangaroo_raglan", "Great Western Hwy", "Marrangaroo", "Raglan",
                    100, 26.0, -33.437058, 149.928255, -33.424190, 149.665210, false),
            new Zone("neh_muswellbrook_aberdeen", "New England Hwy", "Muswellbrook", "Aberdeen",
                    100, 7.0, -32.237580, 150.903050, -32.179170, 150.889880, false),
            new Zone("neh_muswellbrook_singleton", "New England Hwy", "Muswellbrook", "Singleton",
                    100, 32.0, -32.300721, 150.932513, -32.532158, 151.139254, false),
            new Zone("neh_singleton_belford", "New England Hwy", "Singleton", "Belford",
                    100, 18.5, -32.532158, 151.139254, -32.653329, 151.273119, false),
            new Zone("mitchell_molong_cundumbul", "Mitchell Hwy", "Molong", "Cundumbul",
                    100, 25.0, -33.052450, 148.862250, -32.829780, 148.905210, false),
            new Zone("newell_eumungerie_gilgandra", "Newell Hwy", "Eumungerie", "Gilgandra",
                    110, 29.0, -31.995290, 148.579670, -31.748430, 148.641060, false),
            new Zone("newell_wyalong_forbes", "Newell Hwy", "West Wyalong", "Forbes",
                    110, 92.0, -33.924150, 147.258680, -33.410140, 147.969310, false),
            new Zone("golden_merriwa_sandy_hollow", "Golden Hwy", "Merriwa", "Sandy Hollow",
                    100, 26.0, -32.156161, 150.393012, -32.326897, 150.538042, false),
            new Zone("federal_goulburn_collector", "Federal Hwy", "Goulburn", "Collector",
                    110, 18.0, -34.821170, 149.599580, -34.912800, 149.442430, false, false),
            new Zone("gwydir_inverell_glen_innes", "Gwydir Hwy", "Inverell", "Glen Innes",
                    100, 56.0, -29.776980, 151.170370, -29.730160, 151.699380, false),
            new Zone("oxley_gunnedah_somerton", "Oxley Hwy", "Gunnedah", "Somerton",
                    100, 44.0, -30.979305, 150.307971, -30.984828, 150.768041, false),
            new Zone("oxley_somerton_tamworth", "Oxley Hwy", "Somerton", "Tamworth",
                    100, 11.5, -30.984828, 150.768041, -31.064032, 150.833264, false),
            new Zone("monaro_bredbo_cooma", "Monaro Hwy", "Bredbo", "Cooma",
                    100, 26.5, -35.975573, 149.138248, -36.210874, 149.155079, false),

            // --- Victoria Point-to-Point Corridors (All Vehicles) ---
            new Zone("vic_hume_craigieburn_donnybrook", "Hume Fwy (VIC)", "Craigieburn", "Donnybrook",
                    100, 7.5, -37.634570, 144.993380, -37.584304, 144.944210, true),
            new Zone("vic_hume_donnybrook_wallan", "Hume Fwy (VIC)", "Donnybrook", "Wallan",
                    110, 14.5, -37.584304, 144.944210, -37.460482, 144.972202, true),
            new Zone("vic_hume_wallan_wandong", "Hume Fwy (VIC)", "Wallan", "Wandong",
                    110, 6.5, -37.460482, 144.972202, -37.410562, 145.005460, true),
            new Zone("vic_hume_wandong_broadford", "Hume Fwy (VIC)", "Wandong", "Broadford",
                    110, 24.0, -37.410562, 145.005460, -37.207620, 145.068700, true),
            new Zone("vic_penlink_frankston_baxter", "Peninsula Link (VIC)", "Frankston", "Baxter",
                    100, 12.0, -38.113625, 145.164563, -38.216490, 145.129203, true),
            new Zone("vic_penlink_baxter_mt_martha", "Peninsula Link (VIC)", "Baxter", "Mt Martha",
                    100, 8.0, -38.216490, 145.129203, -38.270645, 145.070895, true),
    };

    private static final double EARTH_RADIUS_M = 6_371_000.0;

    private AvgSpeedZones() {
    }

    /** Great-circle distance in metres between two WGS-84 points. */
    static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(rLat1) * Math.cos(rLat2)
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        return EARTH_RADIUS_M * c;
    }

    /** Initial compass bearing (0..360 deg, clockwise from true north) from point 1 to point 2. */
    static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(rLat2);
        double x = Math.cos(rLat1) * Math.sin(rLat2)
                - Math.sin(rLat1) * Math.cos(rLat2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    /** Smallest absolute angular difference between two compass headings in degrees (0..180). */
    static double angleDiffDeg(double a, double b) {
        double d = Math.abs(a - b) % 360.0;
        return d > 180.0 ? 360.0 - d : d;
    }

    /** Short diagnostic label for the nearest entry gantry to (lat, lon). */
    static String nearestSummary(double lat, double lon) {
        Zone best = null;
        double bestM = Double.MAX_VALUE;
        for (Zone z : NSW) {
            double dA = haversineMeters(lat, lon, z.latA, z.lonA);
            if (dA < bestM) { bestM = dA; best = z; }
            if (z.bidirectional) {
                double dB = haversineMeters(lat, lon, z.latB, z.lonB);
                if (dB < bestM) { bestM = dB; best = z; }
            }
        }
        if (best == null) return "none";
        String dist = bestM < 1000.0
                ? (Math.round(bestM) + " m")
                : String.format(java.util.Locale.US, "%.1f km", bestM / 1000.0);
        return best.road + " (" + dist + ")";
    }
}
