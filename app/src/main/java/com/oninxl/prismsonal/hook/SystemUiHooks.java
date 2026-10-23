package com.oninxl.prismsonal.hook;

import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Android 17 SystemUI 的小范围、可逆 Hook。
 *
 * <p>只 Hook 目标类自身声明的方法。ROM 签名不匹配时记录“不支持”，不会回退到公共父类，
 * 以免错误影响整个 SystemUI 的 View 树。</p>
 */
public final class SystemUiHooks {
    private static final String[] ICON_CONTROLLER_CLASSES = {
            "com.android.systemui.statusbar.phone.ui.StatusBarIconControllerImpl",
            "com.android.systemui.statusbar.phone.StatusBarIconControllerImpl",
            "com.android.systemui.statusbar.phone.ui.MiuiStatusBarIconControllerImpl",
            "com.android.systemui.statusbar.phone.MiuiStatusBarIconControllerImpl"
    };
    private static final String[] BATTERY_METER_CLASSES = {
            "com.android.systemui.statusbar.views.MiuiBatteryMeterView",
            "com.android.systemui.battery.MiuiBatteryMeterView"
    };
    private static final String[] MOBILE_INTERACTOR_CLASSES = {
            "com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MiuiMobileIconInteractorImpl"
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
        installStatusBarIconVisibilityHook(classLoader);
        installStatusBarSetIconHook(classLoader);
        installMiuiIconBlockLists(classLoader);
        new WifiIndicatorController(module, hooks, observedFeatures).install(classLoader);
        installBatteryMeterHook(classLoader);
        installMobileTypeHook(classLoader);
        new StatusBarIconLayoutController(module, hooks, observedFeatures).install(classLoader);
        new StatusBarClockController(module, hooks, observedFeatures).install(classLoader);
        new StatusBarTextIndicatorController(module, hooks, observedFeatures).install(classLoader);
        new NavigationBarSizeController(module, hooks, observedFeatures).install(classLoader);
    }

