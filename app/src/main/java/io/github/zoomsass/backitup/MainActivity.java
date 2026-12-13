package io.github.zoomsass.backitup;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * The app's one screen. On a small (cover) screen it's a single column; on a large
 * (inner) screen the Back button sits on the left and everything else on the right.
 */
public class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {

    // Colours: Material You (wallpaper) colours on Android 12+, a fixed palette before.
    private int accent, accentDeep, bgTop, bgBottom;
    private static final int TEXT = 0xFFF5F5F7;
    private static final int TEXT_DIM = 0xB3F5F5F7;
    private static final int CARD = 0x14FFFFFF;
    private static final int CARD_STROKE = 0x1FFFFFFF;
    private static final int GOOD = 0xFF4ADE80;
    private static final int IDLE = 0xFFFBBF24;

    private boolean wide;
    private BackButtonView backButton;
    private View statusDot;
    private TextView statusTitle, statusBody, countView, savedView;
    private LinearLayout setupRow;
    private TextView setupButton;

    // Guided setup. Apps installed outside an app store have their Accessibility switch
    // greyed out until "Allow restricted settings" is chosen in App info, and that option
    // only appears after the user has tried the switch once. So the steps are:
    // try the switch, allow it in App info, then turn it on.
    private static final int STEP_START = 0;
    private static final int STEP_TRIED_SWITCH = 1;
    private static final int STEP_ALLOW = 2;
    private static final int STEP_TURN_ON = 3;
    private static final int STEP_TRIED_AGAIN = 4;
    private static final int STEP_IN_APP_INFO = 5;
    private Switch enabledSwitch, fadeSwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        resolveColors();
        wide = getResources().getConfiguration().smallestScreenWidthDp >= 600;

        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{bgTop, bgBottom}));
        root.addView(wide ? buildUnfolded() : buildFolded(),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(root);
        backButton.backUp(400);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Store.prefs(this).registerOnSharedPreferenceChangeListener(this);
        afterReturningFromSettings();
        refresh();
    }

    @Override
    protected void onPause() {
        Store.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onPause();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        refresh();
    }

    // ---- Layouts ----

    /** Cover screen: one scrolling column. */
    private View buildFolded() {
        LinearLayout col = column();
        col.setPadding(dp(20), dp(16), dp(20), dp(28));
        col.addView(hero(dp(150), 40, "Unfold me. It's literally what I'm for."));
        col.addView(statusCard(), cardParams());
        col.addView(counterCard(), cardParams());
        col.addView(settingsCard(), cardParams());
        col.addView(footer());
        return scroll(col);
    }

    /** Inner screen: padlock on the left, the rest on the right. */
    private View buildUnfolded() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(32), dp(24), dp(32), dp(24));

        LinearLayout left = column();
        left.setGravity(Gravity.CENTER);
        left.addView(hero(dp(240), 56, "Ah. Much roomier."));
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout right = column();
        right.setPadding(dp(16), dp(8), 0, dp(8));
        right.addView(statusCard(), cardParams());
        right.addView(counterCard(), cardParams());
        right.addView(settingsCard(), cardParams());
        right.addView(footer());
        ScrollView rs = scroll(right);
        rs.setVerticalScrollBarEnabled(false);
        row.addView(rs, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.15f));
        return row;
    }

    // ---- Pieces ----

    private View hero(int iconSize, int titleSp, String quip) {
        LinearLayout col = column();
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        backButton = new BackButtonView(this);
        backButton.setColors(accent, accentDeep);
        col.addView(backButton, new LinearLayout.LayoutParams(iconSize, iconSize));

        TextView title = text("Back It Up", titleSp, TEXT, Typeface.create("sans-serif-black", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(-0.02f);
        col.addView(title);

        TextView tagline = text("It presses Back for you.\nThat's the whole app.", 16, TEXT_DIM, null);
        tagline.setGravity(Gravity.CENTER);
        tagline.setLineSpacing(0, 1.15f);
        tagline.setPadding(0, dp(6), 0, 0);
        col.addView(tagline);

        TextView chip = text(quip, 13, accent, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setPadding(dp(14), dp(7), dp(14), dp(7));
        chip.setBackground(rounded(withAlpha(accent, 0x22), withAlpha(accent, 0x55), dp(100)));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.topMargin = dp(16);
        cp.bottomMargin = dp(20);
        col.addView(chip, cp);
        return col;
    }

    private View statusCard() {
        LinearLayout card = card();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        head.addView(statusDot, new LinearLayout.LayoutParams(dp(12), dp(12)));
        statusTitle = text("", 22, TEXT, Typeface.create("sans-serif-black", Typeface.NORMAL));
        statusTitle.setPadding(dp(12), 0, 0, 0);
        head.addView(statusTitle);
        card.addView(head);

        statusBody = text("", 15, TEXT_DIM, null);
        statusBody.setPadding(0, dp(8), 0, 0);
        statusBody.setLineSpacing(0, 1.15f);
        card.addView(statusBody);

        setupRow = column();
        setupRow.setPadding(0, dp(16), 0, 0);
        setupButton = pill("Set it up", true, v -> nextSetupStep());
        setupRow.addView(setupButton, fullWidth());
        card.addView(setupRow);
        return card;
    }

    private View counterCard() {
        LinearLayout card = card();
        card.addView(label("BACK PRESSES PERFORMED ON YOUR BEHALF"));
        countView = text("0", wide ? 72 : 60, TEXT, Typeface.create("sans-serif-black", Typeface.NORMAL));
        countView.setIncludeFontPadding(false);
        countView.setPadding(0, dp(6), 0, dp(4));
        card.addView(countView);
        savedView = text("", 14, TEXT_DIM, null);
        card.addView(savedView);
        return card;
    }

    private View settingsCard() {
        LinearLayout card = card();
        card.addView(label("SETTINGS (BOTH OF THEM)"));
        enabledSwitch = switchRow(card, "Back It Up", "The whole app, basically.", Store.KEY_ENABLED);
        View divider = new View(this);
        divider.setBackgroundColor(CARD_STROKE);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(4);
        dlp.bottomMargin = dp(4);
        card.addView(divider, dlp);
        fadeSwitch = switchRow(card, "Fancy fade", "So subtle you'll swear it isn't there. It is. Probably.", Store.KEY_FADE);
        return card;
    }

    private View footer() {
        TextView t = text("Built for foldables. Non-foldables too, with considerably more effort.", 12, TEXT_DIM, null);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        return t;
    }

    // ---- State ----

    private void refresh() {
        if (statusTitle == null) return;
        boolean service = isServiceEnabled();
        boolean on = Store.enabled(this);

        if (!service) {
            statusTitle.setText("Not running.");
            int step = Store.setupStep(this);
            if (step == STEP_ALLOW) {
                statusBody.setText(Store.setupRetries(this) > 0 || restrictedSettingsAllowed() == Boolean.FALSE && Store.setupVisitedAppInfo(this)
                        ? "Not allowed yet. In App info, tap ⋮, then Allow restricted settings."
                        : "Switch greyed out? Allow it in App info first.");
                setupButton.setText("Allow it");
            } else if (step == STEP_TURN_ON) {
                statusBody.setText(restrictedSettingsAllowed() == Boolean.TRUE
                        ? "Allowed. Now switch Back It Up on."
                        : "Now switch Back It Up on.");
                setupButton.setText("Turn it on");
            } else {
                statusBody.setText("Back It Up needs its accessibility switch turned on before it can do its one job.");
                setupButton.setText("Set it up");
            }
            dot(IDLE);
            setupRow.setVisibility(View.VISIBLE);
        } else if (!on) {
            statusTitle.setText("On strike.");
            statusBody.setText("You turned it off. It's fine. It isn't hurt.");
            dot(IDLE);
            setupRow.setVisibility(View.GONE);
        } else {
            statusTitle.setText("Doing its one job.");
            statusBody.setText("Unfold your locked phone and notice nothing. That's the point.");
            dot(GOOD);
            setupRow.setVisibility(View.GONE);
        }
        backButton.setDim(!service || !on);

        long count = Store.count(this);
        countView.setText(String.valueOf(count));
        savedView.setText(savedLine(count));

        setChecked(enabledSwitch, on);
        setChecked(fadeSwitch, Store.fade(this));
        fadeSwitch.setEnabled(on);
    }

    // ---- Guided setup ----

    private void nextSetupStep() {
        switch (Store.setupStep(this)) {
            case STEP_ALLOW:
                Store.setSetupStep(this, STEP_IN_APP_INFO);
                Store.setSetupVisitedAppInfo(this, true);
                openAppInfo();
                guide(Store.setupRetries(this) > 0
                        ? "No Allow restricted settings? Turn off Auto Blocker in Settings first."
                        : "Tap ⋮ at the top right, then Allow restricted settings.");
                break;
            case STEP_TURN_ON:
                Store.setSetupStep(this, STEP_TRIED_AGAIN);
                openAccessibility();
                guide("Tap Installed apps, then Back It Up, and switch it on.");
                break;
            default:
                Store.setSetupStep(this, STEP_TRIED_SWITCH);
                openAccessibility();
                guide(restrictedSettingsAllowed() == Boolean.TRUE
                        ? "Tap Installed apps, then Back It Up, and switch it on."
                        : "Tap Installed apps, then Back It Up. It'll be greyed out. Tap it anyway, then come back here.");
        }
    }

    private void afterReturningFromSettings() {
        if (isServiceEnabled()) {
            Store.setSetupStep(this, STEP_START);
            Store.setSetupRetries(this, 0);
            Store.setSetupVisitedAppInfo(this, false);
            return;
        }
        Boolean allowed = restrictedSettingsAllowed();
        int step = Store.setupStep(this);
        if (step == STEP_TRIED_SWITCH) {
            // Still off after trying. If Android says the switch isn't restricted, skip App info.
            Store.setSetupStep(this, allowed == Boolean.TRUE ? STEP_TURN_ON : STEP_ALLOW);
        } else if (step == STEP_IN_APP_INFO) {
            // Back from App info: move on unless Android says it's still not allowed.
            Store.setSetupStep(this, allowed == Boolean.FALSE ? STEP_ALLOW : STEP_TURN_ON);
        } else if (step == STEP_TRIED_AGAIN) {
            Store.setSetupRetries(this, Store.setupRetries(this) + 1);
            Store.setSetupStep(this, STEP_ALLOW);
        }
    }

    /**
     * Whether Android allows this app's restricted settings (the greyed-out Accessibility
     * switch). TRUE or FALSE when Android says; null when it won't, in which case the setup
     * steps just move on in order.
     */
    private Boolean restrictedSettingsAllowed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return Boolean.TRUE; // no such restriction
        try {
            AppOpsManager ops = getSystemService(AppOpsManager.class);
            int mode = ops.unsafeCheckOpNoThrow("android:access_restricted_settings",
                    android.os.Process.myUid(), getPackageName());
            if (mode == AppOpsManager.MODE_ALLOWED) return Boolean.TRUE;
            if (mode == AppOpsManager.MODE_ERRORED || mode == AppOpsManager.MODE_IGNORED) return Boolean.FALSE;
        } catch (Exception ignored) { }
        return null;
    }

    /** Opens this app's own page in Accessibility settings, or the list if that isn't supported. */
    private void openAccessibility() {
        Intent details = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS");
        details.putExtra(Intent.EXTRA_COMPONENT_NAME, new ComponentName(this, UnfoldService.class).flattenToString());
        try {
            startActivity(details);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
    }

    private void openAppInfo() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    /** A toast shown over the Settings screen just opened. */
    private void guide(String message) {
        getWindow().getDecorView().postDelayed(
                () -> Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show(), 400);
    }

    /** Roughly 1.5 s per Back press you didn't have to do yourself. */
    private static String savedLine(long count) {
        if (count == 0) return "Zero so far. It's waiting. Patiently.";
        double seconds = count * 1.5;
        if (seconds < 60) {
            return "About " + Math.round(seconds) + " seconds of your life back. Spend them wisely.";
        }
        long minutes = Math.round(seconds / 60);
        if (minutes < 60) {
            return "About " + minutes + (minutes == 1 ? " minute" : " minutes")
                    + " of your life back. Go outside or something.";
        }
        return "About " + String.format(Locale.UK, "%.1f", seconds / 3600)
                + " hours of your life back. A thank-you card would be nice.";
    }

    private boolean isServiceEnabled() {
        String list = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(list)) return false;
        ComponentName me = new ComponentName(this, UnfoldService.class);
        for (String s : list.split(":")) {
            if (s.equalsIgnoreCase(me.flattenToString()) || s.equalsIgnoreCase(me.flattenToShortString())) return true;
        }
        return false;
    }

    // ---- Building blocks ----

    private void resolveColors() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            accent = getColor(android.R.color.system_accent1_200);
            accentDeep = getColor(android.R.color.system_accent1_800);
            bgTop = blend(getColor(android.R.color.system_accent1_900), 0xFF000000, 0.35f);
            bgBottom = blend(getColor(android.R.color.system_neutral1_900), 0xFF000000, 0.55f);
        } else {
            accent = 0xFFB9A7FF;
            accentDeep = 0xFF2E1F6B;
            bgTop = 0xFF1E1747;
            bgBottom = 0xFF07070C;
        }
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private ScrollView scroll(View child) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setClipToPadding(false);
        s.addView(child);
        return s;
    }

    private LinearLayout card() {
        LinearLayout c = column();
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        c.setBackground(rounded(CARD, CARD_STROKE, dp(28)));
        return c;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams lp = fullWidth();
        lp.bottomMargin = dp(14);
        return lp;
    }

    private LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView text(String s, int sp, int color, Typeface tf) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (tf != null) t.setTypeface(tf);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 11, accent, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLetterSpacing(0.12f);
        return t;
    }

    private TextView pill(String s, boolean filled, View.OnClickListener click) {
        TextView t = text(s, 16, filled ? accentDeep : TEXT, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(20), dp(14), dp(20), dp(14));
        GradientDrawable shape = rounded(filled ? accent : 0x00000000, filled ? 0 : withAlpha(TEXT, 0x55), dp(100));
        t.setBackground(new RippleDrawable(
                ColorStateList.valueOf(withAlpha(filled ? accentDeep : TEXT, 0x33)), shape, null));
        t.setClickable(true);
        t.setOnClickListener(click);
        return t;
    }

    private Switch switchRow(LinearLayout parent, String title, String subtitle, String key) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        LinearLayout texts = column();
        texts.addView(text(title, 17, TEXT, Typeface.create("sans-serif-medium", Typeface.NORMAL)));
        TextView sub = text(subtitle, 13, TEXT_DIM, null);
        sub.setPadding(0, dp(2), 0, 0);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{accent, 0xFFBFC3CC}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{withAlpha(accent, 0x77), 0x44FFFFFF}));
        sw.setChecked(Store.prefs(this).getBoolean(key, true));
        sw.setOnCheckedChangeListener((b, checked) -> {
            if (Store.prefs(this).getBoolean(key, true) == checked) return; // set by refresh(), not the user
            b.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            Store.prefs(this).edit().putBoolean(key, checked).apply();
        });
        row.addView(sw);
        row.setOnClickListener(v -> { if (sw.isEnabled()) sw.toggle(); });
        parent.addView(row);
        return sw;
    }

    private void setChecked(Switch sw, boolean checked) {
        if (sw.isChecked() != checked) sw.setChecked(checked);
    }

    private void dot(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        d.setStroke(dp(3), withAlpha(color, 0x44));
        statusDot.setBackground(d);
    }

    private GradientDrawable rounded(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static int blend(int a, int b, float t) {
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
