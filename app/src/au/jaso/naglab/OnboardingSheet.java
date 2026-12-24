package au.jaso.naglab;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * First-run onboarding wizard for BYD Pulse (also re-openable from Pulse -> System).
 *
 * Step 1: Choose mode (Launcher Only vs Launcher + Nag Killer, smart pre-selected based on
 *         whether standalone Nag Killer is installed) + optional 1-tap Restore Settings from backup.
 * Step 2: Set Default Home (with auto-restore on reboot), ADB Rescue, Keep Wi-Fi ON with
 *         CarPlay/AA, and 24-Hour Clock.
 * Step 3: Summary & launch directly into Cockpit Launcher or Pulse Settings.
 */
final class OnboardingSheet {
    private OnboardingSheet() {
    }

    static void show(final MainActivity a, final Runnable onFinished) {
        final boolean nagInstalled = NagService.isStandaloneNagKillerInstalled(a);
        final int[] step = {0};
        final int[] selectedMode = {
                NagService.isOnboardingDone(a)
                        ? (NagService.isLauncherOnly(a) ? Onboarding.MODE_LAUNCHER_ONLY : Onboarding.MODE_FULL)
                        : Onboarding.defaultMode(nagInstalled)
        };
        final boolean[] keepHome = {LauncherStore.isKeepDefaultHome(a)};
        final boolean[] adbRescue = {AdbRescue.isEnabled(a)};
        final boolean[] keepWifi = {AdbRescue.isKeepWifiEnabled(a)};
        final boolean[] time24h = {NagService.isTime24h(a)};

        final Dialog dlg = new Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(false);

        LinearLayout outer = new LinearLayout(a);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(BrandConfig.BG);
        outer.setPadding(a.dp(32), a.dp(24), a.dp(32), a.dp(24));

        // Top bar: brand + step indicator + Skip
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = new LinearLayout(a);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView eyebrow = a.text("WELCOME TO " + BrandConfig.APP_NAME.toUpperCase(), 12, BrandConfig.ACCENT, true);
        eyebrow.setLetterSpacing(0.12f);
        titleCol.addView(eyebrow);
        final TextView stepTitle = a.text("Choose Your Setup", 28, BrandConfig.TEXT, true);
        stepTitle.setPadding(0, a.dp(2), 0, 0);
        titleCol.addView(stepTitle);
        top.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView stepBadge = a.text("Step 1 of 3", 14, BrandConfig.SUB, true);
        stepBadge.setPadding(a.dp(14), a.dp(6), a.dp(14), a.dp(6));
        stepBadge.setBackground(MainActivity.round(BrandConfig.CARD, a.dp(16)));
        top.addView(stepBadge);

        TextView skipBtn = a.text("Skip", 14, BrandConfig.SUB, true);
        skipBtn.setPadding(a.dp(16), a.dp(8), a.dp(10), a.dp(8));
        skipBtn.setClickable(true);
        skipBtn.setOnClickListener(v -> {
            applySelections(a, selectedMode[0], keepHome[0], adbRescue[0], keepWifi[0], time24h[0]);
            dlg.dismiss();
            if (onFinished != null) onFinished.run();
        });
        LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(-2, -2);
        skLp.leftMargin = a.dp(10);
        top.addView(skipBtn, skLp);
        outer.addView(top, new LinearLayout.LayoutParams(-1, -2));

        // Scrollable step body
        ScrollView bodyScroll = new ScrollView(a);
        bodyScroll.setVerticalScrollBarEnabled(false);
        bodyScroll.setFillViewport(true);
        final LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, a.dp(18), 0, a.dp(14));
        bodyScroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        outer.addView(bodyScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Footer navigation bar
        LinearLayout footer = new LinearLayout(a);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(0, a.dp(10), 0, 0);
        final TextView backBtn = a.text("Back", 16, BrandConfig.TEXT, true);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setBackground(MainActivity.round(BrandConfig.RAISED, a.dp(10)));
        backBtn.setClickable(true);
        footer.addView(backBtn, new LinearLayout.LayoutParams(a.dp(140), a.dp(50)));

        footer.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));

        final TextView secondaryFinishBtn = a.text("Open Pulse Settings", 16, BrandConfig.TEXT, true);
        secondaryFinishBtn.setGravity(Gravity.CENTER);
        secondaryFinishBtn.setBackground(MainActivity.round(BrandConfig.RAISED, a.dp(10)));
        secondaryFinishBtn.setClickable(true);
        secondaryFinishBtn.setPadding(a.dp(20), 0, a.dp(20), 0);
        secondaryFinishBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams sfLp = new LinearLayout.LayoutParams(-2, a.dp(50));
        sfLp.rightMargin = a.dp(12);
        footer.addView(secondaryFinishBtn, sfLp);

        final TextView nextBtn = a.text("Next", 16, BrandConfig.BG, true);
        nextBtn.setGravity(Gravity.CENTER);
        nextBtn.setBackground(MainActivity.round(BrandConfig.ACCENT, a.dp(10)));
        nextBtn.setClickable(true);
        nextBtn.setPadding(a.dp(26), 0, a.dp(26), 0);
        footer.addView(nextBtn, new LinearLayout.LayoutParams(-2, a.dp(50)));
        outer.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            int s = Onboarding.clampStep(step[0]);
            step[0] = s;
            stepBadge.setText("Step " + (s + 1) + " of " + Onboarding.STEP_COUNT);
            backBtn.setVisibility(s == 0 ? View.INVISIBLE : View.VISIBLE);
            secondaryFinishBtn.setVisibility(s == 2 ? View.VISIBLE : View.GONE);
            nextBtn.setText(s == 2 ? "Open Cockpit Launcher" : "Next");
            body.removeAllViews();

            if (s == 0) {
                stepTitle.setText("Choose Your Setup");
                buildStep1(a, body, dlg, nagInstalled, selectedMode, renderRef[0], onFinished);
            } else if (s == 1) {
                stepTitle.setText("Home Launcher & Essentials");
                buildStep2(a, body, keepHome, adbRescue, keepWifi, time24h, renderRef[0]);
            } else {
                stepTitle.setText("Ready to Drive");
                buildStep3(a, body, selectedMode[0], keepHome[0], adbRescue[0], keepWifi[0], time24h[0]);
            }
        };

        backBtn.setOnClickListener(v -> {
            if (step[0] > 0) {
                step[0]--;
                renderRef[0].run();
            }
        });
        secondaryFinishBtn.setOnClickListener(v -> {
            applySelections(a, selectedMode[0], keepHome[0], adbRescue[0], keepWifi[0], time24h[0]);
            dlg.dismiss();
            if (onFinished != null) onFinished.run();
        });
        nextBtn.setOnClickListener(v -> {
            if (step[0] < Onboarding.STEP_COUNT - 1) {
                step[0]++;
                renderRef[0].run();
            } else {
                applySelections(a, selectedMode[0], keepHome[0], adbRescue[0], keepWifi[0], time24h[0]);
                dlg.dismiss();
                if (onFinished != null) onFinished.run();
                a.startActivity(new Intent(a, LauncherActivity.class));
            }
        });

        renderRef[0].run();
        dlg.setContentView(outer, new ViewGroup.LayoutParams(-1, -1));
        Window w = dlg.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setStatusBarColor(BrandConfig.BG);
            w.setNavigationBarColor(BrandConfig.BG);
        }
        dlg.show();
    }

    private static void buildStep1(final MainActivity a, LinearLayout body, final Dialog dlg,
                                   boolean nagInstalled, final int[] selectedMode,
                                   final Runnable rerender, final Runnable onFinished) {
        TextView intro = a.text("Pick how you want BYD Pulse to run. You can change this anytime in System settings.",
                15, BrandConfig.SUB, false);
        intro.setPadding(0, 0, 0, a.dp(14));
        body.addView(intro);

        LinearLayout cardsRow = new LinearLayout(a);
        cardsRow.setOrientation(LinearLayout.HORIZONTAL);
        cardsRow.addView(modeCard(a,
                "Launcher + Nag Killer",
                !nagInstalled ? "Recommended" : "All-in-one",
                "Split-cockpit Home Launcher, Quick Controls, Telemetry, plus built-in Nag Killer (Nags, Start-up, Trips, Charging & Health).",
                selectedMode[0] == Onboarding.MODE_FULL,
                () -> {
                    selectedMode[0] = Onboarding.MODE_FULL;
                    rerender.run();
                }), new LinearLayout.LayoutParams(0, -1, 1f));

        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -1, 1f);
        rightLp.leftMargin = a.dp(14);
        cardsRow.addView(modeCard(a,
                "Launcher Only",
                nagInstalled ? "Recommended · Nag Killer detected" : "Lightweight",
                "Split-cockpit Home Launcher, Quick Controls, and Live Telemetry only. Leaves standalone Nag Killer in charge of nags and start-up.",
                selectedMode[0] == Onboarding.MODE_LAUNCHER_ONLY,
                () -> {
                    selectedMode[0] = Onboarding.MODE_LAUNCHER_ONLY;
                    rerender.run();
                }), rightLp);
        body.addView(cardsRow, new LinearLayout.LayoutParams(-1, -2));

        String note = Onboarding.nagKillerNote(nagInstalled, selectedMode[0]);
        if (!note.isEmpty()) {
            TextView banner = a.text(note, 14,
                    selectedMode[0] == Onboarding.MODE_FULL ? BrandConfig.WARN : BrandConfig.GREEN, true);
            banner.setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12));
            GradientDrawable bg = MainActivity.round(BrandConfig.CARD, a.dp(10));
            bg.setStroke(a.dp(1), selectedMode[0] == Onboarding.MODE_FULL ? BrandConfig.WARN : BrandConfig.GREEN);
            banner.setBackground(bg);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = a.dp(14);
            body.addView(banner, blp);
        }

        // Restore Settings card (local backup file in app dir or /sdcard/Download)
        File existingBackup = PulseBackup.findExisting(a);
        LinearLayout restoreCard = sectionCard(a);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = a.dp(16);

        restoreCard.addView(a.text("Restore Previous Settings", 18, BrandConfig.TEXT, true));
        String sub = existingBackup != null
                ? "Local backup found (" + existingBackup.getName() + "). Restore your dock, driver settings, and trips in one tap."
                : "Have a bydpulse-backup.json in /sdcard/Download? Tap Check Local Backup to import your settings.";
        TextView rSub = a.text(sub, 14, existingBackup != null ? BrandConfig.GREEN : BrandConfig.SUB, false);
        rSub.setPadding(0, a.dp(4), 0, a.dp(12));
        restoreCard.addView(rSub);

        LinearLayout rBtns = new LinearLayout(a);
        addPillBtn(a, rBtns,
                existingBackup != null ? "Restore Local Backup" : "Check Local Backup",
                existingBackup != null ? BrandConfig.ACCENT : BrandConfig.RAISED,
                existingBackup != null ? BrandConfig.BG : BrandConfig.TEXT,
                false, () -> {
                    PulseBackup.Summary res = PulseBackup.restore(a);
                    Toast.makeText(a, res.message, Toast.LENGTH_LONG).show();
                    if (res.ok) {
                        NagService.setOnboardingDone(a, true);
                        NagService.sync(a);
                        dlg.dismiss();
                        if (onFinished != null) onFinished.run();
                    }
                });
        restoreCard.addView(rBtns, new LinearLayout.LayoutParams(-1, -2));
        body.addView(restoreCard, rlp);
    }

    private static void buildStep2(final MainActivity a, LinearLayout body,
                                   final boolean[] keepHome, final boolean[] adbRescue,
                                   final boolean[] keepWifi, final boolean[] time24h,
                                   final Runnable rerender) {
        // Card A: Default Home Launcher
        LinearLayout homeCard = sectionCard(a);
        boolean isDef = LauncherStore.isDefaultLauncher(a);
        LinearLayout hTop = new LinearLayout(a);
        hTop.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout hTxt = new LinearLayout(a);
        hTxt.setOrientation(LinearLayout.VERTICAL);
        hTxt.addView(a.text("Default Home Launcher", 18, BrandConfig.TEXT, true));
        hTxt.addView(a.text(isDef
                        ? "BYD Pulse is currently your Default Home ✓"
                        : "Set BYD Pulse as your car's Home screen and auto-restore it after DiLink reboots.",
                14, isDef ? BrandConfig.GREEN : BrandConfig.SUB, false));
        hTop.addView(hTxt, new LinearLayout.LayoutParams(0, -2, 1f));
        Toggle keepToggle = new Toggle(a);
        keepToggle.setLabel("Keep as Default Home");
        keepToggle.setOn(keepHome[0], false);
        keepToggle.setOnChange(on -> keepHome[0] = on);
        hTop.addView(keepToggle, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
        homeCard.addView(hTop, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout hBtns = new LinearLayout(a);
        LinearLayout.LayoutParams hbp = new LinearLayout.LayoutParams(-1, -2);
        hbp.topMargin = a.dp(12);
        addPillBtn(a, hBtns, "Set Default Home Now", BrandConfig.ACCENT, BrandConfig.BG, false, () -> {
            keepHome[0] = true;
            LauncherStore.setKeepDefaultHome(a, true);
            Toast.makeText(a, "Setting BYD Pulse as Default Home…", Toast.LENGTH_SHORT).show();
            LauncherStore.applyDefaultHomeViaLocalAdb(a, false, 0, () -> a.runOnUiThread(() -> {
                Toast.makeText(a,
                        LauncherStore.isDefaultLauncher(a)
                                ? "Default Home set ✓"
                                : "Tap 'Open Home Settings' if ADB isn't enabled yet",
                        Toast.LENGTH_SHORT).show();
                rerender.run();
            }));
        });
        addPillBtn(a, hBtns, "Open Home Settings", BrandConfig.RAISED, BrandConfig.TEXT, true, () -> {
            LauncherStore.openDefaultLauncherSettings(a);
        });
        homeCard.addView(hBtns, hbp);
        body.addView(homeCard, new LinearLayout.LayoutParams(-1, -2));

        // Card B: ADB Rescue + CarPlay Wi-Fi + 24h Clock
        LinearLayout utilCard = sectionCard(a);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-1, -2);
        ulp.topMargin = a.dp(14);

        AdbRescue.Status st = AdbRescue.inspect(a);
        String adbState = (st.adbEnabled == 1 ? "Standard ADB ON" : "Standard ADB OFF")
                + " · " + (AdbRescue.isTruthy(st.wirelessEnabled) ? "Wireless ON" : "Wireless OFF");
        addToggleRow(a, utilCard,
                "Auto-Restore ADB on Boot",
                adbState + " — keeps local ADB available for Default Home & updates.",
                adbRescue[0], on -> adbRescue[0] = on, false);

        LinearLayout adbBtnRow = new LinearLayout(a);
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(-1, -2);
        abp.topMargin = a.dp(8);
        addPillBtn(a, adbBtnRow, "Enable Both ADB Modes Now", BrandConfig.RAISED, BrandConfig.ACCENT, false, () -> {
            Toast.makeText(a, "Enabling ADB modes…", Toast.LENGTH_SHORT).show();
            AdbRescue.grantAndEnableViaLocalAdb(a, () -> a.runOnUiThread(() -> {
                Toast.makeText(a, "ADB check complete", Toast.LENGTH_SHORT).show();
                rerender.run();
            }));
        });
        utilCard.addView(adbBtnRow, abp);

        addToggleRow(a, utilCard,
                "Keep Wi-Fi ON with CarPlay / Android Auto",
                "Turns Wi-Fi back on if wireless CarPlay or Android Auto disables it.",
                keepWifi[0], on -> keepWifi[0] = on, true);

        addToggleRow(a, utilCard,
                "24-Hour Clock",
                "Show 21:57 instead of 9:57 pm on the Launcher and Trips.",
                time24h[0], on -> time24h[0] = on, true);

        body.addView(utilCard, ulp);
    }

    private static void buildStep3(MainActivity a, LinearLayout body, int mode,
                                   boolean keepHome, boolean adbRescue,
                                   boolean keepWifi, boolean time24h) {
        LinearLayout card = sectionCard(a);
        card.addView(a.text("Your Configuration", 20, BrandConfig.TEXT, true));
        addSummaryRow(a, card, "App Mode", Onboarding.modeLabel(mode), BrandConfig.ACCENT);
        addSummaryRow(a, card, "Default Home",
                LauncherStore.isDefaultLauncher(a)
                        ? "Active ✓" + (keepHome ? " · Auto-restore ON" : "")
                        : (keepHome ? "Auto-restore ON" : "Manual"),
                LauncherStore.isDefaultLauncher(a) ? BrandConfig.GREEN : BrandConfig.TEXT);
        addSummaryRow(a, card, "ADB Rescue", adbRescue ? "ON" : "OFF", BrandConfig.TEXT);
        addSummaryRow(a, card, "Keep Wi-Fi ON (CarPlay / AA)", keepWifi ? "ON" : "OFF", BrandConfig.TEXT);
        addSummaryRow(a, card, "Clock Format", time24h ? "24-Hour" : "12-Hour", BrandConfig.TEXT);

        TextView tip = a.text("Tip: You can switch between Launcher Only and Launcher + Nag Killer, restore a backup, or re-run this wizard anytime in Pulse → System.",
                14, BrandConfig.SUB, false);
        tip.setPadding(0, a.dp(16), 0, 0);
        card.addView(tip);
        body.addView(card, new LinearLayout.LayoutParams(-1, -2));
    }

    private static void applySelections(MainActivity a, int mode, boolean keepHome,
                                        boolean adbRescue, boolean keepWifi, boolean time24h) {
        NagService.setLauncherOnly(a, Onboarding.isLauncherOnlyMode(mode));
        LauncherStore.setKeepDefaultHome(a, keepHome);
        AdbRescue.setEnabled(a, adbRescue);
        AdbRescue.setKeepWifiEnabled(a, keepWifi);
        NagService.setTime24h(a, time24h);
        NagService.setOnboardingDone(a, true);
        if (keepHome && !LauncherStore.isDefaultLauncher(a)) {
            LauncherStore.applyDefaultHomeViaLocalAdb(a, false, 0, null);
        }
        NagService.sync(a);
    }

    private static LinearLayout modeCard(MainActivity a, String title, String badge, String desc,
                                         boolean selected, Runnable onClick) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(a.dp(20), a.dp(18), a.dp(20), a.dp(18));
        GradientDrawable bg = MainActivity.round(selected ? BrandConfig.ACCENT_DEEP : BrandConfig.CARD, a.dp(14));
        bg.setStroke(a.dp(selected ? 2 : 1), selected ? BrandConfig.ACCENT : BrandConfig.LINE);
        card.setBackground(bg);
        card.setClickable(true);
        card.setOnClickListener(v -> onClick.run());

        TextView b = a.text(badge.toUpperCase(), 11, selected ? BrandConfig.ACCENT : BrandConfig.SUB, true);
        b.setLetterSpacing(0.08f);
        card.addView(b);

        TextView t = a.text(title, 20, selected ? BrandConfig.ACCENT : BrandConfig.TEXT, true);
        t.setPadding(0, a.dp(6), 0, a.dp(6));
        card.addView(t);

        TextView d = a.text(desc, 14, BrandConfig.SUB, false);
        d.setLineSpacing(a.dp(3), 1f);
        card.addView(d);

        TextView pick = a.text(selected ? "✓ Selected" : "Tap to select", 13,
                selected ? BrandConfig.ACCENT : BrandConfig.DIM, true);
        pick.setPadding(0, a.dp(14), 0, 0);
        card.addView(pick);
        return card;
    }

    private static LinearLayout sectionCard(MainActivity a) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(a.dp(20), a.dp(16), a.dp(20), a.dp(16));
        GradientDrawable bg = MainActivity.round(BrandConfig.CARD, a.dp(14));
        bg.setStroke(a.dp(1), BrandConfig.LINE);
        c.setBackground(bg);
        return c;
    }

    private static void addPillBtn(MainActivity a, LinearLayout row, String label, int bg, int fg,
                                   boolean marginLeft, Runnable onClick) {
        TextView b = a.text(label, 15, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setBackground(MainActivity.round(bg, a.dp(10)));
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(46), 1f);
        if (marginLeft) lp.leftMargin = a.dp(10);
        row.addView(b, lp);
    }

    private static void addToggleRow(MainActivity a, LinearLayout parent, String title, String sub,
                                     boolean initial, Toggle.OnChange listener, boolean topMargin) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(a.text(title, 16, BrandConfig.TEXT, true));
        txt.addView(a.text(sub, 13, BrandConfig.SUB, false));
        row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));
        Toggle tg = new Toggle(a);
        tg.setLabel(title);
        tg.setOn(initial, false);
        tg.setOnChange(listener);
        row.addView(tg, new LinearLayout.LayoutParams(a.dp(72), a.dp(38)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (topMargin) lp.topMargin = a.dp(14);
        parent.addView(row, lp);
    }

    private static void addSummaryRow(MainActivity a, LinearLayout parent, String k, String v, int vc) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, a.dp(10), 0, a.dp(4));
        TextView key = a.text(k, 15, BrandConfig.SUB, false);
        row.addView(key, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = a.text(v, 15, vc, true);
        val.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(val);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }
}
