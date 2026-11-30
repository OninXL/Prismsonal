package com.oninxl.prismsonal.util;

import android.content.Context;
import android.content.Intent;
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
    public static final String ACTION_NETWORK_SPEED_SETTINGS_CHANGED =
            MODULE_PACKAGE + ".action.NETWORK_SPEED_SETTINGS_CHANGED";

    // Android 17 状态栏功能。每个 key 都有明确、可观察的行为。
    public static final String KEY_STATUS_BAR_HIDE_CLOCK = "systemui_statusbar_hide_clock";
    public static final String KEY_STATUS_BAR_HIDE_ALARM = "systemui_statusbar_hide_alarm";
    public static final String KEY_STATUS_BAR_HIDE_VPN = "systemui_statusbar_hide_vpn";
    private static final String KEY_STATUS_BAR_HIDE_BLUETOOTH = "systemui_statusbar_hide_bluetooth";
    public static final String KEY_STATUS_BAR_HIDE_NFC = "systemui_statusbar_hide_nfc";
    public static final String KEY_STATUS_BAR_HIDE_LOCATION = "systemui_statusbar_hide_location";
    public static final String KEY_STATUS_BAR_HIDE_HOTSPOT = "systemui_statusbar_hide_hotspot";
    public static final String KEY_STATUS_BAR_HIDE_HEADSET = "systemui_statusbar_hide_headset";
    public static final String KEY_STATUS_BAR_HIDE_DND = "systemui_statusbar_hide_dnd";
    public static final String KEY_STATUS_BAR_HIDE_VOLUME = "systemui_statusbar_hide_volume";
    public static final String KEY_STATUS_BAR_HIDE_AIRPLANE = "systemui_statusbar_hide_airplane";

    public static final String KEY_STATUS_BAR_SWAP_WIFI_MOBILE = "systemui_statusbar_swap_wifi_mobile";
    public static final String KEY_STATUS_BAR_NOTIFICATION_LIMIT_ENABLED = "systemui_statusbar_notification_limit_enabled";
    public static final String KEY_STATUS_BAR_HIDE_WIFI_STANDARD = "systemui_statusbar_hide_wifi_standard";
    private static final String KEY_STATUS_BAR_HIDE_BLUETOOTH_BATTERY =
            "systemui_statusbar_hide_bluetooth_battery";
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
    /** 隐藏系统蓝牙标识，同时让蓝牙电量图标不受默认屏蔽策略影响。 */
    public static final String KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY =
            "systemui_statusbar_bluetooth_battery_only";

    // 0.3.0 曾使用五档显示策略。保留旧 key 仅用于一次性迁移，不再供功能读取。
    private static final String[] OLD_ICON_MODE_KEYS = {
            "systemui_statusbar_icon_wifi_mode",
            "systemui_statusbar_icon_wifi_standard_mode",
            "systemui_statusbar_icon_hotspot_mode",
            "systemui_statusbar_icon_airplane_mode",
            "systemui_statusbar_icon_bluetooth_mode",
            "systemui_statusbar_icon_bluetooth_battery_mode",
            "systemui_statusbar_icon_location_mode",
            "systemui_statusbar_icon_microphone_mode",
            "systemui_statusbar_icon_nfc_mode",
            "systemui_statusbar_icon_vpn_mode",
            "systemui_statusbar_icon_volume_mode",
            "systemui_statusbar_icon_dnd_mode",
            "systemui_statusbar_icon_stealth_mode"
    };

    private static final String[] ICON_HIDE_KEYS = {
            null,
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


    public static final String KEY_STATUS_BAR_MOBILE_SIGNAL_MODE =
            "systemui_statusbar_mobile_signal_mode";
    public static final String KEY_STATUS_BAR_MOBILE_DUAL_ROW_ENABLED =
            "systemui_statusbar_mobile_dual_row_enabled";
    public static final String KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED = "systemui_statusbar_clock_custom_enabled";
    public static final String KEY_STATUS_BAR_CLOCK_SHOW_SECONDS = "systemui_statusbar_clock_show_seconds";

    public static final String KEY_STATUS_BAR_NETWORK_SPEED_ENABLED = "systemui_statusbar_network_speed_enabled";
    public static final String KEY_STATUS_BAR_BATTERY_INFO_ENABLED = "systemui_statusbar_battery_info_enabled";

    // 仅用于校验跨进程日志广播来源，不属于功能开关。
    public static final String KEY_RUNTIME_LOG_TOKEN = "runtime_log_token";

    public static final String[] SYSTEM_UI_FEATURE_KEYS = {
            KEY_STATUS_BAR_SWAP_WIFI_MOBILE,
            KEY_STATUS_BAR_HIDE_WIFI_STANDARD,
            KEY_STATUS_BAR_HIDE_HOTSPOT,
            KEY_STATUS_BAR_HIDE_AIRPLANE,
            KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY,
            KEY_STATUS_BAR_HIDE_LOCATION,
            KEY_STATUS_BAR_HIDE_MICROPHONE,
            KEY_STATUS_BAR_HIDE_NFC,
            KEY_STATUS_BAR_HIDE_VPN,
            KEY_STATUS_BAR_HIDE_VOLUME,
            KEY_STATUS_BAR_HIDE_DND,
            KEY_STATUS_BAR_HIDE_STEALTH,
            KEY_STATUS_BAR_MOBILE_SIGNAL_MODE,
            KEY_STATUS_BAR_MOBILE_DUAL_ROW_ENABLED,
            KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED,
            KEY_STATUS_BAR_NETWORK_SPEED_ENABLED,
            KEY_STATUS_BAR_BATTERY_INFO_ENABLED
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

    /** 已从界面和 Hook 中移除的配置，设置页启动时同步删除远程残留。 */
    private static final String[] REMOVED_FEATURE_KEYS = {
            "systemui_statusbar_clock_format",
            "systemui_statusbar_clock_align",
            "systemui_statusbar_clock_fixed_width",
            "systemui_statusbar_clock_left_margin",
            "systemui_statusbar_clock_right_margin",
            "systemui_statusbar_clock_vertical_offset",
            "systemui_statusbar_mobile_type_custom_enabled",
            "systemui_statusbar_mobile_type_custom_text",
            "systemui_statusbar_hide_wifi",
            "systemui_statusbar_hide_no_sim",
            "systemui_statusbar_hide_sim1",
            "systemui_statusbar_hide_sim2",
            "systemui_statusbar_hide_hd",
            "systemui_statusbar_hide_roaming",
            "systemui_statusbar_hide_vowifi",
            "systemui_statusbar_hide_volte",
            "systemui_statusbar_icon_wifi_mode",
            "systemui_statusbar_hide_battery_icon",
            "systemui_statusbar_hide_battery_percent",
            "systemui_statusbar_hide_battery_percent_mark",
            "systemui_statusbar_hide_battery_charging",
            "systemui_statusbar_battery_style_enabled",
            "systemui_statusbar_battery_text_size",
            "systemui_statusbar_battery_bold",
            "systemui_statusbar_battery_left_margin",
            "systemui_statusbar_battery_right_margin",
            "systemui_statusbar_battery_vertical_offset",
            "systemui_statusbar_device_temperature_enabled",
            "systemui_statusbar_device_temperature_content",
            "systemui_statusbar_device_temperature_hide_unit",
            "systemui_statusbar_device_temperature_single_line",
            "systemui_statusbar_device_temperature_reverse",
            "systemui_statusbar_device_temperature_interval",
            "systemui_statusbar_device_temperature_at_right",
            "systemui_statusbar_device_temperature_text_size",
            "systemui_statusbar_device_temperature_bold",
            "systemui_statusbar_device_temperature_align",
            "systemui_statusbar_device_temperature_fixed_width",
            "systemui_statusbar_device_temperature_left_margin",
            "systemui_statusbar_device_temperature_right_margin",
            "systemui_statusbar_device_temperature_vertical_offset",
            "systemui_statusbar_battery_info_decimal",
            "systemui_statusbar_network_speed_fixed_width",
            "systemui_statusbar_network_speed_left_margin",
            "systemui_statusbar_network_speed_right_margin",
            "systemui_statusbar_network_speed_vertical_offset",
            "systemui_statusbar_battery_info_fixed_width",
            "systemui_statusbar_battery_info_left_margin",
            "systemui_statusbar_battery_info_right_margin",
            "systemui_statusbar_battery_info_vertical_offset",
            "systemui_statusbar_network_speed_align",
            "systemui_statusbar_battery_info_align",
            "systemui_statusbar_network_speed_at_right",
            "systemui_statusbar_network_speed_at_left",
            "systemui_statusbar_battery_info_at_right",
            "systemui_statusbar_network_speed_hide_unit",
            "systemui_statusbar_network_speed_clock_style",
            "systemui_statusbar_network_speed_icon",
            "systemui_statusbar_battery_info_current_raw",
            "systemui_lockscreen_hide_clock",
            "navigation_custom_enabled",
            "navigation_custom_height_portrait",
            "navigation_custom_height_landscape",
            "navigation_custom_frame_height_portrait",
            "navigation_custom_frame_height_landscape"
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

    /** 将旧的五档图标策略回退为简单开关，同时合并蓝牙显示规则。 */
    public static void migrateIconDisplayModes(Context context) {
        SharedPreferences preferences = local(context);
        SharedPreferences.Editor editor = preferences.edit();
        boolean changed = false;
        for (int index = 0; index < OLD_ICON_MODE_KEYS.length; index++) {
            String modeKey = OLD_ICON_MODE_KEYS[index];
            String legacyKey = ICON_HIDE_KEYS[index];
            Object modeValue = preferences.getAll().get(modeKey);
            if (legacyKey != null && modeValue instanceof String && !preferences.contains(legacyKey)) {
                String mode = (String) modeValue;
                boolean hidden = "2".equals(mode) || "11".equals(mode) || "12".equals(mode);
                editor.putBoolean(legacyKey, hidden);
                changed = true;
            }
            if (preferences.contains(modeKey)) {
                editor.remove(modeKey);
                changed = true;
            }
        }
        boolean legacyBluetoothHidden = preferences.getBoolean(KEY_STATUS_BAR_HIDE_BLUETOOTH, false);
        if (legacyBluetoothHidden) {
            editor.putBoolean(KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY, true);
            changed = true;
        }
        if (preferences.contains(KEY_STATUS_BAR_HIDE_BLUETOOTH)) {
            editor.remove(KEY_STATUS_BAR_HIDE_BLUETOOTH);
            changed = true;
        }
        if (preferences.contains(KEY_STATUS_BAR_HIDE_BLUETOOTH_BATTERY)) {
            editor.remove(KEY_STATUS_BAR_HIDE_BLUETOOTH_BATTERY);
            changed = true;
        }
        // 该项已从图标管理移除，避免旧远程配置继续干预系统界面。
        if (preferences.contains(KEY_STATUS_BAR_HIDE_MUTE)) {
            editor.remove(KEY_STATUS_BAR_HIDE_MUTE);
            changed = true;
        }
        if (preferences.contains("systemui_statusbar_hide_wifi_activity")) {
            editor.remove("systemui_statusbar_hide_wifi_activity");
            changed = true;
        }
        Object mobileSignalMode = preferences.getAll().get(KEY_STATUS_BAR_MOBILE_SIGNAL_MODE);
        if (mobileSignalMode != null && !(mobileSignalMode instanceof String
                && ("0".equals(mobileSignalMode) || "1".equals(mobileSignalMode)))) {
            // 0.4.0 移除了“仅在连接时显示”和“仅显示上网卡”，升级后回退为默认策略。
            editor.putString(KEY_STATUS_BAR_MOBILE_SIGNAL_MODE, "0");
            changed = true;
        }
        changed |= migrateTextIndicatorDefaultSize(editor, preferences,
                "systemui_statusbar_network_speed_text_size");
        changed |= migrateTextIndicatorDefaultSize(editor, preferences,
                "systemui_statusbar_battery_info_text_size");
        Object oldClockFormat = preferences.getAll().get("systemui_statusbar_clock_format");
        if (!preferences.contains(KEY_STATUS_BAR_CLOCK_SHOW_SECONDS) && oldClockFormat instanceof String) {
            String format = (String) oldClockFormat;
            boolean quoted = false;
            boolean seconds = false;
            for (int i = 0; i < format.length(); i++) {
                char c = format.charAt(i);
                if (c == '\'') {
                    if (i + 1 < format.length() && format.charAt(i + 1) == '\'') i++;
                    else quoted = !quoted;
                } else if (!quoted && c == 's') {
                    seconds = true;
                    break;
                }
            }
            editor.putBoolean(KEY_STATUS_BAR_CLOCK_SHOW_SECONDS, seconds);
            changed = true;
        }
        for (String key : REMOVED_FEATURE_KEYS) {
            if (preferences.contains(key)) {
                editor.remove(key);
                changed = true;
            }
        }
        if (changed) {
            // 迁移必须在远程偏好同步前完成，避免 SystemUI 读取到旧的混合配置。
            editor.commit();
        }
    }

    /** 将旧版直接使用 13sp 的默认值收紧为双行状态栏信息适用的 7sp。 */
    private static boolean migrateTextIndicatorDefaultSize(SharedPreferences.Editor editor,
            SharedPreferences preferences, String key) {
        Object value = preferences.getAll().get(key);
        if (value instanceof Integer && (Integer) value == 13) {
            editor.putInt(key, 7);
            return true;
        }
        return false;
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
        // 调整图标后用户通常会立刻重启 SystemUI。同步提交可避免它读取到旧配置。
        local(context).edit().putBoolean(key, enabled).commit();
        notifyNetworkSpeedSettingsChanged(context, key);
    }

    /** 列表类功能与开关共用同步写入，避免返回设置页时显示值落后于远程 Hook 配置。 */
    public static void setStringValue(Context context, String key, String value) {
        if (!isFeatureKey(key) || value == null) {
            return;
        }
        local(context).edit().putString(key, value).commit();
        notifyNetworkSpeedSettingsChanged(context, key);
    }

    public static String getStringValue(Context context, String key, String fallback) {
        if (!isFeatureKey(key)) {
            return fallback;
        }
        Object value = local(context).getAll().get(key);
        return value instanceof String ? (String) value : fallback;
    }

    /** 数值设置与开关使用同一存储和同步路径，避免滑块页面重建后回退到 XML 默认值。 */
    public static int getIntValue(Context context, String key, int fallback) {
        if (!isFeatureKey(key)) {
            return fallback;
        }
        Object value = local(context).getAll().get(key);
        return value instanceof Integer ? (Integer) value : fallback;
    }

    public static void setIntValue(Context context, String key, int value) {
        if (!isFeatureKey(key)) {
            return;
        }
        local(context).edit().putInt(key, value).commit();
        notifyNetworkSpeedSettingsChanged(context, key);
    }

    private static void notifyNetworkSpeedSettingsChanged(Context context, String key) {
        if (key.startsWith("systemui_statusbar_network_speed_")) {
            context.getApplicationContext().sendBroadcast(new Intent(
                    ACTION_NETWORK_SPEED_SETTINGS_CHANGED).setPackage("com.android.systemui"));
        }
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
        editor.commit();
    }

}
