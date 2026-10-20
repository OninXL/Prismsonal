package com.oninxl.prismsonal.util;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.hook.HookTemplate;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 将 LSPosed 进程内日志安全地转交给模块设置应用。
 * Application.attach 是稳定框架方法，Hook 只完成日志桥接并始终继续原调用。
 */
public final class RuntimeLogBridge {
    private static final int MAX_PENDING_RECORDS = 100;

    private final ModuleEntry module;
    private final ConcurrentLinkedQueue<LogRecord> pendingRecords = new ConcurrentLinkedQueue<>();
    private volatile String processName = "unknown";
    private volatile Context senderContext;
    private volatile String token;
    private volatile Context pendingContext;
    private volatile SharedPreferences observedRemotePreferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener remotePreferenceListener =
            (preferences, key) -> {
                if (!PreferenceStore.KEY_RUNTIME_LOG_TOKEN.equals(key)) {
                    return;
                }
                Context context = pendingContext;
                if (context != null) {
                    onContextAvailable(context);
                }
            };

    public RuntimeLogBridge(ModuleEntry module) {
        this.module = module;
    }

    public void setProcessName(String processName) {
        this.processName = processName == null ? "unknown" : processName;
    }

    public void installContextBridge() {
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            new HookTemplate(module).interceptOnce(
                    "prismsonal.runtime-log.application-attach",
                    attach,
                    chain -> {
                        Object result = chain.proceed();
                        Object application = chain.getThisObject();
                        if (application instanceof Application) {
                            onContextAvailable(((Application) application).getApplicationContext());
                        }
                        return result;
                    });
        } catch (Throwable throwable) {
            // 保留到 LSPosed 日志；桥接失败绝不影响目标应用的 Application 初始化。
            module.log(6, ModuleEntry.LOG_TAG, "安装运行日志桥接失败", throwable);
        }
    }

    /** 对已完成 attach 的应用进程进行回退连接，避免错过早期生命周期。 */
    public void tryAttachCurrentApplication() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method currentApplication = activityThread.getDeclaredMethod("currentApplication");
            Object application = currentApplication.invoke(null);
            if (application instanceof Application) {
                onContextAvailable(((Application) application).getApplicationContext());
            }
        } catch (Throwable ignored) {
            // 进程尚未创建 Application 时，Application.attach Hook 会负责后续连接。
        }
    }

    public void info(String message) {
        record("INFO", message);
    }

    public void error(String message, Throwable throwable) {
        String detail = throwable == null ? message : message + "\n" + Log.getStackTraceString(throwable);
        record("ERROR", detail);
    }

    /**
     * system_server 不会执行应用的 attach 生命周期。这里仅在系统服务启动回调中调用，
     * 反射失败时不向外抛出，保证日志功能永远不能影响系统服务。
     */
    public void tryAttachSystemContext() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method currentThread = activityThread.getDeclaredMethod("currentActivityThread");
            Object thread = currentThread.invoke(null);
            if (thread == null) {
                return;
            }
            Method getSystemContext = activityThread.getDeclaredMethod("getSystemContext");
            Object context = getSystemContext.invoke(thread);
            if (context instanceof Context) {
                onContextAvailable((Context) context);
            }
        } catch (Throwable ignored) {
            // 部分 ROM 限制隐藏 API；LSPosed 原日志仍可完整记录 system_server 事件。
        }
    }

    private void onContextAvailable(Context context) {
        if (context == null) {
            return;
        }
        Context applicationContext = context.getApplicationContext();
        pendingContext = applicationContext == null ? context : applicationContext;
        String remoteToken;
        try {
            SharedPreferences remotePreferences = module.getRemotePreferences(
                    PreferenceStore.REMOTE_PREFERENCES_FILE);
            observeRemotePreferences(remotePreferences);
            remoteToken = remotePreferences
                    .getString(PreferenceStore.KEY_RUNTIME_LOG_TOKEN, null);
        } catch (Throwable ignored) {
            module.log(4, ModuleEntry.LOG_TAG, "运行日志桥暂未取得远程配置");
            return;
        }
        if (remoteToken == null || remoteToken.isEmpty()) {
            module.log(4, ModuleEntry.LOG_TAG, "运行日志桥等待设置应用创建日志令牌");
            return;
        }
        senderContext = pendingContext;
        token = remoteToken;
        flushPending();
        module.info("运行日志桥已连接: " + processName);
    }

    /**
     * 设置页晚于目标进程启动时，监听远程令牌变化后自动补连，避免要求用户再次重启。
     */
    private synchronized void observeRemotePreferences(SharedPreferences remotePreferences) {
        if (observedRemotePreferences == remotePreferences) {
            return;
        }
        if (observedRemotePreferences != null) {
            try {
                observedRemotePreferences.unregisterOnSharedPreferenceChangeListener(
                        remotePreferenceListener);
            } catch (Throwable ignored) {
                // 远程实现不支持移除监听时，无须影响 Hook 进程。
            }
        }
        observedRemotePreferences = remotePreferences;
        try {
            remotePreferences.registerOnSharedPreferenceChangeListener(remotePreferenceListener);
        } catch (Throwable ignored) {
            // 即使远程实现不支持监听，启动阶段与 Application.attach 的补连仍然有效。
        }
    }

    private void record(String level, String message) {
        LogRecord record = new LogRecord(System.currentTimeMillis(), level, processName, message);
        if (senderContext == null || token == null) {
            enqueue(record);
            return;
        }
        send(record);
    }

    private void enqueue(LogRecord record) {
        while (pendingRecords.size() >= MAX_PENDING_RECORDS) {
            pendingRecords.poll();
        }
        pendingRecords.offer(record);
    }

    private void flushPending() {
        LogRecord record;
        while ((record = pendingRecords.poll()) != null) {
            send(record);
        }
    }

    private void send(LogRecord record) {
        Context context = senderContext;
        String currentToken = token;
        if (context == null || currentToken == null) {
            enqueue(record);
            return;
        }
        Intent intent = new Intent(RuntimeLogReceiver.ACTION_RUNTIME_LOG)
                .setComponent(new ComponentName(
                        PreferenceStore.MODULE_PACKAGE,
                        RuntimeLogReceiver.class.getName()))
                .putExtra(RuntimeLogReceiver.EXTRA_TOKEN, currentToken)
                .putExtra(RuntimeLogReceiver.EXTRA_LEVEL, record.level)
                .putExtra(RuntimeLogReceiver.EXTRA_PROCESS, record.processName)
                .putExtra(RuntimeLogReceiver.EXTRA_MESSAGE, record.message)
                .putExtra(RuntimeLogReceiver.EXTRA_TIMESTAMP, record.timestamp);
        try {
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {
            // 系统限制或模块 App 被停用时丢弃当前记录，不影响被 Hook 的目标进程。
        }
    }

    private static final class LogRecord {
        final long timestamp;
        final String level;
        final String processName;
        final String message;

        LogRecord(long timestamp, String level, String processName, String message) {
            this.timestamp = timestamp;
            this.level = level;
            this.processName = processName;
            this.message = message;
        }
    }
}
