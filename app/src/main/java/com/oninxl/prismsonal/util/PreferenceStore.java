package com.oninxl.prismsonal.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.SecureRandom;
import java.util.Arrays;

/**
 * 统一管理模块配置。UI 与注入进程都使用同一个文件名；所有功能默认关闭。
 */
public final class PreferenceStore {
    public static final String MODULE_PACKAGE = "com.oninxl.prismsonal";
    public static final String PREFERENCES_FILE = "prismsonal_preferences";
    /** LSPosed 服务侧配置组。Hook 进程只读取该组，设置页负责同步。 */
    public static final String REMOTE_PREFERENCES_FILE = PREFERENCES_FILE + "_remote";

    // SystemUI 配置 key。
    public static final String KEY_SYSTEM_UI_LOCK_SCREEN = "systemui_lock_screen_enabled";
    public static final String KEY_SYSTEM_UI_STATUS_BAR = "systemui_status_bar_enabled";
    public static final String KEY_SYSTEM_UI_NAVIGATION_BAR = "systemui_navigation_bar_enabled";
    public static final String KEY_SYSTEM_UI_NOTIFICATION_PANEL = "systemui_notification_panel_enabled";
    public static final String KEY_SYSTEM_UI_CONTROL_CENTER = "systemui_control_center_enabled";
    public static final String KEY_SYSTEM_UI_OTHER = "systemui_other_enabled";

    // 电池与性能配置 key。
    public static final String KEY_PERFORMANCE_CHARGING = "performance_charging_enabled";
    public static final String KEY_PERFORMANCE_THERMAL = "performance_thermal_enabled";
    public static final String KEY_PERFORMANCE_POWER_SAVER = "performance_power_saver_enabled";
    public static final String KEY_PERFORMANCE_MODE = "performance_mode_enabled";

    // 仅用于校验跨进程日志广播来源，不属于功能开关。
    public static final String KEY_RUNTIME_LOG_TOKEN = "runtime_log_token";

    private static final String[] FEATURE_KEYS = {
            KEY_SYSTEM_UI_LOCK_SCREEN,
            KEY_SYSTEM_UI_STATUS_BAR,
            KEY_SYSTEM_UI_NAVIGATION_BAR,
            KEY_SYSTEM_UI_NOTIFICATION_PANEL,
            KEY_SYSTEM_UI_CONTROL_CENTER,
            KEY_SYSTEM_UI_OTHER,
            KEY_PERFORMANCE_CHARGING,
            KEY_PERFORMANCE_THERMAL,
            KEY_PERFORMANCE_POWER_SAVER,
            KEY_PERFORMANCE_MODE
    };

    private PreferenceStore() {
    }

    public static SharedPreferences local(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFERENCES_FILE, Context.MODE_PRIVATE);
    }

    public static void ensureRuntimeLogToken(Context context) {
        SharedPreferences preferences = local(context);
        if (preferences.contains(KEY_RUNTIME_LOG_TOKEN)) {
            return;
        }
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        preferences.edit()
                .putString(KEY_RUNTIME_LOG_TOKEN, Base64.encodeToString(bytes, Base64.NO_WRAP))
                // 日志桥会在其他进程启动时立刻读取该值，首次创建必须同步落盘。
                .commit();
    }

    public static boolean isFeatureKey(String key) {
        return Arrays.asList(FEATURE_KEYS).contains(key);
    }

    public static boolean isFeatureEnabled(Context context, String key) {
        return isFeatureKey(key) && local(context).getBoolean(key, false);
    }

    /** UI 开关只写入固定的本地文件；远程同步由 RemotePreferenceBridge 统一处理。 */
    public static void setFeatureEnabled(Context context, String key, boolean enabled) {
        if (!isFeatureKey(key)) {
            return;
        }
        local(context).edit().putBoolean(key, enabled).apply();
    }

    public static void resetAllFeatures(Context context) {
        SharedPreferences.Editor editor = local(context).edit();
        for (String key : FEATURE_KEYS) {
            editor.remove(key);
        }
        editor.apply();
    }

}