    private void installStatusBarIconVisibilityHook(ClassLoader classLoader) {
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
            String slot = (String) slotArgument;
            if (RemotePreferenceReader.isEnabled(module,
                    PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY)) {
                Object[] arguments = chain.getArgs().toArray();
                if (isBluetoothIconSlot(slot)) {
                    arguments[1] = false;
                    reportObserved(PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY,
                            "系统蓝牙图标已隐藏: " + slot);
                    return chain.proceed(arguments);
                }
                if (isBluetoothBatterySlot(slot)) {
                    arguments[1] = true;
                    reportObserved(PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY,
                            "蓝牙电量图标已允许显示: " + slot);
                    return chain.proceed(arguments);
                }
            }
            String featureKey = HIDDEN_ICON_KEYS.get(slot);
            if (featureKey == null || !RemotePreferenceReader.isEnabled(module, featureKey)) {
                return chain.proceed();
            }
            Object[] arguments = chain.getArgs().toArray();
            arguments[1] = false;
            reportObserved(featureKey, "状态栏图标槽位已隐藏: " + slot);
            return chain.proceed(arguments);
        });
    }

    /**
     * 部分管线图标不会调用 setIconVisibility，而是直接写入 icon holder。
     * 这里仅拦截 IconController 自身的 setIcon(String, Holder) 重载，并修改该 holder 的可见位。
     */
    private void installStatusBarSetIconHook(ClassLoader classLoader) {
        List<Method> targets = findDeclaredMethods(classLoader, ICON_CONTROLLER_CLASSES,
                "setIcon", method -> method.getParameterCount() == 2
                        && method.getParameterTypes()[0] == String.class);
        if (targets.isEmpty()) {
            module.info("状态栏扩展图标隐藏不支持：未找到 setIcon(String, Holder)");
            return;
        }
        for (Method target : targets) {
            String hookId = "systemui.statusbar.icon-holder."
                    + target.getDeclaringClass().getName() + "." + target.getParameterTypes()[1].getName();
            hooks.interceptOnce(hookId, target, chain -> {
                Object slotArgument = chain.getArg(0);
                if (!(slotArgument instanceof String)) {
                    return chain.proceed();
                }
                String slot = (String) slotArgument;
                if (RemotePreferenceReader.isEnabled(module,
                        PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY)) {
                    if (isBluetoothIconSlot(slot) && hideIconHolder(chain.getArg(1))) {
                        reportObserved(PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY,
                                "系统蓝牙图标对象已隐藏: " + slot);
                        return chain.proceed();
                    } else if (isBluetoothBatterySlot(slot)
                            && showIconHolder(chain.getArg(1))) {
                        reportObserved(PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY,
                                "蓝牙电量图标对象已允许显示: " + slot);
                        return chain.proceed();
                    }
                }
                String featureKey = HIDDEN_ICON_KEYS.get(slot);
                if (featureKey == null || !RemotePreferenceReader.isEnabled(module, featureKey)) {
                    return chain.proceed();
                }
                if (hideIconHolder(chain.getArg(1))) {
                    reportObserved(featureKey, "状态栏图标对象已隐藏: " + slot);
                }
                return chain.proceed();
            });
        }
    }

    private void installMiuiIconBlockLists(ClassLoader classLoader) {
        if (!hasConfiguredIconPolicy()) {
            return;
        }
        for (String className : new String[]{
                "com.android.systemui.statusbar.phone.MiuiIconManagerUtils",
                "com.android.systemui.statusbar.phone.ui.MiuiIconManagerUtils"}) {
            try {
                Class<?> manager = Class.forName(className, false, classLoader);
                List<String> statusBar = getStaticList(manager, "RIGHT_BLOCK_LIST");
                List<String> controlCenter = getStaticList(manager, "CONTROL_CENTER_BLOCK_LIST");
                applyIconBlockLists(statusBar, controlCenter);
                if (statusBar != null || controlCenter != null) {
                    module.info("状态栏图标屏蔽列表已应用");
                }
            } catch (Throwable ignored) {
                // 新版 Android 17 没有 MIUI 图标管理器时继续使用 IconController Hook。
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> getStaticList(Class<?> owner, String fieldName) {
        try {
            Field field = owner.getDeclaredField(fieldName);
            field.setAccessible(true);
            Object value = field.get(null);
            return value instanceof List<?> ? (List<String>) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void applyIconBlockLists(List<String> statusBar, List<String> controlCenter) {
        if (statusBar == null && controlCenter == null) {
            return;
        }
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI,
                "wifi", "demo_wifi", "slave_wifi", "wifi_slave", "wifi_signal");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_STANDARD,
                "wifi_standard");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_AIRPLANE,
                "airplane", "airplane_mode", "demo_airplane");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_HOTSPOT, "hotspot");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_LOCATION,
                "location");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_MICROPHONE,
                "microphone", "mic");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_NFC, "nfc");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_VPN, "vpn");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_VOLUME,
                "volume");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_DND,
                "zen", "dnd");
        applyHiddenIcon(statusBar, controlCenter, PreferenceStore.KEY_STATUS_BAR_HIDE_STEALTH,
                "stealth", "quiet_mode");
        applyBluetoothBatteryOnly(statusBar, controlCenter);
    }

    private void applyHiddenIcon(
            List<String> statusBar,
            List<String> controlCenter,
            String key,
            String... names
    ) {
        if (!RemotePreferenceReader.isEnabled(module, key)) {
            return;
        }
        updateBlockedSlots(statusBar, names);
        updateBlockedSlots(controlCenter, names);
        reportObserved(key, "状态栏和控制中心图标已隐藏");
    }

    private void applyBluetoothBatteryOnly(List<String> statusBar, List<String> controlCenter) {
        if (!RemotePreferenceReader.isEnabled(module,
                PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY)) {
            return;
        }
        updateBlockedSlots(statusBar, "bluetooth", "bluetooth_connected");
        updateBlockedSlots(controlCenter, "bluetooth", "bluetooth_connected");
        removeBlockedSlots(statusBar, "bluetooth_battery", "bluetooth_handsfree_battery");
        removeBlockedSlots(controlCenter, "bluetooth_battery", "bluetooth_handsfree_battery");
        reportObserved(PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY,
                "系统蓝牙图标已隐藏，蓝牙电量图标已允许显示");
    }

    private static void updateBlockedSlots(List<String> slots, String... names) {
        if (slots == null) {
            return;
        }
        for (String name : names) {
            if (!slots.contains(name)) {
                slots.add(name);
            }
        }
    }

    private static void removeBlockedSlots(List<String> slots, String... names) {
        if (slots == null) {
            return;
        }
        for (String name : names) {
            slots.remove(name);
        }
    }

    private void installBatteryMeterHook(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isAnyEnabled(module,
                PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_ICON,
                PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_PERCENT,
                PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_PERCENT_MARK,
                PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_CHARGING,
                PreferenceStore.KEY_STATUS_BAR_BATTERY_STYLE_ENABLED)) {
            return;
        }
        List<Method> targets = findDeclaredMethods(classLoader, BATTERY_METER_CLASSES,
                "updateAll$1", method -> method.getParameterCount() == 0);
        if (targets.isEmpty()) {
            targets = findDeclaredMethods(classLoader, BATTERY_METER_CLASSES,
                    "updateAll", method -> method.getParameterCount() == 0);
        }
        if (targets.isEmpty()) {
            module.info("电池图标样式不支持：未找到 MiuiBatteryMeterView 更新方法");
            return;
        }
        for (Method target : targets) {
            String hookId = "systemui.statusbar.battery-meter."
                    + target.getDeclaringClass().getName() + "." + target.getName();
            hooks.interceptOnce(hookId, target, chain -> {
                Object result = chain.proceed();
                applyBatteryMeterPreferences(chain.getThisObject());
                return result;
            });
        }
    }

    private void installMobileTypeHook(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isEnabled(module,
                PreferenceStore.KEY_STATUS_BAR_MOBILE_TYPE_CUSTOM_ENABLED)) {
            return;
        }
        Method target = findFirstMethod(classLoader, MOBILE_INTERACTOR_CLASSES,
                "getMobileTypeName", int.class);
        if (target == null) {
            module.info("移动网络类型自定义不支持：未找到 getMobileTypeName(int)");
            return;
        }
        String hookId = "systemui.statusbar.mobile-type." + target.getDeclaringClass().getName();
        hooks.interceptOnce(hookId, target, chain -> {
            Object result = chain.proceed();
            if (!RemotePreferenceReader.isEnabled(module,
                    PreferenceStore.KEY_STATUS_BAR_MOBILE_TYPE_CUSTOM_ENABLED)) {
                return result;
            }
            String customText = RemotePreferenceReader.getString(module,
                    "systemui_statusbar_mobile_type_custom_text", "");
            reportObserved(PreferenceStore.KEY_STATUS_BAR_MOBILE_TYPE_CUSTOM_ENABLED,
                    "移动网络类型文本已替换");
            return customText;
        });
    }

    private void applyBatteryMeterPreferences(Object meter) {
        if (meter == null) {
            return;
        }
        boolean changed = false;
        changed |= setViewVisibility(meter, PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_PERCENT,
                "mBatteryPercentView", "mBatteryTextDigitView");
        changed |= setViewVisibility(meter, PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_PERCENT_MARK,
                "mBatteryPercentMarkView");
        changed |= setViewVisibility(meter, PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_CHARGING,
                "mBatteryChargingView", "mBatteryChargingIcon", "mChargingView");
        changed |= setViewVisibility(meter, PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_ICON,
                "mBatteryIconView", "mBatteryIcon");

        if (RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_STATUS_BAR_BATTERY_STYLE_ENABLED)) {
            changed |= styleBatteryText(meter, "mBatteryPercentView");
            changed |= styleBatteryText(meter, "mBatteryTextDigitView");
            changed |= styleBatteryText(meter, "mBatteryPercentMarkView");
            if (changed) {
                reportObserved(PreferenceStore.KEY_STATUS_BAR_BATTERY_STYLE_ENABLED,
                        "电池百分比文本样式已应用");
            }
        }
    }

    private boolean setViewVisibility(Object target, String featureKey, String... fieldNames) {
        if (!RemotePreferenceReader.isEnabled(module, featureKey)) {
            return false;
        }
        boolean matched = false;
        for (String fieldName : fieldNames) {
            Object candidate = getFieldValue(target, fieldName);
            if (candidate instanceof View) {
                ((View) candidate).setVisibility(View.GONE);
                matched = true;
            }
        }
        if (matched) {
            reportObserved(featureKey, "电池视图元素已隐藏");
        }
        return matched;
    }

    private boolean styleBatteryText(Object meter, String fieldName) {
        Object candidate = getFieldValue(meter, fieldName);
        if (!(candidate instanceof TextView)) {
            return false;
        }
        TextView textView = (TextView) candidate;
        int textSize = RemotePreferenceReader.getInt(module,
                "systemui_statusbar_battery_text_size", 15);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        if (RemotePreferenceReader.isEnabled(module, "systemui_statusbar_battery_bold")) {
            textView.setTypeface(Typeface.DEFAULT_BOLD);
        }
        float density = textView.getResources().getDisplayMetrics().density;
        int left = Math.round(RemotePreferenceReader.getInt(module,
                "systemui_statusbar_battery_left_margin", 0) * density);
        int right = Math.round(RemotePreferenceReader.getInt(module,
                "systemui_statusbar_battery_right_margin", 0) * density);
        int top = Math.round(RemotePreferenceReader.getInt(module,
                "systemui_statusbar_battery_vertical_offset", 0) * density);
        textView.setPaddingRelative(left, top, right, 0);
        return true;
    }

    private boolean hasConfiguredIconPolicy() {
        return RemotePreferenceReader.isAnyEnabled(module,
                PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI,
                PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_STANDARD,
                PreferenceStore.KEY_STATUS_BAR_HIDE_HOTSPOT,
                PreferenceStore.KEY_STATUS_BAR_HIDE_AIRPLANE,
                PreferenceStore.KEY_STATUS_BAR_BLUETOOTH_BATTERY_ONLY,
                PreferenceStore.KEY_STATUS_BAR_HIDE_LOCATION,
                PreferenceStore.KEY_STATUS_BAR_HIDE_MICROPHONE,
                PreferenceStore.KEY_STATUS_BAR_HIDE_NFC,
                PreferenceStore.KEY_STATUS_BAR_HIDE_VPN,
                PreferenceStore.KEY_STATUS_BAR_HIDE_VOLUME,
                PreferenceStore.KEY_STATUS_BAR_HIDE_DND,
                PreferenceStore.KEY_STATUS_BAR_HIDE_STEALTH);
    }

    private boolean hideIconHolder(Object holder) {
        return setIconHolderVisibility(holder, false);
    }

    private boolean showIconHolder(Object holder) {
        return setIconHolderVisibility(holder, true);
    }

    private static boolean setIconHolderVisibility(Object holder, boolean visible) {
        if (holder == null) {
            return false;
        }
        boolean changed = setBooleanField(holder, "visible", visible);
        changed |= setBooleanField(holder, "mVisible", visible);
        for (String fieldName : new String[]{"mIcon", "icon", "mStatusBarIcon"}) {
            Object icon = getFieldValue(holder, fieldName);
            if (icon != null) {
                changed |= setBooleanField(icon, "visible", visible);
                changed |= setBooleanField(icon, "mVisible", visible);
            }
        }
        return changed;
    }

    static Object getFieldValue(Object target, String fieldName) {
        if (target == null) {
            return null;
        }
        Class<?> current = target.getClass();
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean setBooleanField(Object target, String fieldName, boolean value) {
        if (target == null) {
            return false;
        }
        Class<?> current = target.getClass();
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(fieldName);
                if (field.getType() != boolean.class) {
                    return false;
                }
                field.setAccessible(true);
                field.setBoolean(target, value);
                return true;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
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
                // 尝试下一个已知的 Android/HyperOS 类名。
            }
        }
        return null;
    }

    static List<Method> findDeclaredMethods(
            ClassLoader classLoader,
            String[] classNames,
            String methodName,
            MethodPredicate predicate
    ) {
        List<Method> result = new ArrayList<>();
        for (String className : classNames) {
            try {
                Class<?> targetClass = Class.forName(className, false, classLoader);
                for (Method method : targetClass.getDeclaredMethods()) {
                    if (method.getName().equals(methodName) && predicate.matches(method)) {
                        result.add(method);
                    }
                }
            } catch (Throwable ignored) {
                // 继续尝试其他 ROM 类名。
            }
        }
        return result;
    }

    static List<java.lang.reflect.Constructor<?>> findDeclaredConstructors(
            ClassLoader classLoader,
            String[] classNames
    ) {
        List<java.lang.reflect.Constructor<?>> result = new ArrayList<>();
        for (String className : classNames) {
            try {
                Class<?> targetClass = Class.forName(className, false, classLoader);
                Collections.addAll(result, targetClass.getDeclaredConstructors());
            } catch (Throwable ignored) {
                // 继续尝试其他 ROM 类名。
            }
        }
        return result;
    }

    private static Method findDeclaredMethod(
            Class<?> targetClass,
            String methodName,
            Class<?>... parameterTypes
    ) {
        try {
            return targetClass.getDeclaredMethod(methodName, parameterTypes);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static Map<String, String> createHiddenIconKeys() {
        Map<String, String> keys = new HashMap<>();
        keys.put("vpn", PreferenceStore.KEY_STATUS_BAR_HIDE_VPN);
        keys.put("nfc", PreferenceStore.KEY_STATUS_BAR_HIDE_NFC);
        keys.put("location", PreferenceStore.KEY_STATUS_BAR_HIDE_LOCATION);
        keys.put("microphone", PreferenceStore.KEY_STATUS_BAR_HIDE_MICROPHONE);
        keys.put("mic", PreferenceStore.KEY_STATUS_BAR_HIDE_MICROPHONE);
        keys.put("hotspot", PreferenceStore.KEY_STATUS_BAR_HIDE_HOTSPOT);
        keys.put("wifi_signal", PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI);
        keys.put("wifi_slave", PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI);
        keys.put("slave_wifi", PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI);
        keys.put("demo_wifi", PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI);
        keys.put("zen", PreferenceStore.KEY_STATUS_BAR_HIDE_DND);
        keys.put("dnd", PreferenceStore.KEY_STATUS_BAR_HIDE_DND);
        keys.put("volume", PreferenceStore.KEY_STATUS_BAR_HIDE_VOLUME);
        keys.put("airplane", PreferenceStore.KEY_STATUS_BAR_HIDE_AIRPLANE);
        keys.put("airplane_mode", PreferenceStore.KEY_STATUS_BAR_HIDE_AIRPLANE);
        keys.put("demo_airplane", PreferenceStore.KEY_STATUS_BAR_HIDE_AIRPLANE);
        keys.put("wifi", PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI);
        keys.put("wifi_standard", PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_STANDARD);
        keys.put("stealth", PreferenceStore.KEY_STATUS_BAR_HIDE_STEALTH);
        keys.put("quiet_mode", PreferenceStore.KEY_STATUS_BAR_HIDE_STEALTH);
        keys.put("battery", PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_ICON);
        keys.put("no_sim", PreferenceStore.KEY_STATUS_BAR_HIDE_NO_SIM);
        keys.put("mobile", PreferenceStore.KEY_STATUS_BAR_HIDE_SIM1);
        keys.put("mobile2", PreferenceStore.KEY_STATUS_BAR_HIDE_SIM2);
        keys.put("hd", PreferenceStore.KEY_STATUS_BAR_HIDE_HD);
        keys.put("hd2", PreferenceStore.KEY_STATUS_BAR_HIDE_HD);
        keys.put("roaming", PreferenceStore.KEY_STATUS_BAR_HIDE_ROAMING);
        keys.put("vowifi", PreferenceStore.KEY_STATUS_BAR_HIDE_VOWIFI);
        keys.put("volte", PreferenceStore.KEY_STATUS_BAR_HIDE_VOLTE);
        return Collections.unmodifiableMap(keys);
    }

    private static boolean isBluetoothIconSlot(String slot) {
        return "bluetooth".equals(slot) || "bluetooth_connected".equals(slot);
    }

    private static boolean isBluetoothBatterySlot(String slot) {
        return "bluetooth_battery".equals(slot)
                || "bluetooth_handsfree_battery".equals(slot);
    }

    interface MethodPredicate {
        boolean matches(Method method);
    }
}
