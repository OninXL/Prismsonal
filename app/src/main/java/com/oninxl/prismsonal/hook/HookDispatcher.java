package com.oninxl.prismsonal.hook;

import com.oninxl.prismsonal.ModuleEntry;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * 按进程分发 Hook，避免把所有 ROM 相关代码堆积到 ModuleEntry。
 * 新功能应在对应的 Hooks 类中实现，并且只在确认包名、类名和方法签名后启用。
 */
public final class HookDispatcher {
    private static final String PACKAGE_SYSTEM_UI = "com.android.systemui";
    private final ModuleEntry module;
    private final SystemUiHooks systemUiHooks;

    public HookDispatcher(ModuleEntry module) {
        this.module = module;
        systemUiHooks = new SystemUiHooks(module);
    }

    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        String packageName = param.getPackageName();
        ClassLoader classLoader = param.getDefaultClassLoader();

        if (PACKAGE_SYSTEM_UI.equals(packageName)) {
            // 图标开关是在 SystemUI 运行后才可能改变的。始终安装轻量的拦截点，
            // 由每次回调读取远程偏好，避免因启动时读取到旧值而需要多次重启。
            systemUiHooks.prepare(classLoader);
        }
    }

    public void onSystemServerStarting(ClassLoader classLoader) {
        module.info("system_server 已进入作用域；没有已验证的 Android 17 服务端功能，因此不安装 Hook");
    }
}
