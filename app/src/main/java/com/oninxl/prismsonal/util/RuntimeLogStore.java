package com.oninxl.prismsonal.util;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 模块 App 私有目录内的轮转日志。接收器是唯一写入方，UI 只在后台线程读取。
 */
public final class RuntimeLogStore {
    private static final Object FILE_LOCK = new Object();
    private static final String DIRECTORY_NAME = "runtime-log";
    private static final String CURRENT_FILE_NAME = "runtime.log";
    private static final String PREVIOUS_FILE_NAME = "runtime.log.1";
    private static final long MAX_FILE_SIZE_BYTES = 512L * 1024L;
    private static final int MAX_VIEW_CHARACTERS = 256 * 1024;

    private RuntimeLogStore() {
    }

    public static void append(
            Context context,
            long timestamp,
            String level,
            String processName,
            String message
    ) {
        String line = formatLine(timestamp, level, processName, message);
        byte[] data = line.getBytes(StandardCharsets.UTF_8);
        synchronized (FILE_LOCK) {
            File directory = getDirectory(context);
            if (!directory.exists() && !directory.mkdirs()) {
                return;
            }
            File current = new File(directory, CURRENT_FILE_NAME);
            if (current.length() + data.length > MAX_FILE_SIZE_BYTES) {
                rotate(directory, current);
            }
            try (FileOutputStream stream = new FileOutputStream(current, true)) {
                stream.write(data);
            } catch (IOException ignored) {
                // 日志不能影响模块和系统进程的正常运行。
            }
        }
    }

    public static String readForDisplay(Context context) {
        synchronized (FILE_LOCK) {
            File directory = getDirectory(context);
            StringBuilder output = new StringBuilder();
            appendFile(output, new File(directory, PREVIOUS_FILE_NAME));
            appendFile(output, new File(directory, CURRENT_FILE_NAME));
            if (output.length() == 0) {
                return "暂无已保存的模块运行日志。\n\n打开模块设置后重启目标作用域进程，新的注入记录会自动出现。";
            }
            if (output.length() > MAX_VIEW_CHARACTERS) {
                return "日志过长，仅显示最新部分：\n\n"
                        + output.substring(output.length() - MAX_VIEW_CHARACTERS);
            }
            return output.toString();
        }
    }

    public static void clear(Context context) {
        synchronized (FILE_LOCK) {
            File directory = getDirectory(context);
            deleteIfExists(new File(directory, CURRENT_FILE_NAME));
            deleteIfExists(new File(directory, PREVIOUS_FILE_NAME));
        }
    }

    private static File getDirectory(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), DIRECTORY_NAME);
    }

    private static void rotate(File directory, File current) {
        File previous = new File(directory, PREVIOUS_FILE_NAME);
        deleteIfExists(previous);
        if (!current.renameTo(previous)) {
            try (FileOutputStream ignored = new FileOutputStream(current, false)) {
                // 无法重命名时清空当前文件，保证日志文件大小有上限。
            } catch (IOException ignored) {
                // 保持原日志；下一次写入会再次尝试轮转。
            }
        }
    }

    private static void appendFile(StringBuilder output, File file) {
        if (!file.isFile()) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                output.append(buffer, 0, count);
            }
        } catch (IOException ignored) {
            // 个别日志文件读取失败时仍可返回另一份轮转日志。
        }
    }

    private static String formatLine(long timestamp, String level, String processName, String message) {
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date(timestamp));
        return time + " [" + level + "] [" + processName + "] " + message + "\n";
    }

    private static void deleteIfExists(File file) {
        if (file.exists() && !file.delete()) {
            // 文件系统瞬时不可用时不抛异常，避免影响 UI 线程以外的调用方。
        }
    }
}
