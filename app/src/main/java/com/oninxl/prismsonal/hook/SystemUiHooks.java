package com.oninxl.prismsonal.hook;

import android.view.View;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Android 17 SystemUI 的小范围、可逆 Hook。
 *
 * <p>参考 customiuizer 的图标槽位策略，但不依赖其旧版 Xposed API 或内部字段。所有目标
 * 类均在当前设备进程中反射探测，签名不匹配时只记录“不支持”，不会猜测或安装近似 Hook。</p>
 */
public final class SystemUiHooks {
    private static final String[] ICON_CONTROLLER_CLASSES = {
            "com.android.systemui.statusbar.phone.ui.StatusBarIconControllerImpl",
            "com.android.systemui.statusbar.phone.StatusBarIconControllerImpl"
    };
    private static final String[] STATUS_BAR_CLOCK_CLASSES = {
            "com.android.systemui.statusbar.views.MiuiClock",
            "com.android.systemui.statusbar.policy.Clock"
    };
    private static final String[] LOCK_SCREEN_CLOCK_CLASSES = {
            "com.android.keyguard.clock.KeyguardClockContainer"
    };
    private static final Map<String, String> HIDDEN_ICON_KEYS = createHiddenIconKeys();

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures = ConcurrentHashMap.newKeySet();

    public SystemUiHooks(ModuleEntry module) {
        this.module = module;
        hooks = new HookTemplate(module);
    }

    public void prepare(ClassLoader classLoader) {
        module.info("SystemUI 已进入作用域，开始探测 Android 17 兼容 Hook");
        installStatusBarIconHook(classLoader);
        installHideWhenAttached(
                classLoader,
                STATUS_BAR_CLOCK_CLASSES,
                PreferenceStore.KEY_STATUS_BAR_HIDE_CLOCK,
                "systemui.statusbar.hide-clock",
                "状态栏时钟",
                "onAttachedToWindow");
        installHideWhenAttached(
                classLoader,
                LOCK_SCREEN_CLOCK_CLASSES,
                PreferenceStore.KEY_LOCK_SCREEN_HIDE_CLOCK,
                "systemui.lockscreen.hide-clock",
                "锁屏时钟",
                "onFinishInflate");
    }

    private void installStatusBarIconHook(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isAnyEnabled(module,
                PreferenceStore.KEY_STATUS_BAR_HIDE_ALARM,
                PreferenceStore.KEY_STATUS_BAR_HIDE_VPN,
                PreferenceStore.KEY_STATUS_BAR_HIDE_BLUETOOTH,
                PreferenceStore.KEY_STATUS_BAR_HIDE_NFC,
                PreferenceStore.KEY_STATUS_BAR_HIDE_LOCATION,
                PreferenceStore.KEY_STATUS_BAR_HIDE_HOTSPOT,
                PreferenceStore.KEY_STATUS_BAR_HIDE_HEADSET,
                PreferenceStore.KEY_STATUS_BAR_HIDE_DND,
                PreferenceStore.KEY_STATUS_BAR_HIDE_VOLUME,
                PreferenceStore.KEY_STATUS_BAR_HIDE_AIRPLANE)) {
            return;
        }

        Method target = findFirstMethod(classLoader, ICON_CONTROLLER_CLASSES,
                "setIconVisibility", String.class, boolean.class);
        if (target == null) {
            module.info("状态栏图标隐藏不支持：未找到 setIconVisibility(String, boolean)");
            return;
        }
        String hookId = "systemui.statusbar.icon-visibility." + target.getDeclaringClass().getName();
        hooks.interceptOnce(hookId, target, chain -> {
            Object slotArgument = chain.getArg(0);
            if (!(slotArgument instanceof String)) {
                return chain.proceed();
            }
            String featureKey = HIDDEN_ICON_KEYS.get(slotArgument);
            if (featureKey == null || !RemotePreferenceReader.isEnabled(module, featureKey)) {
                return chain.proceed();
            }
            Object[] arguments = chain.getArgs().toArray();
            arguments[1] = false;
            reportObserved(featureKey, "状态栏图标槽位已隐藏: " + slotArgument);
            return chain.proceed(arguments);
        });
    }

    private void installHideWhenAttached(
            ClassLoader classLoader,
            String[] classNames,
            String featureKey,
            String hookId,
            String targetName,
            String methodName
    ) {
        if (!RemotePreferenceReader.isEnabled(module, featureKey)) {
            return;
        }
        Method target = findFirstMethod(classLoader, classNames, methodName);
        if (target == null) {
            module.info(targetName + "隐藏不支持：未找到已验证的 " + methodName + " 目标");
            return;
        }
        hooks.interceptOnce(hookId + "." + target.getDeclaringClass().getName(), target, chain -> {
            Object result = chain.proceed();
            Object view = chain.getThisObject();
            if (view instanceof View && RemotePreferenceReader.isEnabled(module, featureKey)) {
                ((View) view).setVisibility(View.GONE);
                reportObserved(featureKey, targetName + "已隐藏");
            }
            return result;
        });
    }

    private void reportObserved(String featureKey, String detail) {
        if (observedFeatures.add(featureKey)) {
            module.info("功能命中: " + featureKey + "；" + detail);
        }
    }

    private static Method findFirstMethod(
            ClassLoader classLoader,
            String[] classNames,
            String methodName,
            Class<?>... parameterTypes
    ) {
        for (String className : classNames) {
            try {
                Class<?> targetClass = Class.forName(className, false, classLoader);
                Method method = findDeclaredMethod(targetClass, methodName, parameterTypes);
                if (method != null) {
                    return method;
                }
            } catch (Throwable ignored) {
                // 尝试下一个已知的 Android/HyperOS 类名；不让损坏的 ROM 类阻止其他功能。
            }
        }
        return null;
    }

    private static Method findDeclaredMethod(
            Class<?> targetClass,
            String methodName,
            Class<?>... parameterTypes
    ) {
        try {
            return targetClass.getDeclaredMethod(methodName, parameterTypes);
        } catch (NoSuchMethodException ignored) {
            // 不向父类回退，避免把 View 等公共基类当作特定 SystemUI 目标 Hook。
            return null;
        }
    }

    private static Map<String, String> createHiddenIconKeys() {
        Map<String, String> keys = new HashMap<>();
        keys.put("alarm_clock", PreferenceStore.KEY_STATUS_BAR_HIDE_ALARM);
        keys.put("vpn", PreferenceStore.KEY_STATUS_BAR_HIDE_VPN);
        keys.put("bluetooth", PreferenceStore.KEY_STATUS_BAR_HIDE_BLUETOOTH);
        keys.put("nfc", PreferenceStore.KEY_STATUS_BAR_HIDE_NFC);
        keys.put("location", PreferenceStore.KEY_STATUS_BAR_HIDE_LOCATION);
        keys.put("hotspot", PreferenceStore.KEY_STATUS_BAR_HIDE_HOTSPOT);
        keys.put("headset", PreferenceStore.KEY_STATUS_BAR_HIDE_HEADSET);
        keys.put("zen", PreferenceStore.KEY_STATUS_BAR_HIDE_DND);
        keys.put("volume", PreferenceStore.KEY_STATUS_BAR_HIDE_VOLUME);
        keys.put("airplane", PreferenceStore.KEY_STATUS_BAR_HIDE_AIRPLANE);
        return Collections.unmodifiableMap(keys);
    }
}
