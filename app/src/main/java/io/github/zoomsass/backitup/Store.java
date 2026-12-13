package io.github.zoomsass.backitup;

import android.content.Context;
import android.content.SharedPreferences;

/** The app's two settings, its one statistic and where the user is in setup. */
final class Store {
    static final String KEY_ENABLED = "enabled";
    static final String KEY_FADE = "fade";
    static final String KEY_COUNT = "back_presses";
    private static final String KEY_SETUP_STEP = "setup_step";
    private static final String KEY_SETUP_RETRIES = "setup_retries";
    private static final String KEY_SETUP_APP_INFO = "setup_visited_app_info";

    private Store() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return prefs(c).getBoolean(KEY_ENABLED, true); }

    static boolean fade(Context c) { return prefs(c).getBoolean(KEY_FADE, true); }

    static long count(Context c) { return prefs(c).getLong(KEY_COUNT, 0); }

    static int setupStep(Context c) { return prefs(c).getInt(KEY_SETUP_STEP, 0); }

    static void setSetupStep(Context c, int step) { prefs(c).edit().putInt(KEY_SETUP_STEP, step).apply(); }

    static int setupRetries(Context c) { return prefs(c).getInt(KEY_SETUP_RETRIES, 0); }

    static void setSetupRetries(Context c, int n) { prefs(c).edit().putInt(KEY_SETUP_RETRIES, n).apply(); }

    static boolean setupVisitedAppInfo(Context c) { return prefs(c).getBoolean(KEY_SETUP_APP_INFO, false); }

    static void setSetupVisitedAppInfo(Context c, boolean v) { prefs(c).edit().putBoolean(KEY_SETUP_APP_INFO, v).apply(); }

    static void countBackPress(Context c) {
        SharedPreferences p = prefs(c);
        p.edit().putLong(KEY_COUNT, p.getLong(KEY_COUNT, 0) + 1).apply();
    }
}
