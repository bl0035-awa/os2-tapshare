package io.github.os2tapshare.tapshare;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;

/**
 * Persisted Material 3 appearance settings.
 *
 * appearance: 0 = follow system, 1 = light, 2 = dark.
 * color mode: 0 = Material You dynamic colors, 1 = classic M3 baseline.
 */
final class M3Theme {

    private static final String PREFS = "tapshare_ui";
    private static final String KEY_APPEARANCE = "appearance";
    private static final String KEY_COLOR_MODE = "color_mode";

    static final int APPEARANCE_SYSTEM = 0;
    static final int APPEARANCE_LIGHT = 1;
    static final int APPEARANCE_DARK = 2;
    static final int COLOR_DYNAMIC = 0;
    static final int COLOR_BASELINE = 1;

    private M3Theme() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static int getAppearance(Context context) {
        int value = prefs(context).getInt(KEY_APPEARANCE, APPEARANCE_SYSTEM);
        return value == APPEARANCE_LIGHT || value == APPEARANCE_DARK
                ? value : APPEARANCE_SYSTEM;
    }

    static int getColorMode(Context context) {
        int value = prefs(context).getInt(KEY_COLOR_MODE, COLOR_DYNAMIC);
        return value == COLOR_BASELINE ? COLOR_BASELINE : COLOR_DYNAMIC;
    }

    static void setAppearance(Context context, int mode) {
        prefs(context).edit().putInt(KEY_APPEARANCE, mode).apply();
    }

    static void setColorMode(Context context, int mode) {
        prefs(context).edit().putInt(KEY_COLOR_MODE, mode).apply();
    }

    static boolean isDark(Context context) {
        int mode = getAppearance(context);
        if (mode == APPEARANCE_DARK) {
            return true;
        }
        if (mode == APPEARANCE_LIGHT) {
            return false;
        }
        int uiMode = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Must be called before super.onCreate() in an Activity.
     */
    static boolean apply(Activity activity) {
        boolean dark = isDark(activity);
        activity.setTheme(dark ? R.style.Theme_TapShare_Dark
                : R.style.Theme_TapShare_Light);
        return dark;
    }

    static M3Palette palette(Context context, boolean dark) {
        boolean dynamic = getColorMode(context) == COLOR_DYNAMIC
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        return M3Palette.resolve(context, dark, dynamic);
    }

    static boolean dynamicColorAvailable() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
    }
}
