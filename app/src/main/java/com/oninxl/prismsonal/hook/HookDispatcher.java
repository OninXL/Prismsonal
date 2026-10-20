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
    private static final String PACKAGE_SECURITY_CENTER = "com.miui.securitycenter";
    private static final String PACKAGE_POWER_KEEPER = "com.miui.powerkeeper";
    private static final String PACKAGE_JOYOSE = "com.xiaomi.joyose";

    private final ModuleEntry module;
    private final SystemUiHooks systemUiHooks;
    private final SecurityServiceHooks securityServiceHooks;
    private final PowerPerformanceHooks powerPerformanceHooks;

    public HookDispatcher(ModuleEntry module) {
        this.module = module;
        systemUiHooks = new SystemUiHooks(module);
        securityServiceHooks = new SecurityServiceHooks(module);
        powerPerformanceHooks = new PowerPerformanceHooks(module);
    }

    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        String packageName = param.getPackageName();
        ClassLoader classLoader = param.getDefaultClassLoader();

        if (PACKAGE_SYSTEM_UI.equals(packageName)) {
            if (RemotePreferenceReader.isAnyEnabled(module,
                    PreferenceStore.KEY_SYSTEM_UI_LOCK_SCREEN,
                    PreferenceStore.KEY_SYSTEM_UI_STATUS_BAR,
                    PreferenceStore.KEY_SYSTEM_UI_NAVIGATION_BAR,
                    PreferenceStore.KEY_SYSTEM_UI_NOTIFICATION_PANEL,
                    PreferenceStore.KEY_SYSTEM_UI_CONTROL_CENTER,
                    PreferenceStore.KEY_SYSTEM_UI_OTHER)) {
                systemUiHooks.prepare(classLoader);
            } else {
                module.info("SystemUI 功能开关均关闭，跳过扩展点");
            }
        } else if (PACKAGE_SECURITY_CENTER.equals(packageName)) {
            securityServiceHooks.prepareVendorSecurityCenter(classLoader);
        } else if (PACKAGE_POWER_KEEPER.equals(packageName) || PACKAGE_JOYOSE.equals(packageName)) {
            if (RemotePreferenceReader.isAnyEnabled(module,
                    PreferenceStore.KEY_PERFORMANCE_CHARGING,
                    PreferenceStore.KEY_PERFORMANCE_THERMAL,
                    PreferenceStore.KEY_PERFORMANCE_POWER_SAVER,
                    PreferenceStore.KEY_PERFORMANCE_MODE)) {
                powerPerformanceHooks.prepareVendorProcess(packageName, classLoader);
            } else {
                module.info("电池与性能功能开关均关闭，跳过扩展点: " + packageName);
            }
        }
    }

    public void onSystemServerStarting(ClassLoader classLoader) {
        module.info("进入 system_server Hook 分发");
        securityServiceHooks.prepareSystemServer(classLoader);
        if (RemotePreferenceReader.isAnyEnabled(module,
                PreferenceStore.KEY_PERFORMANCE_CHARGING,
                PreferenceStore.KEY_PERFORMANCE_THERMAL,
                PreferenceStore.KEY_PERFORMANCE_POWER_SAVER,
                PreferenceStore.KEY_PERFORMANCE_MODE)) {
            powerPerformanceHooks.prepareSystemServer(classLoader);
        } else {
            module.info("system_server 电池与性能功能开关均关闭，跳过扩展点");
        }
    }
}
