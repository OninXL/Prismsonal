package com.oninxl.prismsonal.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.SecureRandom;

/**
 * 统一管理模块配置。UI 与注入进程都使用同一个文件名；所有功能默认关闭。
 */
public final class PreferenceStore {
    public static final String MODULE_PACKAGE = "com.oninxl.prismsonal";
    public static final String PREFERENCES_FILE = "prismsonal_preferences";
    /** LSPosed 服务侧配置组。Hook 进程只读取该组，设置页负责同步。 */
    public static final String REMOTE_PREFERENCES_FILE = PREFERENCES_FILE + "_remote";

    // Android 17 SystemUI 的可逆功能。每个 key 都有明确、可观察的行为。
    public static final String KEY_LOCK_SCREEN_HIDE_CLOCK = "systemui_lockscreen_hide_clock";
    public static final String KEY_STATUS_BAR_HIDE_CLOCK = "systemui_statusbar_hide_clock";
    public static final String KEY_STATUS_BAR_HIDE_ALARM = "systemui_statusbar_hide_alarm";
    public static final String KEY_STATUS_BAR_HIDE_VPN = "systemui_statusbar_hide_vpn";
    public static final String KEY_STATUS_BAR_HIDE_BLUETOOTH = "systemui_statusbar_hide_bluetooth";
    public static final String KEY_STATUS_BAR_HIDE_NFC = "systemui_statusbar_hide_nfc";
    public static final String KEY_STATUS_BAR_HIDE_LOCATION = "systemui_statusbar_hide_location";
    public static final String KEY_STATUS_BAR_HIDE_HOTSPOT = "systemui_statusbar_hide_hotspot";
    public static final String KEY_STATUS_BAR_HIDE_HEADSET = "systemui_statusbar_hide_headset";
    public static final String KEY_STATUS_BAR_HIDE_DND = "systemui_statusbar_hide_dnd";
    public static final String KEY_STATUS_BAR_HIDE_VOLUME = "systemui_statusbar_hide_volume";
    public static final String KEY_STATUS_BAR_HIDE_AIRPLANE = "systemui_statusbar_hide_airplane";

    public static final String KEY_STATUS_BAR_HIDE_WIFI = "systemui_statusbar_hide_wifi";
    public static final String KEY_STATUS_BAR_HIDE_WIFI_ACTIVITY = "systemui_statusbar_hide_wifi_activity";
    public static final String KEY_STATUS_BAR_SWAP_WIFI_MOBILE = "systemui_statusbar_swap_wifi_mobile";
    public static final String KEY_STATUS_BAR_NOTIFICATION_LIMIT_ENABLED = "systemui_statusbar_notification_limit_enabled";
    public static final String KEY_STATUS_BAR_HIDE_WIFI_STANDARD = "systemui_statusbar_hide_wifi_standard";
    public static final String KEY_STATUS_BAR_HIDE_BLUETOOTH_BATTERY = "systemui_statusbar_hide_bluetooth_battery";
    public static final String KEY_STATUS_BAR_HIDE_MICROPHONE = "systemui_statusbar_hide_microphone";
    public static final String KEY_STATUS_BAR_HIDE_DATA_SAVER = "systemui_statusbar_hide_data_saver";
    public static final String KEY_STATUS_BAR_HIDE_STEALTH = "systemui_statusbar_hide_stealth";
    public static final String KEY_STATUS_BAR_HIDE_MUTE = "systemui_statusbar_hide_mute";
    public static final String KEY_STATUS_BAR_HIDE_SPEAKERPHONE = "systemui_statusbar_hide_speakerphone";
    public static final String KEY_STATUS_BAR_HIDE_CALL_RECORD = "systemui_statusbar_hide_call_record";
    public static final String KEY_STATUS_BAR_HIDE_CAR = "systemui_statusbar_hide_car";
    public static final String KEY_STATUS_BAR_HIDE_TABLET = "systemui_statusbar_hide_tablet";
    public static final String KEY_STATUS_BAR_HIDE_PC = "systemui_statusbar_hide_pc";
    public static final String KEY_STATUS_BAR_HIDE_PHONE = "systemui_statusbar_hide_phone";
    public static final String KEY_STATUS_BAR_HIDE_STEREO = "systemui_statusbar_hide_stereo";
    public static final String KEY_STATUS_BAR_HIDE_TV = "systemui_statusbar_hide_tv";
    public static final String KEY_STATUS_BAR_HIDE_WIRED_HEADSET = "systemui_statusbar_hide_wired_headset";
    public static final String KEY_STATUS_BAR_HIDE_WIRELESS_HEADSET = "systemui_statusbar_hide_wireless_headset";

