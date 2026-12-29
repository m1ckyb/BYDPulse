package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

public class FavContactsTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        // Pref keys per driver
        check("fav_contacts_1".equals(FavContacts.prefKey(1)), "driver 1 key");
        check("fav_contacts_2".equals(FavContacts.prefKey(2)), "driver 2 key");
        check("fav_contacts_1".equals(FavContacts.prefKey(0)), "invalid driver falls back to 1");

        // Clean number & dialability
        check("+61412345678".equals(FavContacts.cleanNumber("+61 412-345 (678)")), "clean international");
        check("0412345678".equals(FavContacts.cleanNumber("0412 345 678")), "clean local");
        check("000".equals(FavContacts.cleanNumber("000")), "clean emergency");
        check(!FavContacts.isDialable(""), "empty not dialable");
        check(!FavContacts.isDialable("+"), "plus only not dialable");
        check(!FavContacts.isDialable("1"), "single digit not dialable");
        check(FavContacts.isDialable("000"), "3 digits dialable");
        check(FavContacts.isDialable("+61 412 345 678"), "international dialable");

        // Add, dedupe, remove, cap
        List<FavContacts.Contact> list = new ArrayList<>();
        check(FavContacts.add(list, "Mum", "0412 345 678"), "add mum");
        check(!FavContacts.add(list, "Mum Mobile", "0412-345-678"), "dedupe same cleaned number");
        check(FavContacts.add(list, "  ", "+61 400 111 222"), "blank name uses number");
        check("+61 400 111 222".equals(list.get(1).name), "blank name fell back to number");
        check(!FavContacts.add(list, "Bad", "abc"), "reject non-dialable");
        check(list.size() == 2, "2 contacts stored");

        // Round-trip serialize -> parse (including tab/newline sanitization)
        check(FavContacts.add(list, "Work\tOffice\nDesk", "(02) 9999 8888"), "add with whitespace");
        String wire = FavContacts.serialize(list);
        List<FavContacts.Contact> parsed = FavContacts.parse(wire);
        check(parsed.size() == 3, "round-trip size 3");
        check("Mum".equals(parsed.get(0).name), "round-trip name 0");
        check("0412 345 678".equals(parsed.get(0).number), "round-trip num 0");
        check("Work Office Desk".equals(parsed.get(2).name), "sanitized tab/newline");
        check("(02) 9999 8888".equals(parsed.get(2).number), "round-trip num 2");

        // Remove
        check(FavContacts.remove(parsed, 1), "remove index 1");
        check(!FavContacts.remove(parsed, 99), "remove out of bounds false");
        check(parsed.size() == 2, "size after remove");

        // Cap at MAX_FAVS
        List<FavContacts.Contact> full = new ArrayList<>();
        for (int i = 0; i < FavContacts.MAX_FAVS; i++) {
            check(FavContacts.add(full, "C" + i, "04000000" + String.format("%02d", i)), "fill " + i);
        }
        check(!FavContacts.add(full, "Overflow", "0499999999"), "cap at MAX_FAVS");

        // Initials & deterministic avatar color
        check("JS".equals(FavContacts.initials("John Smith")), "two word initials");
        check("M".equals(FavContacts.initials("Mum")), "single word initial");
        check("#".equals(FavContacts.initials("   ")), "blank initials fallback");
        check(FavContacts.avatarColor("John Smith") == FavContacts.avatarColor("john smith"),
                "avatar color deterministic & case-insensitive");

        // Lookup by cleaned number
        FavContacts.Contact found = FavContacts.findByCleanNumber(parsed, "0412345678");
        check(found != null && "Mum".equals(found.name), "findByCleanNumber matches formatted number");
        check(FavContacts.findByCleanNumber(parsed, "0999999999") == null, "findByCleanNumber miss returns null");

        // Multi-number splitting (BYD "numberandnumber" and standard delimiters)
        List<String> m1 = FavContacts.splitNumbers("0412345678and0498765432");
        check(m1.size() == 2 && "0412345678".equals(m1.get(0)) && "0498765432".equals(m1.get(1)),
                "split numberandnumber");
        List<String> m2 = FavContacts.splitNumbers("+61412345678and+61299998888and+61 412 345 678");
        check(m2.size() == 2 && "+61412345678".equals(m2.get(0)) && "+61299998888".equals(m2.get(1)),
                "split international numberandnumber + dedupe");
        List<String> m3 = FavContacts.splitNumbers("0412 345 678, 02 9999 8888; 0400111222");
        check(m3.size() == 3, "split comma/semicolon");
        List<String> m4 = FavContacts.splitNumbers("0412 345 678");
        check(m4.size() == 1 && "0412 345 678".equals(m4.get(0)), "single number unchanged");

        System.out.println("FavContactsTest: ok");
    }
}
