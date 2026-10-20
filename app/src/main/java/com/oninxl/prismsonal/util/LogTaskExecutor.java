package com.oninxl.prismsonal.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 单线程处理日志 I/O，避免日志读写阻塞 UI 或注入目标进程。 */
public final class LogTaskExecutor {
    public static final ExecutorService IO = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "PrismsonalLogIo");
        thread.setDaemon(true);
        return thread;
    });
    public static final Handler MAIN = new Handler(Looper.getMainLooper());

    private LogTaskExecutor() {
    }
}
