package com.oninxl.prismsonal.util;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** 接收经令牌验证的注入进程诊断日志，并在后台写入模块私有目录。 */
public final class RuntimeLogReceiver extends BroadcastReceiver {
    public static final String ACTION_RUNTIME_LOG =
            "com.oninxl.prismsonal.action.RUNTIME_LOG";
    public static final String EXTRA_TOKEN = "token";
    public static final String EXTRA_LEVEL = "level";
    public static final String EXTRA_PROCESS = "process";
    public static final String EXTRA_MESSAGE = "message";
    public static final String EXTRA_TIMESTAMP = "timestamp";
    private static final int MAX_MESSAGE_LENGTH = 16 * 1024;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ACTION_RUNTIME_LOG.equals(intent.getAction())) {
            return;
        }
        String expectedToken = PreferenceStore.local(context)
                .getString(PreferenceStore.KEY_RUNTIME_LOG_TOKEN, null);
        String receivedToken = intent.getStringExtra(EXTRA_TOKEN);
        if (!isValidToken(expectedToken, receivedToken)) {
            return;
        }

        String message = intent.getStringExtra(EXTRA_MESSAGE);
        if (message == null) {
            return;
        }
        if (message.length() > MAX_MESSAGE_LENGTH) {
            message = message.substring(0, MAX_MESSAGE_LENGTH) + "\n[日志已截断]";
        }
        String level = safeExtra(intent.getStringExtra(EXTRA_LEVEL), "INFO");
        String process = safeExtra(intent.getStringExtra(EXTRA_PROCESS), "unknown");
        long timestamp = intent.getLongExtra(EXTRA_TIMESTAMP, System.currentTimeMillis());

        PendingResult pendingResult = goAsync();
        String finalMessage = message;
        LogTaskExecutor.IO.execute(() -> {
            try {
                RuntimeLogStore.append(context, timestamp, level, process, finalMessage);
            } finally {
                pendingResult.finish();
            }
        });
    }

    private static boolean isValidToken(String expected, String received) {
        if (expected == null || received == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                received.getBytes(StandardCharsets.UTF_8));
    }

    private static String safeExtra(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }
}
