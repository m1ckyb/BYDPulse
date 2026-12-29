package au.jaso.naglab;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.ContactsContract;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Per-Driver Bluetooth Favourite Contacts: Quick Call sheet, BT Phonebook picker,
 * manual entry fallback, and 1-tap HFP dialler.
 *
 * Works from any Activity (LauncherActivity dock/tile or MainActivity Controls -> Phone).
 */
final class FavContactsSheet {
    private static final String PERM_CONTACTS = Manifest.permission.READ_CONTACTS;
    private static final String PERM_CALL = Manifest.permission.CALL_PHONE;

    private FavContactsSheet() {
    }

    static List<FavContacts.Contact> load(Context c, int driver) {
        String raw = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getString(FavContacts.prefKey(driver), "");
        return FavContacts.parse(raw);
    }

    static void save(Context c, int driver, List<FavContacts.Contact> list) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(FavContacts.prefKey(driver), FavContacts.serialize(list))
                .apply();
        LauncherStore.invalidateAppCache();
    }

    /** Look up a favourite contact by cleaned number (active driver first, then other driver, then raw fallback). */
    static FavContacts.Contact findContact(Context c, String cleanNum) {
        if (cleanNum == null || cleanNum.isEmpty()) return null;
        int cur = Drivers.current(c);
        FavContacts.Contact hit = FavContacts.findByCleanNumber(load(c, cur), cleanNum);
        if (hit != null) return hit;
        int other = cur == 1 ? 2 : 1;
        hit = FavContacts.findByCleanNumber(load(c, other), cleanNum);
        if (hit != null) return hit;
        return new FavContacts.Contact(cleanNum, cleanNum);
    }

    static boolean hasContactsPerm(Context c) {
        return c.checkSelfPermission(PERM_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasCallPerm(Context c) {
        return c.checkSelfPermission(PERM_CALL) == PackageManager.PERMISSION_GRANTED;
    }

    /** Grant READ_CONTACTS & CALL_PHONE via local ADB (127.0.0.1:5555) so 1-tap dialling works immediately. */
    static void grantPermissionsViaLocalAdb(final Context ctx, final Runnable onDone) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, true, 12_000, null);
                String pkg = HelperScript.quote(app.getPackageName());
                adb.shell("pm grant " + pkg + " " + PERM_CONTACTS + " 2>&1; "
                        + "pm grant " + pkg + " " + PERM_CALL + " 2>&1");
                Log.w(DmsClient.TAG, "fav-contacts: granted READ_CONTACTS + CALL_PHONE via local ADB");
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "fav-contacts: local ADB grant failed: " + t.getMessage());
            } finally {
                if (adb != null) adb.close();
                if (onDone != null) onDone.run();
            }
        }, "bydpulse-fav-grant").start();
    }

    /**
     * Place a call over Bluetooth HFP. Uses ACTION_CALL when CALL_PHONE is granted,
     * falling back cleanly to ACTION_DIAL (pre-fills the car's Bluetooth dialer).
     */
    static boolean dial(Context ctx, FavContacts.Contact contact) {
        if (contact == null) return false;
        String clean = FavContacts.cleanNumber(contact.number);
        if (!FavContacts.isDialable(clean)) {
            Toast.makeText(ctx, "Invalid phone number", Toast.LENGTH_SHORT).show();
            return false;
        }
        Uri telUri = Uri.parse("tel:" + Uri.encode(clean));
        boolean tryDirect = hasCallPerm(ctx);
        if (tryDirect) {
            try {
                Intent call = new Intent(Intent.ACTION_CALL, telUri);
                call.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(call);
                Log.w(DmsClient.TAG, "fav-contacts: ACTION_CALL -> " + contact.name);
                NagService.event(ctx, "Quick Call: " + contact.name);
                Toast.makeText(ctx, "Calling " + contact.name + "…", Toast.LENGTH_SHORT).show();
                return true;
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "fav-contacts: ACTION_CALL failed, falling back to ACTION_DIAL: " + t.getMessage());
            }
        }
        try {
            Intent dial = new Intent(Intent.ACTION_DIAL, telUri);
            dial.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(dial);
            Log.w(DmsClient.TAG, "fav-contacts: ACTION_DIAL -> " + contact.name);
            NagService.event(ctx, "Dialer opened: " + contact.name);
            Toast.makeText(ctx, "Opening dialer for " + contact.name, Toast.LENGTH_SHORT).show();
            return true;
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "fav-contacts: ACTION_DIAL failed: " + t.getMessage());
            Toast.makeText(ctx, "No Bluetooth phone dialer available", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    /** Large 1-tap Quick Call sheet for the active driver (safe to use while driving). */
    static void showQuickCall(final Activity a) {
        if (a == null || a.isFinishing()) return;
        final int driver = Drivers.current(a);
        final String driverName = Drivers.name(a, driver);
        final List<FavContacts.Contact> favs = load(a, driver);

        final Dialog dlg = makeDialog(a);
        LinearLayout panel = makePanel(a);

        // Header
        LinearLayout hdr = new LinearLayout(a);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBox = new LinearLayout(a);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.addView(txt(a, "Quick Call · " + driverName, 24, BrandConfig.TEXT, true));
        titleBox.addView(txt(a, favs.isEmpty()
                        ? "No favourite contacts saved for " + driverName + " yet."
                        : "Tap any contact to call over Bluetooth.",
                14, BrandConfig.SUB, false));
        hdr.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView badge = txt(a, favs.size() + " / " + FavContacts.MAX_FAVS, 13, BrandConfig.ACCENT, true);
        badge.setBackground(round(BrandConfig.ACCENT_DEEP, dp(a, 10), BrandConfig.ACCENT, dp(a, 1)));
        badge.setPadding(dp(a, 12), dp(a, 6), dp(a, 12), dp(a, 6));
        hdr.addView(badge, new LinearLayout.LayoutParams(-2, -2));
        panel.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

        // Body: 2-column grid of large 1-tap contact cards
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);

        if (favs.isEmpty()) {
            LinearLayout empty = new LinearLayout(a);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            empty.setBackground(round(BrandConfig.RAISED, dp(a, 14), BrandConfig.LINE, dp(a, 1)));
            empty.setPadding(dp(a, 24), dp(a, 28), dp(a, 24), dp(a, 28));
            TextView e1 = txt(a, "Add your frequent contacts", 18, BrandConfig.TEXT, true);
            e1.setGravity(Gravity.CENTER);
            empty.addView(e1);
            TextView e2 = txt(a, "Pick from your synced Bluetooth phonebook or type a number manually.\nEach driver keeps their own separate list.",
                    14, BrandConfig.SUB, false);
            e2.setGravity(Gravity.CENTER);
            e2.setPadding(0, dp(a, 8), 0, 0);
            empty.addView(e2);
            body.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        } else {
            GridLayout grid = new GridLayout(a);
            grid.setColumnCount(2);
            for (final FavContacts.Contact c : favs) {
                LinearLayout tile = new LinearLayout(a);
                tile.setOrientation(LinearLayout.HORIZONTAL);
                tile.setGravity(Gravity.CENTER_VERTICAL);
                tile.setBackground(round(BrandConfig.RAISED, dp(a, 14), BrandConfig.LINE, dp(a, 1)));
                tile.setPadding(dp(a, 14), dp(a, 14), dp(a, 14), dp(a, 14));
                tile.setClickable(true);
                tile.setOnClickListener(v -> {
                    dlg.dismiss();
                    dial(a, c);
                });

                TextView av = txt(a, FavContacts.initials(c.name), 18, 0xFFFFFFFF, true);
                av.setGravity(Gravity.CENTER);
                av.setBackground(round(FavContacts.avatarColor(c.name), dp(a, 24), 0, 0));
                tile.addView(av, new LinearLayout.LayoutParams(dp(a, 46), dp(a, 46)));

                LinearLayout info = new LinearLayout(a);
                info.setOrientation(LinearLayout.VERTICAL);
                info.setPadding(dp(a, 12), 0, dp(a, 8), 0);
                TextView nameTv = txt(a, c.name, 17, BrandConfig.TEXT, true);
                nameTv.setSingleLine(true);
                nameTv.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(nameTv);
                TextView numTv = txt(a, c.number, 13, BrandConfig.SUB, false);
                numTv.setSingleLine(true);
                numTv.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(numTv);
                tile.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

                TextView callIcon = txt(a, "📞", 18, BrandConfig.GREEN, true);
                tile.addView(callIcon, new LinearLayout.LayoutParams(-2, -2));

                GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                glp.width = 0;
                glp.height = GridLayout.LayoutParams.WRAP_CONTENT;
                glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                glp.setMargins(dp(a, 5), dp(a, 5), dp(a, 5), dp(a, 5));
                grid.addView(tile, glp);
            }
            body.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        }

        sv.addView(body, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        svLp.topMargin = dp(a, 16);
        panel.addView(sv, svLp);

        // Footer buttons
        LinearLayout footer = new LinearLayout(a);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = dp(a, 18);

        TextView manageBtn = btn(a, "Manage Favourites…", BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, () -> {
            dlg.dismiss();
            showManager(a, () -> showQuickCall(a));
        });
        footer.addView(manageBtn, new LinearLayout.LayoutParams(0, dp(a, 52), 1f));

        TextView closeBtn = btn(a, "Close", BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(a, 140), dp(a, 52));
        clp.leftMargin = dp(a, 10);
        footer.addView(closeBtn, clp);

        panel.addView(footer, flp);
        showDialog(a, dlg, panel, 720);
    }

    /** Manage per-driver favourite contacts: pick from BT phonebook, add manually, test call, remove. */
    static void showManager(final Activity a, final Runnable onChanged) {
        if (a == null || a.isFinishing()) return;
        showManagerForDriver(a, Drivers.current(a), onChanged);
    }

    private static void showManagerForDriver(final Activity a, final int driver, final Runnable onChanged) {
        final String driverName = Drivers.name(a, driver);
        final List<FavContacts.Contact> favs = load(a, driver);

        final Dialog dlg = makeDialog(a);
        LinearLayout panel = makePanel(a);

        // Header + optional Driver 1 / Driver 2 switch pills
        LinearLayout hdr = new LinearLayout(a);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBox = new LinearLayout(a);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.addView(txt(a, "Favourite Contacts · " + driverName, 22, BrandConfig.TEXT, true));
        titleBox.addView(txt(a, "Saved separately per driver. Pick from BT phonebook or add manually.",
                13, BrandConfig.SUB, false));
        hdr.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));

        if (Drivers.two(a)) {
            int other = driver == 1 ? 2 : 1;
            TextView swBtn = btn(a, "Edit " + Drivers.name(a, other) + " ↻",
                    BrandConfig.RAISED, BrandConfig.ACCENT, () -> {
                        dlg.dismiss();
                        showManagerForDriver(a, other, onChanged);
                    });
            swBtn.setPadding(dp(a, 14), 0, dp(a, 14), 0);
            hdr.addView(swBtn, new LinearLayout.LayoutParams(-2, dp(a, 42)));
        }
        panel.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

        // Action row: Pick from BT Phonebook + Add Manually
        LinearLayout addRow = new LinearLayout(a);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(-1, -2);
        arLp.topMargin = dp(a, 14);
        addRow.addView(btn(a, "📒 Pick from BT Phonebook", BrandConfig.ACCENT, BrandConfig.BG, () -> {
            dlg.dismiss();
            openPhonebookPicker(a, driver, onChanged);
        }), new LinearLayout.LayoutParams(0, dp(a, 48), 1f));

        TextView manualBtn = btn(a, "+ Add Manually", BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, () -> {
            dlg.dismiss();
            openManualAddDialog(a, driver, onChanged);
        });
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(0, dp(a, 48), 1f);
        mLp.leftMargin = dp(a, 10);
        addRow.addView(manualBtn, mLp);
        panel.addView(addRow, arLp);

        // Permission status strip (if either READ_CONTACTS or CALL_PHONE is missing)
        if (!hasContactsPerm(a) || !hasCallPerm(a)) {
            LinearLayout permRow = new LinearLayout(a);
            permRow.setOrientation(LinearLayout.HORIZONTAL);
            permRow.setGravity(Gravity.CENTER_VERTICAL);
            permRow.setBackground(round(0xFF2A1D08, dp(a, 10), BrandConfig.WARN, dp(a, 1)));
            permRow.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
            plp.topMargin = dp(a, 10);
            String missing = (!hasContactsPerm(a) && !hasCallPerm(a)) ? "Contacts & Direct Call"
                    : (!hasContactsPerm(a) ? "Contacts" : "Direct Call");
            permRow.addView(txt(a, missing + " permission not granted yet.", 13, BrandConfig.WARN, false),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            TextView gBtn = btn(a, "Grant via ADB", BrandConfig.WARN, BrandConfig.BG, () -> {
                Toast.makeText(a, "Granting Contacts & Call permissions via local ADB…", Toast.LENGTH_SHORT).show();
                grantPermissionsViaLocalAdb(a, () -> a.runOnUiThread(() -> {
                    dlg.dismiss();
                    showManagerForDriver(a, driver, onChanged);
                }));
            });
            gBtn.setPadding(dp(a, 12), 0, dp(a, 12), 0);
            permRow.addView(gBtn, new LinearLayout.LayoutParams(-2, dp(a, 36)));
            panel.addView(permRow, plp);
        }

        // Saved favourites list
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout listBox = new LinearLayout(a);
        listBox.setOrientation(LinearLayout.VERTICAL);

        if (favs.isEmpty()) {
            TextView empty = txt(a, "No favourites yet for " + driverName + ". Use the buttons above to add up to "
                    + FavContacts.MAX_FAVS + " contacts.", 15, BrandConfig.SUB, false);
            empty.setPadding(dp(a, 6), dp(a, 16), dp(a, 6), dp(a, 16));
            listBox.addView(empty);
        } else {
            for (int i = 0; i < favs.size(); i++) {
                final int idx = i;
                final FavContacts.Contact c = favs.get(i);
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(round(BrandConfig.RAISED, dp(a, 12), BrandConfig.LINE, dp(a, 1)));
                row.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));

                TextView av = txt(a, FavContacts.initials(c.name), 15, 0xFFFFFFFF, true);
                av.setGravity(Gravity.CENTER);
                av.setBackground(round(FavContacts.avatarColor(c.name), dp(a, 20), 0, 0));
                row.addView(av, new LinearLayout.LayoutParams(dp(a, 38), dp(a, 38)));

                LinearLayout info = new LinearLayout(a);
                info.setOrientation(LinearLayout.VERTICAL);
                info.setPadding(dp(a, 12), 0, dp(a, 8), 0);
                info.addView(txt(a, c.name, 16, BrandConfig.TEXT, true));
                info.addView(txt(a, c.number, 13, BrandConfig.SUB, false));
                row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

                TextView callB = btn(a, "Call", 0xFF0A261C, BrandConfig.GREEN, () -> {
                    dlg.dismiss();
                    dial(a, c);
                });
                callB.setPadding(dp(a, 14), 0, dp(a, 14), 0);
                row.addView(callB, new LinearLayout.LayoutParams(-2, dp(a, 38)));

                TextView delB = btn(a, "✕", 0xFF2B1116, 0xFFEF4444, () -> {
                    FavContacts.remove(favs, idx);
                    save(a, driver, favs);
                    dlg.dismiss();
                    if (onChanged != null) onChanged.run();
                    showManagerForDriver(a, driver, onChanged);
                });
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(a, 42), dp(a, 38));
                dlp.leftMargin = dp(a, 8);
                row.addView(delB, dlp);

                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = dp(a, 8);
                listBox.addView(row, rlp);
            }
        }
        sv.addView(listBox, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        svLp.topMargin = dp(a, 14);
        panel.addView(sv, svLp);

        // Done button
        LinearLayout footer = new LinearLayout(a);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = dp(a, 16);
        footer.addView(btn(a, "Done", BrandConfig.RAISED, BrandConfig.TEXT, () -> {
            dlg.dismiss();
            if (onChanged != null) onChanged.run();
        }), new LinearLayout.LayoutParams(dp(a, 140), dp(a, 48)));
        panel.addView(footer, flp);

        showDialog(a, dlg, panel, 700);
    }

    /** Searchable BT Phonebook picker: BYD DiLink 5 provider first (no permission needed), then ContactsContract. */
    private static void openPhonebookPicker(final Activity a, final int driver, final Runnable onChanged) {
        final List<FavContacts.Contact> phonebook = queryPhonebook(a, driver);
        if (phonebook.isEmpty() && !hasContactsPerm(a)) {
            Toast.makeText(a, "Checking Contacts permission via local ADB…", Toast.LENGTH_SHORT).show();
            grantPermissionsViaLocalAdb(a, () -> a.runOnUiThread(() -> {
                if (hasContactsPerm(a)) {
                    openPhonebookPicker(a, driver, onChanged);
                } else {
                    try {
                        a.requestPermissions(new String[]{PERM_CONTACTS, PERM_CALL}, 4102);
                    } catch (Throwable ignored) {
                    }
                    Toast.makeText(a, "No synced contacts found — use + Add Manually", Toast.LENGTH_LONG).show();
                    showManagerForDriver(a, driver, onChanged);
                }
            }));
            return;
        }
        if (phonebook.isEmpty()) {
            new AlertDialog.Builder(a)
                    .setTitle("No Synced Phonebook Contacts Found")
                    .setMessage("No contacts were found in BYD Bluetooth Phonebook or Android Contacts.\n\n"
                            + "Make sure your phone is connected over Bluetooth with Contact Sharing / Sync enabled, "
                            + "or add your favourite contacts manually.")
                    .setPositiveButton("+ Add Manually", (d, w) -> openManualAddDialog(a, driver, onChanged))
                    .setNegativeButton("Back", (d, w) -> showManagerForDriver(a, driver, onChanged))
                    .show();
            return;
        }

        final Dialog dlg = makeDialog(a);
        LinearLayout panel = makePanel(a);

        panel.addView(txt(a, "Pick from Bluetooth Phonebook (" + phonebook.size() + ")", 21, BrandConfig.TEXT, true));
        EditText search = new EditText(a);
        search.setHint("Search name or number…");
        search.setHintTextColor(BrandConfig.SUB);
        search.setTextColor(BrandConfig.TEXT);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setBackground(round(BrandConfig.RAISED, dp(a, 10), BrandConfig.LINE, dp(a, 1)));
        search.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-1, -2);
        sLp.topMargin = dp(a, 12);
        panel.addView(search, sLp);

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        final LinearLayout listBox = new LinearLayout(a);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listBox, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        svLp.topMargin = dp(a, 12);
        panel.addView(sv, svLp);

        final Runnable populate = () -> {
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            listBox.removeAllViews();
            int shown = 0;
            for (final FavContacts.Contact c : phonebook) {
                if (!q.isEmpty()
                        && !c.name.toLowerCase(Locale.ROOT).contains(q)
                        && !c.number.toLowerCase(Locale.ROOT).contains(q)) {
                    continue;
                }
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(round(BrandConfig.RAISED, dp(a, 10), BrandConfig.LINE, dp(a, 1)));
                row.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
                row.setClickable(true);
                row.setOnClickListener(v -> {
                    List<FavContacts.Contact> favs = load(a, driver);
                    boolean added = FavContacts.add(favs, c.name, c.number);
                    if (added) {
                        save(a, driver, favs);
                        Toast.makeText(a, "Added " + c.name + " to " + Drivers.name(a, driver), Toast.LENGTH_SHORT).show();
                        dlg.dismiss();
                        if (onChanged != null) onChanged.run();
                        showManagerForDriver(a, driver, onChanged);
                    } else if (favs.size() >= FavContacts.MAX_FAVS) {
                        Toast.makeText(a, "Maximum " + FavContacts.MAX_FAVS + " favourites reached", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(a, c.name + " is already in favourites", Toast.LENGTH_SHORT).show();
                    }
                });
                row.addView(txt(a, c.name, 16, BrandConfig.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
                row.addView(txt(a, c.number, 14, BrandConfig.SUB, false), new LinearLayout.LayoutParams(-2, -2));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (shown > 0) rlp.topMargin = dp(a, 6);
                listBox.addView(row, rlp);
                shown++;
                if (shown >= 80) break;
            }
            if (shown == 0) {
                listBox.addView(txt(a, "No matching contacts.", 15, BrandConfig.SUB, false));
            }
        };
        populate.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { populate.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        LinearLayout footer = new LinearLayout(a);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = dp(a, 12);
        footer.addView(btn(a, "Back", BrandConfig.RAISED, BrandConfig.TEXT, () -> {
            dlg.dismiss();
            showManagerForDriver(a, driver, onChanged);
        }), new LinearLayout.LayoutParams(dp(a, 140), dp(a, 46)));
        panel.addView(footer, flp);

        showDialog(a, dlg, panel, 680);
    }

    private static final Uri BYD_BT_CONTACTS_URI = Uri.parse("content://com.android.bluetooth/contactprovider");
    private static final Uri BYD_BT_CALLLOG_URI = Uri.parse("content://com.android.bluetooth/callrecordsprovider");

    private static List<FavContacts.Contact> queryPhonebook(Context c, int driver) {
        // 1. BYD DiLink 5 native Bluetooth Phonebook (com.byd.bluetoothcall/MyContentProvider, exported=true)
        String driverMac = Drivers.phoneMac(c, driver);
        List<FavContacts.Contact> byd = queryBydBluetoothUri(c, BYD_BT_CONTACTS_URI, driverMac, "name ASC");
        if (!byd.isEmpty()) {
            Log.w(DmsClient.TAG, "fav-contacts: loaded " + byd.size() + " contacts from BYD BT phonebook");
            return byd;
        }
        // 2. Fallback: BYD Bluetooth recent call log (in case phonebook sync is off)
        List<FavContacts.Contact> recent = queryBydBluetoothUri(c, BYD_BT_CALLLOG_URI, driverMac, "_id DESC");
        if (!recent.isEmpty()) {
            Log.w(DmsClient.TAG, "fav-contacts: loaded " + recent.size() + " contacts from BYD BT call log");
            return recent;
        }
        // 3. Fallback: standard Android ContactsContract (emulators / non-BYD head units)
        if (!hasContactsPerm(c)) return new ArrayList<>();
        Map<String, FavContacts.Contact> seen = new LinkedHashMap<>();
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER
                    },
                    null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            if (cur != null) {
                while (cur.moveToNext()) {
                    String name = FavContacts.sanitizeField(cur.getString(0));
                    String num = FavContacts.sanitizeField(cur.getString(1));
                    if (!FavContacts.isDialable(num)) continue;
                    String key = FavContacts.cleanNumber(num);
                    if (!seen.containsKey(key)) {
                        seen.put(key, new FavContacts.Contact(name.isEmpty() ? num : name, num));
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "fav-contacts: phonebook query failed: " + t.getMessage());
        } finally {
            if (cur != null) try { cur.close(); } catch (Throwable ignored) {}
        }
        return new ArrayList<>(seen.values());
    }

    private static List<FavContacts.Contact> queryBydBluetoothUri(Context c, Uri uri, String preferredMac, String sortOrder) {
        Map<String, FavContacts.Contact> preferred = new LinkedHashMap<>();
        Map<String, FavContacts.Contact> all = new LinkedHashMap<>();
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(uri, new String[]{"name", "number", "mac"}, null, null, sortOrder);
            if (cur != null) {
                while (cur.moveToNext()) {
                    String name = FavContacts.sanitizeField(cur.getString(0));
                    String rawNum = FavContacts.sanitizeField(cur.getString(1));
                    String mac = cur.getString(2);
                    for (String num : FavContacts.splitNumbers(rawNum)) {
                        String key = FavContacts.cleanNumber(num);
                        FavContacts.Contact entry = new FavContacts.Contact(name.isEmpty() ? num : name, num);
                        if (!all.containsKey(key)) all.put(key, entry);
                        if (preferredMac != null && !preferredMac.isEmpty()
                                && mac != null && preferredMac.equalsIgnoreCase(mac.trim())
                                && !preferred.containsKey(key)) {
                            preferred.put(key, entry);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "fav-contacts: BYD BT query " + uri + " failed: " + t.getMessage());
        } finally {
            if (cur != null) try { cur.close(); } catch (Throwable ignored) {}
        }
        return !preferred.isEmpty() ? new ArrayList<>(preferred.values()) : new ArrayList<>(all.values());
    }

    private static void openManualAddDialog(final Activity a, final int driver, final Runnable onChanged) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 22), dp(a, 14), dp(a, 22), dp(a, 6));

        final EditText nameIn = new EditText(a);
        nameIn.setHint("Contact Name (e.g. Sarah, Home)");
        nameIn.setSingleLine(true);
        box.addView(nameIn);

        final EditText numIn = new EditText(a);
        numIn.setHint("Phone Number (e.g. 0412 345 678 or +61...)");
        numIn.setSingleLine(true);
        numIn.setInputType(InputType.TYPE_CLASS_PHONE);
        box.addView(numIn);

        new AlertDialog.Builder(a)
                .setTitle("Add Favourite for " + Drivers.name(a, driver))
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String name = nameIn.getText().toString().trim();
                    String num = numIn.getText().toString().trim();
                    if (!FavContacts.isDialable(num)) {
                        Toast.makeText(a, "Enter a valid phone number", Toast.LENGTH_SHORT).show();
                        showManagerForDriver(a, driver, onChanged);
                        return;
                    }
                    List<FavContacts.Contact> favs = load(a, driver);
                    if (FavContacts.add(favs, name, num)) {
                        save(a, driver, favs);
                        Toast.makeText(a, "Saved " + (name.isEmpty() ? num : name), Toast.LENGTH_SHORT).show();
                        if (onChanged != null) onChanged.run();
                    } else if (favs.size() >= FavContacts.MAX_FAVS) {
                        Toast.makeText(a, "Maximum " + FavContacts.MAX_FAVS + " favourites reached", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(a, "Number already in favourites", Toast.LENGTH_SHORT).show();
                    }
                    showManagerForDriver(a, driver, onChanged);
                })
                .setNegativeButton("Cancel", (d, w) -> showManagerForDriver(a, driver, onChanged))
                .show();
    }

    // ---- Lightweight UI helpers (works on any Activity) ----

    private static Dialog makeDialog(Activity a) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return d;
    }

    private static LinearLayout makePanel(Activity a) {
        LinearLayout p = new LinearLayout(a);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(round(BrandConfig.SHEET, dp(a, 18), BrandConfig.LINE, dp(a, 1)));
        p.setPadding(dp(a, 26), dp(a, 22), dp(a, 26), dp(a, 20));
        return p;
    }

    private static void showDialog(Activity a, Dialog dlg, LinearLayout panel, int maxWidthDp) {
        dlg.setContentView(panel);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = a.getResources().getDisplayMetrics().widthPixels;
            int screenH = a.getResources().getDisplayMetrics().heightPixels;
            int width = Math.min(dp(a, maxWidthDp), (int) (screenW * 0.90f));
            int maxH = (int) (screenH * 0.84f);
            w.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            panel.setMinimumHeight(dp(a, 240));
            // Cap height so ScrollView scrolls smoothly on car landscape screens
            panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (v.getHeight() > maxH && w.getAttributes().height != maxH) {
                    w.setLayout(width, maxH);
                }
            });
        }
        dlg.show();
    }

    private static TextView txt(Context c, String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private static TextView btn(Context c, String label, int bg, int fg, Runnable onClick) {
        TextView b = txt(c, label, 15, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setBackground(round(bg, dp(c, 10), 0, 0));
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private static GradientDrawable round(int fill, int radius, int strokeColor, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
