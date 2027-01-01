package au.jaso.naglab;

/**
 * Version names the way this app and its GitHub tags write them: "0.8.5", "0.9.0-exp2", with or
 * without a leading "v". Pure Java, tested on the Mac.
 */
final class Version {
    private Version() {
    }

    /**
     * Negative when a is older than b, 0 when they are the same, positive when a is newer.
     * The numbers decide first, part by part (0.10 is newer than 0.9, 0.8.1 newer than 0.8).
     * With the same numbers, a plain release is newer than one with a suffix (0.9.0 comes after
     * 0.9.0-exp2), and two suffixes of the same kind go by their number (exp2 after exp1).
     */
    static int compare(String a, String b) {
        String[] pa = split(a), pb = split(b);
        String[] na = pa[0].split("\\."), nb = pb[0].split("\\.");
        for (int i = 0; i < Math.max(na.length, nb.length); i++) {
            int x = i < na.length ? num(na[i]) : 0, y = i < nb.length ? num(nb[i]) : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        String sa = pa[1], sb = pb[1];
        if (sa.isEmpty() || sb.isEmpty()) {
            return sa.isEmpty() == sb.isEmpty() ? 0 : sa.isEmpty() ? 1 : -1;
        }
        String wa = stripTrailingDigits(sa), wb = stripTrailingDigits(sb);
        if (!wa.equals(wb)) return wa.compareTo(wb) < 0 ? -1 : 1;
        return Integer.compare(num(sa.substring(wa.length())), num(sb.substring(wb.length())));
    }

    private static String stripTrailingDigits(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) >= '0' && s.charAt(end - 1) <= '9') end--;
        return s.substring(0, end);
    }

    /**
     * Which release to offer, from GitHub's release feed (releases.atom: one <link> per release,
     * its address ending in /releases/tag/TAG). Only those links count: the feed also carries
     * each release's notes, and a link in the notes to another release is not a release. The
     * newest one that is really newer than what is installed, whatever order they are listed
     * in. Pre-releases carry a suffix (v0.9.0-exp2) and are only offered to someone already on
     * a build with a suffix. Returns the tag, or null when there is nothing newer.
     */
    static String newest(String feed, String installed) {
        return newest(feed, installed, isPrerelease(installed));
    }

    /** A build with a suffix (0.10.0-exp3): its owner is on pre-releases unless they say otherwise. */
    static boolean isPrerelease(String installed) {
        return installed != null && installed.contains("-");
    }

    /** includePrereleases is the owner's "Include pre-releases" switch; it alone decides. */
    static String newest(String feed, String installed, boolean includePrereleases) {
        if (feed == null) return null;
        boolean experimental = includePrereleases;
        String best = null;
        int pos = 0;
        while (true) {
            int start = feed.indexOf("<link", pos);
            if (start < 0) break;
            int after = start + 5;
            if (after < feed.length()) {
                char c = feed.charAt(after);
                if (c != ' ' && c != '\t' && c != '\n' && c != '\r' && c != '/' && c != '>') {
                    pos = after;
                    continue;
                }
            }
            int end = feed.indexOf('>', after);
            if (end < 0) break;
            String tagEl = feed.substring(after, end);
            pos = end + 1;
            String tag = hrefTag(tagEl);
            if (tag == null) continue;
            if (tag.contains("-") && !experimental) continue;
            if (compare(tag, installed) <= 0) continue;
            if (best == null || compare(tag, best) > 0) best = tag;
        }
        return best;
    }

    private static String hrefTag(String attrs) {
        int idx = 0;
        while (true) {
            int h = attrs.indexOf("href=", idx);
            if (h < 0) return null;
            if (h > 0) {
                char prev = attrs.charAt(h - 1);
                if (Character.isLetterOrDigit(prev) || prev == '_') {
                    idx = h + 5;
                    continue;
                }
            }
            int qPos = h + 5;
            if (qPos >= attrs.length()) return null;
            char q = attrs.charAt(qPos);
            if (q != '"' && q != '\'') {
                idx = qPos;
                continue;
            }
            int qEnd = attrs.indexOf(q, qPos + 1);
            if (qEnd < 0) return null;
            String url = attrs.substring(qPos + 1, qEnd);
            int marker = url.indexOf("/releases/tag/");
            if (marker >= 0) {
                String rest = url.substring(marker + "/releases/tag/".length());
                if (!rest.isEmpty() && isValidTag(rest)) return rest;
            }
            idx = qEnd + 1;
        }
    }

    private static boolean isValidTag(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    private static final java.util.regex.Pattern TAG_LINK = java.util.regex.Pattern
            .compile("/releases/tag/([A-Za-z0-9._-]+)");

    /** GitHub's feed only lists the newest 10 releases: after 10 test builds the full release
     *  drops out of it, and someone on an older full release was offered nothing (19 Dec,
     *  0.10.18-exp10). True when the feed still has a full release in it. */
    static boolean hasFullRelease(String feed) {
        java.util.regex.Matcher m = TAG_LINK.matcher(feed == null ? "" : feed);
        while (m.find()) if (!m.group(1).contains("-")) return true;
        return false;
    }

    /** The tag in a ".../releases/tag/v0.10.17" address (where /releases/latest leads), or null. */
    static String tagOf(String url) {
        java.util.regex.Matcher m = TAG_LINK.matcher(url == null ? "" : url);
        return m.find() ? m.group(1) : null;
    }

    /** The feed with one more release in it, read the same way as the rest. */
    static String withRelease(String feed, String tag) {
        if (tag == null) return feed;
        return (feed == null ? "" : feed) + "\n<link rel=\"alternate\" href=\"/releases/tag/" + tag + "\"/>";
    }

    /** Extracts a 64-hex-char SHA-256 digest from a .sha256 file ("<hash>  filename" or bare hash),
     *  or null if missing/malformed. Pure Java so unit tests can verify checksum parsing. */
    static String parseSha256(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        int end = 0;
        while (end < s.length() && !Character.isWhitespace(s.charAt(end))) end++;
        if (end != 64) return null;
        StringBuilder out = new StringBuilder(64);
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') out.append(c);
            else if (c >= 'a' && c <= 'f') out.append(c);
            else if (c >= 'A' && c <= 'F') out.append((char) (c - 'A' + 'a'));
            else return null;
        }
        return out.toString();
    }

    /** {numbers, suffix} of "v0.9.0-exp2" = {"0.9.0", "exp2"}. */
    private static String[] split(String v) {
        v = v == null ? "" : v.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
        int d = v.indexOf('-');
        return d < 0 ? new String[]{v, ""} : new String[]{v.substring(0, d), v.substring(d + 1)};
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
