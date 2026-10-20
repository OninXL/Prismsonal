package com.oninxl.prismsonal.hook;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Android 17 的状态栏槽位重排与通知图标数量控制。 */
final class StatusBarIconLayoutController {
    private static final String[] ICON_LIST_CLASSES = {
            "com.android.systemui.statusbar.phone.ui.StatusBarIconList",
            "com.android.systemui.statusbar.phone.StatusBarIconList"
    };
    private static final String[] ICON_LIST_FACTORY_CLASSES = {
            "com.android.systemui.statusbar.dagger.CentralSurfacesDependenciesModule_ProvideStatusBarIconListFactory"
    };
    private static final String[] NOTIFICATION_CONTAINER_CLASSES = {
            "com.android.systemui.statusbar.phone.NotificationIconContainer"
    };

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;

    StatusBarIconLayoutController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_STATUS_BAR_SWAP_WIFI_MOBILE)) {
            installSlotReorder(classLoader);
        }
        if (RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_STATUS_BAR_NOTIFICATION_LIMIT_ENABLED)) {
            installNotificationLimit(classLoader);
        }
    }

    private void installSlotReorder(ClassLoader classLoader) {
        boolean installed = false;
        for (String className : ICON_LIST_CLASSES) {
            try {
                Class<?> iconListClass = Class.forName(className, false, classLoader);
                for (Constructor<?> constructor : iconListClass.getDeclaredConstructors()) {
                    Class<?>[] types = constructor.getParameterTypes();
                    if (types.length != 1 || types[0] != String[].class) {
                        continue;
                    }
                    String hookId = "systemui.statusbar.icon-order.constructor." + className;
                    hooks.interceptOnce(hookId, constructor, chain -> {
                        Object[] arguments = chain.getArgs().toArray();
                        if (arguments[0] instanceof String[]) {
                            arguments[0] = reorderSlots((String[]) arguments[0]);
                            reportObserved(PreferenceStore.KEY_STATUS_BAR_SWAP_WIFI_MOBILE,
                                    "状态栏 Wi-Fi 与移动网络槽位已重排");
                        }
                        return chain.proceed(arguments);
                    });
                    installed = true;
                }
            } catch (Throwable ignored) {
                // 下一个 ROM 类名。
            }
        }
        for (String className : ICON_LIST_FACTORY_CLASSES) {
            try {
                Class<?> factoryClass = Class.forName(className, false, classLoader);
                for (Method method : factoryClass.getDeclaredMethods()) {
                    if (!"provideStatusBarIconList".equals(method.getName())
                            || method.getParameterCount() != 0) {
                        continue;
                    }
                    String hookId = "systemui.statusbar.icon-order.factory." + className;
                    hooks.interceptOnce(hookId, method, chain -> {
                        Object result = chain.proceed();
                        if (reorderFactorySlots(result)) {
                            reportObserved(PreferenceStore.KEY_STATUS_BAR_SWAP_WIFI_MOBILE,
                                    "状态栏 Wi-Fi 与移动网络槽位已重排");
                        }
                        return result;
                    });
                    installed = true;
                }
            } catch (Throwable ignored) {
                // Android/HyperOS 版本不含这个 factory 时使用旧构造函数分支。
            }
        }
        if (!installed) {
            module.info("交换 Wi-Fi 与移动网络不支持：未找到 StatusBarIconList 构造或工厂方法");
        }
    }

    private void installNotificationLimit(ClassLoader classLoader) {
        List<Method> targets = new ArrayList<>();
        targets.addAll(SystemUiHooks.findDeclaredMethods(classLoader, NOTIFICATION_CONTAINER_CLASSES,
                "calculateIconXTranslations", method -> method.getParameterCount() == 0));
        targets.addAll(SystemUiHooks.findDeclaredMethods(classLoader, NOTIFICATION_CONTAINER_CLASSES,
                "onMeasure", method -> method.getParameterCount() == 2
                        && method.getParameterTypes()[0] == int.class
                        && method.getParameterTypes()[1] == int.class));
        if (targets.isEmpty()) {
            module.info("通知图标数量限制不支持：未找到 NotificationIconContainer 布局方法");
            return;
        }
        for (Method target : targets) {
            String hookId = "systemui.statusbar.notification-limit."
                    + target.getDeclaringClass().getName() + "." + target.getName();
            hooks.interceptOnce(hookId, target, chain -> {
                setMaxIcons(chain.getThisObject());
                return chain.proceed();
            });
        }
    }

    private String[] reorderSlots(String[] original) {
        List<String> slots = new ArrayList<>();
        for (String slot : original) {
            slots.add(slot);
        }
        List<String> desiredOrder = new ArrayList<>();
        for (String name : new String[]{"wifi", "demo_wifi", "mobile", "demo_mobile", "no_sim"}) {
            if (slots.contains(name)) {
                desiredOrder.add(name);
            }
        }
        if (desiredOrder.size() < 2) {
            return original;
        }
        int firstIndex = slots.size();
        for (String name : desiredOrder) {
            firstIndex = Math.min(firstIndex, slots.indexOf(name));
            slots.remove(name);
        }
        slots.addAll(Math.min(firstIndex, slots.size()), desiredOrder);
        return slots.toArray(new String[0]);
    }

    @SuppressWarnings("unchecked")
    private boolean reorderFactorySlots(Object iconList) {
        Object candidate = SystemUiHooks.getFieldValue(iconList, "mSlots");
        if (!(candidate instanceof List<?>)) {
            return false;
        }
        List<Object> slots = (List<Object>) candidate;
        List<Object> ordered = new ArrayList<>();
        for (String expected : new String[]{"wifi", "demo_wifi", "mobile", "demo_mobile", "no_sim"}) {
            for (Object slot : slots) {
                if (expected.equals(SystemUiHooks.getFieldValue(slot, "mName"))) {
                    ordered.add(slot);
                    break;
                }
            }
        }
        if (ordered.size() < 2) {
            return false;
        }
        int insertAt = slots.size();
        for (Object slot : ordered) {
            insertAt = Math.min(insertAt, slots.indexOf(slot));
            slots.remove(slot);
        }
        slots.addAll(Math.min(insertAt, slots.size()), ordered);
        return true;
    }

    private void setMaxIcons(Object container) {
        int maximum;
        try {
            maximum = Integer.parseInt(RemotePreferenceReader.getString(module,
                    "systemui_statusbar_notification_limit", "7"));
        } catch (NumberFormatException ignored) {
            maximum = 7;
        }
        if (maximum < 0) {
            maximum = 99;
        }
        if (!setIntField(container, "mMaxIcons", maximum)) {
            return;
        }
        reportObserved(PreferenceStore.KEY_STATUS_BAR_NOTIFICATION_LIMIT_ENABLED,
                "通知图标数量上限已设为 " + maximum);
    }

    private static boolean setIntField(Object target, String fieldName, int value) {
        if (target == null) {
            return false;
        }
        Class<?> current = target.getClass();
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(fieldName);
                if (field.getType() != int.class) {
                    return false;
                }
                field.setAccessible(true);
                field.setInt(target, value);
                return true;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    private void reportObserved(String key, String detail) {
        if (observedFeatures.add(key)) {
            module.info("功能命中: " + key + "；" + detail);
        }
    }
}
