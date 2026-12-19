package com.kurdish.tv;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent presentation preferences for the TV experience.
 * The existing application identity/package name is intentionally unchanged.
 */
public final class TvExperienceSettings {
    private static final String PREFS = "tv_experience";
    private static final String KEY_LIST_STYLE = "list_style";
    private static final String KEY_COLOR_THEME = "color_theme";
    private static final String KEY_INFO_BAR_STYLE = "info_bar_style";
    private static final String KEY_VOLUME_STYLE = "volume_style";

    public static final int LIST_STYLE_COUNT = 8;
    public static final int COLOR_THEME_COUNT = 8;
    public static final int INFO_BAR_STYLE_COUNT = 5;
    public static final int VOLUME_STYLE_COUNT = 2;

    public static final String[] LIST_STYLE_NAMES = {
        "Classic rows", "Glass cards", "Compact receiver", "Poster tiles",
        "Logo-first rows", "Wide broadcast rows", "Minimal list", "Premium gradient"
    };
    public static final String[] COLOR_THEME_NAMES = {
        "Midnight Purple", "Ocean Blue", "Emerald", "Ruby", "Amber",
        "Arctic", "Graphite", "Royal Gold"
    };

    // ARGB palette pairs: primary surface and accent.
    private static final int[][] PALETTES = {
        {0xff171126, 0xffb12cff},
        {0xff10243a, 0xff28a9ff},
        {0xff102b24, 0xff20c997},
        {0xff32151d, 0xffff5364},
        {0xff302313, 0xffffb52e},
        {0xff172b35, 0xff69d8ed},
        {0xff202329, 0xffaab4c2},
        {0xff292113, 0xffe6bd55}
    };

    private final SharedPreferences preferences;

    public TvExperienceSettings(Context context) {
        preferences = context.getApplicationContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private int bounded(String key, int fallback, int count) {
        int value = preferences.getInt(key, fallback);
        return value >= 0 && value < count ? value : fallback;
    }

    public int getListStyle() { return bounded(KEY_LIST_STYLE, 0, LIST_STYLE_COUNT); }
    public void setListStyle(int value) {
        preferences.edit().putInt(KEY_LIST_STYLE, clamp(value, LIST_STYLE_COUNT)).apply();
    }

    public int getColorTheme() { return bounded(KEY_COLOR_THEME, 0, COLOR_THEME_COUNT); }
    public void setColorTheme(int value) {
        preferences.edit().putInt(KEY_COLOR_THEME, clamp(value, COLOR_THEME_COUNT)).apply();
    }

    public int getInfoBarStyle() { return bounded(KEY_INFO_BAR_STYLE, 0, INFO_BAR_STYLE_COUNT); }
    public void setInfoBarStyle(int value) {
        preferences.edit().putInt(KEY_INFO_BAR_STYLE, clamp(value, INFO_BAR_STYLE_COUNT)).apply();
    }

    public int getVolumeStyle() { return bounded(KEY_VOLUME_STYLE, 0, VOLUME_STYLE_COUNT); }
    public void setVolumeStyle(int value) {
        preferences.edit().putInt(KEY_VOLUME_STYLE, clamp(value, VOLUME_STYLE_COUNT)).apply();
    }

    public int getSurfaceColor() { return PALETTES[getColorTheme()][0]; }
    public int getAccentColor() { return PALETTES[getColorTheme()][1]; }

    public static int clamp(int value, int count) {
        return Math.max(0, Math.min(count - 1, value));
    }
}