    public static final String KEY_STATUS_BAR_WIFI_MODE = "systemui_statusbar_icon_wifi_mode";
    public static final String KEY_STATUS_BAR_WIFI_STANDARD_MODE = "systemui_statusbar_icon_wifi_standard_mode";
    public static final String KEY_STATUS_BAR_HOTSPOT_MODE = "systemui_statusbar_icon_hotspot_mode";
    public static final String KEY_STATUS_BAR_AIRPLANE_MODE = "systemui_statusbar_icon_airplane_mode";
    public static final String KEY_STATUS_BAR_BLUETOOTH_MODE = "systemui_statusbar_icon_bluetooth_mode";
    public static final String KEY_STATUS_BAR_BLUETOOTH_BATTERY_MODE = "systemui_statusbar_icon_bluetooth_battery_mode";
    public static final String KEY_STATUS_BAR_LOCATION_MODE = "systemui_statusbar_icon_location_mode";
    public static final String KEY_STATUS_BAR_MICROPHONE_MODE = "systemui_statusbar_icon_microphone_mode";
    public static final String KEY_STATUS_BAR_NFC_MODE = "systemui_statusbar_icon_nfc_mode";
    public static final String KEY_STATUS_BAR_VPN_MODE = "systemui_statusbar_icon_vpn_mode";
    public static final String KEY_STATUS_BAR_VOLUME_MODE = "systemui_statusbar_icon_volume_mode";
    public static final String KEY_STATUS_BAR_DND_MODE = "systemui_statusbar_icon_dnd_mode";
    public static final String KEY_STATUS_BAR_STEALTH_MODE = "systemui_statusbar_icon_stealth_mode";

    public static final String ICON_MODE_DEFAULT = "0";
    public static final String ICON_MODE_ALWAYS_SHOW = "1";
    public static final String ICON_MODE_ONLY_CONTROL_CENTER = "11";
    public static final String ICON_MODE_ONLY_STATUS_BAR = "12";
    public static final String ICON_MODE_ALWAYS_HIDE = "2";

    public static final String[] ICON_MODE_KEYS = {
            KEY_STATUS_BAR_WIFI_MODE,
            KEY_STATUS_BAR_WIFI_STANDARD_MODE,
            KEY_STATUS_BAR_HOTSPOT_MODE,
            KEY_STATUS_BAR_AIRPLANE_MODE,
            KEY_STATUS_BAR_BLUETOOTH_MODE,
            KEY_STATUS_BAR_BLUETOOTH_BATTERY_MODE,
            KEY_STATUS_BAR_LOCATION_MODE,
            KEY_STATUS_BAR_MICROPHONE_MODE,
            KEY_STATUS_BAR_NFC_MODE,
            KEY_STATUS_BAR_VPN_MODE,
            KEY_STATUS_BAR_VOLUME_MODE,
            KEY_STATUS_BAR_DND_MODE,
            KEY_STATUS_BAR_STEALTH_MODE
    };

    private static final String[] LEGACY_ICON_HIDE_KEYS = {
            KEY_STATUS_BAR_HIDE_WIFI,
            KEY_STATUS_BAR_HIDE_WIFI_STANDARD,
            KEY_STATUS_BAR_HIDE_HOTSPOT,
            KEY_STATUS_BAR_HIDE_AIRPLANE,
            KEY_STATUS_BAR_HIDE_BLUETOOTH,
            KEY_STATUS_BAR_HIDE_BLUETOOTH_BATTERY,
            KEY_STATUS_BAR_HIDE_LOCATION,
            KEY_STATUS_BAR_HIDE_MICROPHONE,
            KEY_STATUS_BAR_HIDE_NFC,
            KEY_STATUS_BAR_HIDE_VPN,
            KEY_STATUS_BAR_HIDE_VOLUME,
            KEY_STATUS_BAR_HIDE_DND,
            KEY_STATUS_BAR_HIDE_STEALTH
    };

    public static final String KEY_STATUS_BAR_HIDE_BATTERY_ICON = "systemui_statusbar_hide_battery_icon";
    public static final String KEY_STATUS_BAR_HIDE_BATTERY_PERCENT = "systemui_statusbar_hide_battery_percent";
    public static final String KEY_STATUS_BAR_HIDE_BATTERY_PERCENT_MARK = "systemui_statusbar_hide_battery_percent_mark";
    public static final String KEY_STATUS_BAR_HIDE_BATTERY_CHARGING = "systemui_statusbar_hide_battery_charging";

    public static final String KEY_STATUS_BAR_HIDE_NO_SIM = "systemui_statusbar_hide_no_sim";
    public static final String KEY_STATUS_BAR_HIDE_SIM1 = "systemui_statusbar_hide_sim1";
    public static final String KEY_STATUS_BAR_HIDE_SIM2 = "systemui_statusbar_hide_sim2";
    public static final String KEY_STATUS_BAR_HIDE_HD = "systemui_statusbar_hide_hd";
    public static final String KEY_STATUS_BAR_HIDE_ROAMING = "systemui_statusbar_hide_roaming";
    public static final String KEY_STATUS_BAR_HIDE_VOWIFI = "systemui_statusbar_hide_vowifi";
    public static final String KEY_STATUS_BAR_HIDE_VOLTE = "systemui_statusbar_hide_volte";
    public static final String KEY_STATUS_BAR_MOBILE_TYPE_CUSTOM_ENABLED = "systemui_statusbar_mobile_type_custom_enabled";
    public static final String KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED = "systemui_statusbar_clock_custom_enabled";

