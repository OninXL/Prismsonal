package com.oninxl.prismsonal.util;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 在设置应用与 LSPosed 服务之间同步配置。
 *
 * <p>本地配置用于设置页自身恢复状态；远程配置组是所有 Hook 进程唯一读取来源。
 * 服务晚于设置页连接时会执行完整同步，避免首次启动的配置丢失。</p>
 */
public final class RemotePreferenceBridge {
    private static final Object INSTANCE_LOCK = new Object();
    private static RemotePreferenceBridge instance;

    private final Context appContext;
    private final SharedPreferences localPreferences;
    private volatile SharedPreferences remotePreferences;
    private boolean listenerRegistered;

    private final SharedPreferences.OnSharedPreferenceChangeListener localChangeListener =
            (preferences, key) -> {
                if (key == null) {
                    syncAllToRemote();
                } else {
                    syncOneToRemote(key);
                }
            };

    private RemotePreferenceBridge(Context context) {
        appContext = context.getApplicationContext();
        localPreferences = PreferenceStore.local(appContext);
    }

    public static void initialize(Context context) {
        synchronized (INSTANCE_LOCK) {
            if (instance == null) {
                instance = new RemotePreferenceBridge(context);
                instance.start();
            }
        }
    }

    /** 设置页诊断使用：只有远程值和本地值相同才可认为 Hook 进程能读到当前配置。 */
    public static boolean isFeatureSynced(Context context, String key) {
        return isValueSynced(context, key);
    }

    /** 布尔开关与列表选项共用的同步判定。 */
    public static boolean isValueSynced(Context context, String key) {
        RemotePreferenceBridge current;
        synchronized (INSTANCE_LOCK) {
            current = instance;
        }
        if (current == null) {
            return false;
        }
        SharedPreferences remote = current.remotePreferences;
        if (remote == null) {
            return false;
        }
        try {
            Object localValue = PreferenceStore.local(context).getAll().get(key);
            Object remoteValue = remote.getAll().get(key);
            return Objects.equals(localValue, remoteValue);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isRemoteServiceConnected() {
        RemotePreferenceBridge current;
        synchronized (INSTANCE_LOCK) {
            current = instance;
        }
        return current != null && current.remotePreferences != null;
    }

    private void start() {
        if (!listenerRegistered) {
            localPreferences.registerOnSharedPreferenceChangeListener(localChangeListener);
            listenerRegistered = true;
        }
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService service) {
                try {
                    remotePreferences = service.getRemotePreferences(
                            PreferenceStore.REMOTE_PREFERENCES_FILE);
                    syncAllToRemote();
                } catch (Throwable ignored) {
                    // LSPosed 正在重启或暂不可用时保留本地配置，下次绑定会重试同步。
                    remotePreferences = null;
                }
            }

            @Override
            public void onServiceDied(XposedService service) {
                remotePreferences = null;
            }
        });
    }

    private void syncAllToRemote() {
        SharedPreferences remote = remotePreferences;
        if (remote == null) {
            return;
        }
        try {
            Map<String, ?> localValues = new HashMap<>(localPreferences.getAll());
            Map<String, ?> remoteValues = new HashMap<>(remote.getAll());
            SharedPreferences.Editor editor = remote.edit();
            boolean changed = false;

            for (String key : remoteValues.keySet()) {
                if (!localValues.containsKey(key)) {
                    editor.remove(key);
                    changed = true;
                }
            }
            for (Map.Entry<String, ?> entry : localValues.entrySet()) {
                if (!Objects.equals(remoteValues.get(entry.getKey()), entry.getValue())) {
                    writeValue(editor, entry.getKey(), entry.getValue());
                    changed = true;
                }
            }
            if (changed) {
                // SystemUI 可能在用户切换开关后立即重启，不能让远程配置停留在异步队列中。
                editor.commit();
            }
        } catch (Throwable ignored) {
            // 远程服务异常不能影响设置页，服务恢复后完整同步会再次执行。
        }
    }

    private void syncOneToRemote(String key) {
        SharedPreferences remote = remotePreferences;
        if (remote == null) {
            return;
        }
        try {
            SharedPreferences.Editor editor = remote.edit();
            Map<String, ?> localValues = localPreferences.getAll();
            if (localValues.containsKey(key)) {
                writeValue(editor, key, localValues.get(key));
            } else {
                editor.remove(key);
            }
            editor.commit();
        } catch (Throwable ignored) {
            // 保留本地值；下次服务重连时会补全同步。
        }
    }

    @SuppressWarnings("unchecked")
    private static void writeValue(SharedPreferences.Editor editor, String key, Object value) {
        if (value instanceof Boolean) {
            editor.putBoolean(key, (Boolean) value);
        } else if (value instanceof Integer) {
            editor.putInt(key, (Integer) value);
        } else if (value instanceof Long) {
            editor.putLong(key, (Long) value);
        } else if (value instanceof Float) {
            editor.putFloat(key, (Float) value);
        } else if (value instanceof String) {
            editor.putString(key, (String) value);
        } else if (value instanceof Set<?>) {
            editor.putStringSet(key, (Set<String>) value);
        }
    }
}
