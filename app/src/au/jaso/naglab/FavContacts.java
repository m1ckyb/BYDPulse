package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java model and persistence codec for Per-Driver Bluetooth Favourite Contacts.
 *
 * Stored per driver in SharedPreferences under {@code fav_contacts_1} / {@code fav_contacts_2}
 * as newline-separated {@code name\tnumber} records so switching drivers automatically switches
 * the quick-call favourites list.
 */
final class FavContacts {
    static final String KEY_PREFIX = "fav_contacts_";
    static final int MAX_FAVS = 12;

    /** High-contrast automotive avatar palette for initials badges. */
    private static final int[] AVATAR_PALETTE = {
            0xFF0EA5E9, // sky cyan
            0xFF10B981, // emerald
            0xFFF59E0B, // amber
            0xFF8B5CF6, // violet
            0xFFEC4899, // rose
            0xFF06B6D4, // teal
            0xFFF97316, // orange
            0xFF3B82F6, // cobalt
    };

    static final class Contact {
        final String name;
        final String number;

        Contact(String name, String number) {
            this.name = name;
            this.number = number;
        }
    }

    private FavContacts() {
    }

    static String prefKey(int driver) {
        int d = driver == 2 ? 2 : 1;
        return KEY_PREFIX + d;
    }

    static String sanitizeField(String raw) {
        if (raw == null) return "";
        return raw.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }

    /**
     * Normalise a phone number for {@code tel:} URI dialing and duplicate matching.
     * Keeps a single leading '+' (international prefix) and ASCII digits 0-9.
     */
    static String cleanNumber(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                out.append(c);
            } else if (c == '+' && out.length() == 0) {
                out.append('+');
            }
        }
        return out.toString();
    }

    static boolean isDialable(String raw) {
        String c = cleanNumber(raw);
        int digits = c.startsWith("+") ? c.length() - 1 : c.length();
        return digits >= 2;
    }

    /**
     * Split a raw BYD Bluetooth phonebook number field that may contain multiple numbers
     * concatenated with "and" (e.g. "0412345678and0498765432") or standard delimiters
     * (comma, semicolon, pipe, slash, newline). Returns deduplicated dialable numbers.
     */
    static List<String> splitNumbers(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        String s = sanitizeField(raw);
        if (s.isEmpty()) return out;
        String[] parts = s.split("(?i)\\band\\b|(?i)(?<=\\d)and(?=[+\\d])|[,;|/]+");
        List<String> seen = new ArrayList<>();
        for (String p : parts) {
            String trimmed = p.trim();
            if (!isDialable(trimmed)) continue;
            String clean = cleanNumber(trimmed);
            if (!seen.contains(clean)) {
                seen.add(clean);
                out.add(trimmed);
            }
        }
        return out;
    }

    static List<Contact> parse(String raw) {
        List<Contact> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        String[] lines = raw.split("\n");
        for (String line : lines) {
            if (line == null || line.trim().isEmpty()) continue;
            int tab = line.indexOf('\t');
            if (tab < 0) continue;
            String name = sanitizeField(line.substring(0, tab));
            String num = sanitizeField(line.substring(tab + 1));
            if (num.isEmpty() || !isDialable(num)) continue;
            if (name.isEmpty()) name = num;
            out.add(new Contact(name, num));
            if (out.size() >= MAX_FAVS) break;
        }
        return out;
    }

    static String serialize(List<Contact> list) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (Contact c : list) {
            if (c == null) continue;
            String num = sanitizeField(c.number);
            if (!isDialable(num)) continue;
            String name = sanitizeField(c.name);
            if (name.isEmpty()) name = num;
            if (count > 0) sb.append('\n');
            sb.append(name).append('\t').append(num);
            count++;
            if (count >= MAX_FAVS) break;
        }
        return sb.toString();
    }

    /**
     * Adds a contact to a mutable list, deduplicating by cleaned phone number and capping at MAX_FAVS.
     * Returns true if added, false if invalid, duplicate, or list is already full.
     */
    static boolean add(List<Contact> list, String rawName, String rawNumber) {
        if (list == null) return false;
        String num = sanitizeField(rawNumber);
        if (!isDialable(num)) return false;
        String cleanNew = cleanNumber(num);
        for (Contact existing : list) {
            if (existing != null && cleanNew.equals(cleanNumber(existing.number))) {
                return false;
            }
        }
        if (list.size() >= MAX_FAVS) return false;
        String name = sanitizeField(rawName);
        if (name.isEmpty()) name = num;
        list.add(new Contact(name, num));
        return true;
    }

    static boolean remove(List<Contact> list, int index) {
        if (list == null || index < 0 || index >= list.size()) return false;
        list.remove(index);
        return true;
    }

    /** Find a contact in the list matching a cleaned phone number, or null. */
    static Contact findByCleanNumber(List<Contact> list, String cleanNum) {
        if (list == null || cleanNum == null || cleanNum.isEmpty()) return null;
        String target = cleanNumber(cleanNum);
        if (target.isEmpty()) return null;
        for (Contact c : list) {
            if (c != null && target.equals(cleanNumber(c.number))) return c;
        }
        return null;
    }

    /** 1-2 character uppercase initials for the contact avatar badge. */
    static String initials(String rawName) {
        String s = sanitizeField(rawName);
        if (s.isEmpty()) return "#";
        String[] parts = s.split("\\s+");
        StringBuilder out = new StringBuilder(2);
        for (String p : parts) {
            if (p.isEmpty()) continue;
            for (int i = 0; i < p.length(); i++) {
                char c = p.charAt(i);
                if (Character.isLetterOrDigit(c)) {
                    out.append(Character.toUpperCase(c));
                    break;
                }
            }
            if (out.length() >= 2) break;
        }
        return out.length() > 0 ? out.toString() : "#";
    }

    /** Deterministic high-contrast accent colour for a contact's avatar badge. */
    static int avatarColor(String name) {
        String s = sanitizeField(name).toLowerCase(Locale.ROOT);
        int h = 0;
        for (int i = 0; i < s.length(); i++) {
            h = 31 * h + s.charAt(i);
        }
        int idx = Math.abs(h % AVATAR_PALETTE.length);
        return AVATAR_PALETTE[idx];
    }
}
