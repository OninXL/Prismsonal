package com.oninxl.prismsonal.hook;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;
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
            if (RemotePreferenceReader.isAnyEnabled(module, PreferenceStore.SYSTEM_UI_FEATURE_KEYS)
                    || RemotePreferenceReader.isAnyIconModeActive(module)) {
                systemUiHooks.prepare(classLoader);
            } else {
                module.info("SystemUI 所有已实现功能均关闭，跳过 Hook 安装");
            }
        }
    }

    public void onSystemServerStarting(ClassLoader classLoader) {
        module.info("system_server 已进入作用域；没有已验证的 Android 17 服务端功能，因此不安装 Hook");
    }
}
