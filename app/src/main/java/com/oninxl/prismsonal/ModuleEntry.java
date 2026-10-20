package com.oninxl.prismsonal;

import com.oninxl.prismsonal.hook.HookDispatcher;
import com.oninxl.prismsonal.util.RuntimeLogBridge;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * libxposed 的唯一入口。该类名必须同时写入 META-INF/xposed/java_init.list。
 * 不使用旧版 IXposedHookLoadPackage 或 assets/xposed_init，因此仅面向 API 102。
 */
public final class ModuleEntry extends XposedModule {
    public static final String LOG_TAG = "Prismsonal";
    private static final int LOG_LEVEL_INFO = 4;
    private static final int LOG_LEVEL_ERROR = 6;

    private final HookDispatcher dispatcher = new HookDispatcher(this);
    private final RuntimeLogBridge runtimeLogs = new RuntimeLogBridge(this);

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        // 此日志证明 LSPosed 已在该进程加载本模块的入口类。
        runtimeLogs.setProcessName(param.getProcessName());
        runtimeLogs.installContextBridge();
        info("模块已注入进程: " + param.getProcessName());
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        String packageName = param.getPackageName();
        try {
            runtimeLogs.installContextBridge();
            runtimeLogs.tryAttachCurrentApplication();
            info("已收到包加载回调: " + packageName
                    + "，首个包: " + param.isFirstPackage());
            dispatcher.onPackageLoaded(param);
        } catch (Throwable throwable) {
            error("处理包 " + packageName + " 失败", throwable);
        }
    }

    @Override
    public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        try {
            runtimeLogs.tryAttachSystemContext();
            dispatcher.onSystemServerStarting(param.getClassLoader());
        } catch (Throwable throwable) {
            error("初始化 system_server 模板失败", throwable);
        }
    }

    public void info(String message) {
        log(LOG_LEVEL_INFO, LOG_TAG, message);
        runtimeLogs.info(message);
    }

    public void error(String message, Throwable throwable) {
        log(LOG_LEVEL_ERROR, LOG_TAG, message, throwable);
        runtimeLogs.error(message, throwable);
    }
}