    public static final String KEY_STATUS_BAR_NETWORK_SPEED_ENABLED = "systemui_statusbar_network_speed_enabled";
    public static final String KEY_STATUS_BAR_BATTERY_INFO_ENABLED = "systemui_statusbar_battery_info_enabled";
    public static final String KEY_STATUS_BAR_DEVICE_TEMPERATURE_ENABLED = "systemui_statusbar_device_temperature_enabled";
    public static final String KEY_STATUS_BAR_BATTERY_STYLE_ENABLED = "systemui_statusbar_battery_style_enabled";
    public static final String KEY_NAVIGATION_CUSTOM_ENABLED = "navigation_custom_enabled";

    // 仅用于校验跨进程日志广播来源，不属于功能开关。
    public static final String KEY_RUNTIME_LOG_TOKEN = "runtime_log_token";

    public static final String[] SYSTEM_UI_FEATURE_KEYS = {
            KEY_STATUS_BAR_HIDE_WIFI_ACTIVITY,
            KEY_STATUS_BAR_SWAP_WIFI_MOBILE,
            KEY_STATUS_BAR_HIDE_BATTERY_ICON,
            KEY_STATUS_BAR_HIDE_BATTERY_PERCENT,
            KEY_STATUS_BAR_HIDE_BATTERY_PERCENT_MARK,
            KEY_STATUS_BAR_HIDE_BATTERY_CHARGING,
            KEY_STATUS_BAR_HIDE_NO_SIM,
            KEY_STATUS_BAR_HIDE_SIM1,
            KEY_STATUS_BAR_HIDE_SIM2,
            KEY_STATUS_BAR_HIDE_HD,
            KEY_STATUS_BAR_HIDE_ROAMING,
            KEY_STATUS_BAR_HIDE_VOWIFI,
            KEY_STATUS_BAR_HIDE_VOLTE,
            KEY_STATUS_BAR_MOBILE_TYPE_CUSTOM_ENABLED,
            KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED,
            KEY_STATUS_BAR_NETWORK_SPEED_ENABLED,
            KEY_STATUS_BAR_BATTERY_INFO_ENABLED,
            KEY_STATUS_BAR_DEVICE_TEMPERATURE_ENABLED,
            KEY_STATUS_BAR_BATTERY_STYLE_ENABLED,
            KEY_NAVIGATION_CUSTOM_ENABLED
    };

    // 0.1.x 的分类总开关没有实际行为。升级后仅用于重置时清理，绝不迁移为真实功能。
    private static final String[] LEGACY_PLACEHOLDER_KEYS = {
            "systemui_lock_screen_enabled",
            "systemui_status_bar_enabled",
            "systemui_navigation_bar_enabled",
            "systemui_notification_panel_enabled",
            "systemui_control_center_enabled",
            "systemui_other_enabled",
            "performance_charging_enabled",
            "performance_thermal_enabled",
            "performance_power_saver_enabled",
            "performance_mode_enabled"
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

    /** 将 0.3.0 的布尔隐藏项无损迁移为五档显示策略。 */
    public static void migrateIconDisplayModes(Context context) {
        SharedPreferences preferences = local(context);
        SharedPreferences.Editor editor = preferences.edit();
        boolean changed = false;
        for (int index = 0; index < ICON_MODE_KEYS.length; index++) {
            String legacyKey = LEGACY_ICON_HIDE_KEYS[index];
            Object legacyValue = preferences.getAll().get(legacyKey);
            if (preferences.contains(ICON_MODE_KEYS[index]) || !(legacyValue instanceof Boolean)) {
                continue;
            }
            editor.putString(ICON_MODE_KEYS[index], (Boolean) legacyValue
                    ? ICON_MODE_ALWAYS_HIDE : ICON_MODE_DEFAULT);
            editor.remove(legacyKey);
            changed = true;
        }
        // 该项已从图标管理移除，避免旧远程配置继续干预系统界面。
        if (preferences.contains(KEY_STATUS_BAR_HIDE_MUTE)) {
            editor.remove(KEY_STATUS_BAR_HIDE_MUTE);
            changed = true;
        }
        if (changed) {
            editor.apply();
        }
    }

    public static String getIconMode(Context context, String key) {
        return local(context).getString(key, ICON_MODE_DEFAULT);
    }

    public static boolean isIconModeActive(String mode) {
        return !ICON_MODE_DEFAULT.equals(mode);
    }

    public static boolean hidesIconInStatusBar(String mode) {
        return ICON_MODE_ALWAYS_HIDE.equals(mode) || ICON_MODE_ONLY_CONTROL_CENTER.equals(mode);
    }

    public static boolean isFeatureKey(String key) {
        return key != null && (key.startsWith("systemui_") || key.startsWith("navigation_"));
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
        for (String key : local(context).getAll().keySet()) {
            if (isFeatureKey(key)) {
                editor.remove(key);
            }
        }
        for (String key : LEGACY_PLACEHOLDER_KEYS) {
            editor.remove(key);
        }
        editor.apply();
    }

}
