package com.hidenoti.os4notihide;

public final class Constants {
    private Constants() {
    }

    public static final String TAG = "OS4NotiHide";
    public static final String PREFS_GROUP = "os4notihide_prefs";
    public static final String LOCAL_PREFS_NAME = "os4notihide_local";

    public static final String KEY_ENABLE_SETTINGS = "enable_settings_importance";
    public static final String KEY_ENABLE_SYSTEMUI = "enable_systemui_hide";
    /**
     * When false (default): hide icons for importance <= 1 (IMPORTANCE_MIN / 低).
     * When true: hide icons for importance <= 2 (IMPORTANCE_LOW / 中 及以下).
     */
    public static final String KEY_HIDE_LOW_IMPORTANCE = "hide_low_importance_too";

    public static final String PKG_SETTINGS = "com.android.settings";
    public static final String PKG_SYSTEMUI = "com.android.systemui";
}
