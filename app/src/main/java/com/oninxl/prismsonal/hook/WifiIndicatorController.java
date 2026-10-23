package com.oninxl.prismsonal.hook;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;

/** Android 17 Wi-Fi 管线覆盖：优先改写最终 UI 输出，仓库字段仅作为兼容回退。 */
final class WifiIndicatorController {
    private static final String WIFI_REPOSITORY =
            "com.android.systemui.statusbar.pipeline.wifi.data.repository.prod.WifiRepositoryImpl";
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
        if (PreferenceStore.hidesIconInStatusBar(RemotePreferenceReader.getIconMode(
                module, PreferenceStore.KEY_STATUS_BAR_WIFI_MODE))) {
            installWifiIconHook(classLoader);
        }
        if (RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_ACTIVITY)) {
            installActivityHook(classLoader);
        }
        if (PreferenceStore.hidesIconInStatusBar(RemotePreferenceReader.getIconMode(
                module, PreferenceStore.KEY_STATUS_BAR_WIFI_STANDARD_MODE))) {
            installStandardHook(classLoader);
        }
    }

    private void installWifiIconHook(ClassLoader classLoader) {
        try {
            Class<?> viewModelClass = Class.forName(WIFI_VIEW_MODEL, false, classLoader);
            Constructor<?>[] constructors = viewModelClass.getDeclaredConstructors();
            if (constructors.length == 0) {
                throw new NoSuchMethodException("WifiViewModel constructor");
            }
            for (Constructor<?> constructor : constructors) {
                String hookId = "systemui.statusbar.wifi-flow.icon."
                        + Integer.toHexString(constructor.toGenericString().hashCode());
                hooks.interceptOnce(hookId, constructor, chain -> {
                    Object result = chain.proceed();
                    if (replaceWithReadonlyFlow(chain.getThisObject(), "wifiIcon", null, classLoader)) {
                        reportObserved(PreferenceStore.KEY_STATUS_BAR_WIFI_MODE,
                                "Wi-Fi 状态栏图标输出已隐藏");
                    }
                    return result;
                });
            }
        } catch (Throwable throwable) {
            module.info("Wi-Fi 图标管线不支持：" + throwable.getClass().getSimpleName());
        }
    }

    private void installActivityHook(ClassLoader classLoader) {
        try {
            Class<?> repositoryClass = Class.forName(WIFI_REPOSITORY, false, classLoader);
            Constructor<?>[] constructors = repositoryClass.getDeclaredConstructors();
            if (constructors.length == 0) {
                throw new NoSuchMethodException("WifiRepositoryImpl constructor");
            }
            for (Constructor<?> constructor : constructors) {
                String hookId = "systemui.statusbar.wifi-flow.activity."
                        + Integer.toHexString(constructor.toGenericString().hashCode());
                hooks.interceptOnce(hookId, constructor, chain -> {
                    Object result = chain.proceed();
                    Object defaultActivity = getStaticFieldValue(repositoryClass, "ACTIVITY_DEFAULT");
                    if (defaultActivity != null && replaceWithReadonlyFlow(
                            chain.getThisObject(), "wifiActivity", defaultActivity, classLoader)) {
                        module.info("Wi-Fi 活动仓库数据流已替换，等待 UI 输出绑定");
                    }
                    return result;
                });
            }
            installActivityOutputHook(classLoader, repositoryClass);
        } catch (Throwable throwable) {
            module.info("Wi-Fi 网络活动指示器不支持：" + throwable.getClass().getSimpleName());
        }
    }

    private void installActivityOutputHook(ClassLoader classLoader, Class<?> repositoryClass) {
        try {
            Class<?> viewModelClass = Class.forName(WIFI_VIEW_MODEL, false, classLoader);
            Object defaultActivity = getStaticFieldValue(repositoryClass, "ACTIVITY_DEFAULT");
            for (Constructor<?> constructor : viewModelClass.getDeclaredConstructors()) {
                String hookId = "systemui.statusbar.wifi-flow.activity-output."
                        + Integer.toHexString(constructor.toGenericString().hashCode());
                hooks.interceptOnce(hookId, constructor, chain -> {
                    Object result = chain.proceed();
                    boolean replaced = false;
                    if (defaultActivity != null) {
                        replaced |= replaceWithReadonlyFlow(chain.getThisObject(),
                                "wifiActivity", defaultActivity, classLoader);
                        replaced |= replaceWithReadonlyFlow(chain.getThisObject(),
                                "activity", defaultActivity, classLoader);
                    }
                    replaced |= replaceWithReadonlyFlow(chain.getThisObject(),
                            "wifiActivityIcon", null, classLoader);
                    replaced |= replaceWithReadonlyFlow(chain.getThisObject(),
                            "activityIcon", null, classLoader);
                    replaced |= replaceWithReadonlyFlow(chain.getThisObject(),
                            "wifiIn", false, classLoader);
                    replaced |= replaceWithReadonlyFlow(chain.getThisObject(),
                            "wifiOut", false, classLoader);
                    replaced |= replaceWithReadonlyFlow(chain.getThisObject(),
                            "wifiInOut", false, classLoader);
                    replaced |= replaceWithReadonlyFlow(chain.getThisObject(),
                            "wifiInoutLeft", false, classLoader);
                    if (replaced) {
                        reportObserved(PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_ACTIVITY,
                                "Wi-Fi 活动图标输出已清空");
                    }
                    return result;
                });
            }
        } catch (Throwable throwable) {
            module.info("Wi-Fi 活动 UI 输出不支持：" + throwable.getClass().getSimpleName());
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
                        reportObserved(PreferenceStore.KEY_STATUS_BAR_WIFI_STANDARD_MODE,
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
            Field field = findField(target, fieldName);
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

    private static Field findField(Object target, String name) {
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

    private static Object getStaticFieldValue(Class<?> target, String name) {
        try {
            Field field = target.getDeclaredField(name);
            if (!Modifier.isStatic(field.getModifiers())) {
                return null;
            }
            field.setAccessible(true);
            return field.get(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void reportObserved(String key, String detail) {
        if (observedFeatures.add(key)) {
            module.info("功能命中: " + key + "；" + detail);
        }
    }
}
