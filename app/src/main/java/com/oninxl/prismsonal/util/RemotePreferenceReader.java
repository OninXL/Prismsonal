package com.oninxl.prismsonal.util;

import io.github.libxposed.api.XposedInterface;

/**
 * 只允许在 LSPosed 注入进程中使用的远程配置读取器。
 * 与设置应用使用的 PreferenceStore 分离，避免设置进程解析 compileOnly API。
 */
public final class RemotePreferenceReader {
    private RemotePreferenceReader() {
    }

    public static boolean isEnabled(XposedInterface module, String key) {
        try {
            return module.getRemotePreferences(PreferenceStore.REMOTE_PREFERENCES_FILE)
                    .getBoolean(key, false);
        } catch (Throwable ignored) {
            // 配置尚未创建、框架暂不可用时采用最安全的默认值：关闭功能。
            return false;
        }
    }

    public static boolean isAnyEnabled(XposedInterface module, String... keys) {
        for (String key : keys) {
            if (isEnabled(module, key)) {
                return true;
            }
        }
        return false;
    }

    public static int getInt(XposedInterface module, String key, int fallback) {
        try {
            return module.getRemotePreferences(PreferenceStore.REMOTE_PREFERENCES_FILE)
                    .getInt(key, fallback);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    public static String getString(XposedInterface module, String key, String fallback) {
        try {
            String value = module.getRemotePreferences(PreferenceStore.REMOTE_PREFERENCES_FILE)
                    .getString(key, fallback);
            return value == null ? fallback : value;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    public static String getIconMode(XposedInterface module, String key) {
        return getString(module, key, PreferenceStore.ICON_MODE_DEFAULT);
    }

    public static boolean isAnyIconModeActive(XposedInterface module) {
        for (String key : PreferenceStore.ICON_MODE_KEYS) {
            if (PreferenceStore.isIconModeActive(getIconMode(module, key))) {
                return true;
            }
        }
        return false;
    }
}
