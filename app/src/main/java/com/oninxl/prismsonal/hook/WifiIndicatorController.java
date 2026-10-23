package com.oninxl.prismsonal.hook;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Set;

/** 仅保留已实测有效的 Wi-Fi 标准标识控制，避免替换多个 SystemUI 数据流。 */
final class WifiIndicatorController {
    private static final String WIFI_VIEW_MODEL =
            "com.android.systemui.statusbar.pipeline.wifi.ui.viewmodel.WifiViewModel";

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;

    WifiIndicatorController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_STANDARD)) {
            installStandardHook(classLoader);
        }
    }

    private void installStandardHook(ClassLoader classLoader) {
        try {
            Class<?> viewModelClass = Class.forName(WIFI_VIEW_MODEL, false, classLoader);
            Constructor<?>[] constructors = viewModelClass.getDeclaredConstructors();
            if (constructors.length == 0) {
                throw new NoSuchMethodException("WifiViewModel constructor");
            }
            for (Constructor<?> constructor : constructors) {
                String hookId = "systemui.statusbar.wifi-flow.standard."
                        + Integer.toHexString(constructor.toGenericString().hashCode());
                hooks.interceptOnce(hookId, constructor, chain -> {
                    Object result = chain.proceed();
                    if (replaceWithReadonlyFlow(chain.getThisObject(), "wifiStandard", 0, classLoader)) {
                        reportObserved(PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_STANDARD,
                                "Wi-Fi 标准标识已隐藏");
                    }
                    return result;
                });
            }
        } catch (Throwable throwable) {
            module.info("Wi-Fi 标准隐藏不支持：" + throwable.getClass().getSimpleName());
        }
    }

    private static boolean replaceWithReadonlyFlow(
            Object target,
            String fieldName,
            Object value,
            ClassLoader classLoader
    ) {
        try {
            java.lang.reflect.Field field = findField(target, fieldName);
            if (field == null) {
                return false;
            }
            Object flow = newReadonlyStateFlow(value, classLoader);
            if (!field.getType().isInstance(flow)
                    && !field.getType().isAssignableFrom(flow.getClass())) {
                return false;
            }
            field.setAccessible(true);
            field.set(target, flow);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object newReadonlyStateFlow(Object value, ClassLoader classLoader) throws Exception {
        Class<?> stateFlowKt = Class.forName("kotlinx.coroutines.flow.StateFlowKt", false, classLoader);
        Method mutableFactory = stateFlowKt.getMethod("MutableStateFlow", Object.class);
        Object mutableFlow = mutableFactory.invoke(null, value);
        Class<?> readonlyFlow = Class.forName("kotlinx.coroutines.flow.ReadonlyStateFlow", false, classLoader);
        for (Constructor<?> constructor : readonlyFlow.getDeclaredConstructors()) {
            if (constructor.getParameterCount() == 1
                    && constructor.getParameterTypes()[0].isAssignableFrom(mutableFlow.getClass())) {
                constructor.setAccessible(true);
                return constructor.newInstance(mutableFlow);
            }
        }
        throw new NoSuchMethodException("ReadonlyStateFlow(MutableStateFlow)");
    }

    private static java.lang.reflect.Field findField(Object target, String name) {
        if (target == null) {
            return null;
        }
        Class<?> current = target.getClass();
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private void reportObserved(String key, String detail) {
        if (observedFeatures.add(key)) {
            module.info("功能命中: " + key + "；" + detail);
        }
    }
}
