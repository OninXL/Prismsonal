package com.oninxl.prismsonal.hook;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.TrafficStats;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * 在 Android 17 的状态栏根视图上插入独立文本控件。
 *
 * <p>参考 HyperCeiler 的 Android 17 入口类，并保留 customiuizer 的 uevent/thermal 数据格式。
 * 不依赖隐藏的 Kotlin Flow 实现，因此 Android/HyperOS 更新时只会失去文本注入，不会破坏原有
 * 状态栏图标管线。</p>
 */
final class StatusBarTextIndicatorController {
    private static final String[] STATUS_BAR_VIEW_CLASSES = {
            "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView",
            "com.android.systemui.statusbar.phone.PhoneStatusBarView"
    };
    private static final String KEY_NETWORK = PreferenceStore.KEY_STATUS_BAR_NETWORK_SPEED_ENABLED;
    private static final String KEY_BATTERY = PreferenceStore.KEY_STATUS_BAR_BATTERY_INFO_ENABLED;
    private static final String KEY_TEMPERATURE = PreferenceStore.KEY_STATUS_BAR_DEVICE_TEMPERATURE_ENABLED;
    private static final String TAG_PREFIX = "prismsonal.statusbar.text.";
    private static final String BATTERY_UEVENT = "/sys/class/power_supply/battery/uevent";
    private static final String THERMAL_ROOT = "/sys/devices/virtual/thermal";

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;
    private final Map<String, List<TextView>> views = new HashMap<>();
    private final Handler mainHandler = new Handler();
    private final Object workerLock = new Object();

    private HandlerThread workerThread;
    private Handler workerHandler;
    private boolean attachmentSeen;
    private long lastTrafficSampleTime;
    private long lastTxBytes = -1L;
    private long lastRxBytes = -1L;

    StatusBarTextIndicatorController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isAnyEnabled(module, KEY_NETWORK, KEY_BATTERY, KEY_TEMPERATURE)) {
            return;
        }
        List<java.lang.reflect.Method> targets = new ArrayList<>();
        targets.addAll(SystemUiHooks.findDeclaredMethods(classLoader, STATUS_BAR_VIEW_CLASSES,
                "onFinishInflate", method -> method.getParameterCount() == 0));
        targets.addAll(SystemUiHooks.findDeclaredMethods(classLoader, STATUS_BAR_VIEW_CLASSES,
                "onAttachedToWindow", method -> method.getParameterCount() == 0));
        if (targets.isEmpty()) {
            module.info("状态栏信息显示不支持：未找到 Android 17 状态栏根视图挂接点");
            return;
        }
        for (java.lang.reflect.Method target : targets) {
            String hookId = "systemui.statusbar.text-indicator."
                    + target.getDeclaringClass().getName() + "." + target.getName();
            hooks.interceptOnce(hookId, target, chain -> {
                Object result = chain.proceed();
                Object targetView = chain.getThisObject();
                if (targetView instanceof ViewGroup) {
                    ((ViewGroup) targetView).post(() -> attach((ViewGroup) targetView));
                }
                return result;
            });
        }
    }

    private void attach(ViewGroup root) {
        boolean attached = false;
        attached |= attachFeature(root, KEY_NETWORK, "network", false);
        attached |= attachFeature(root, KEY_BATTERY, "battery", RemotePreferenceReader.isEnabled(
                module, "systemui_statusbar_battery_info_at_right"));
        attached |= attachFeature(root, KEY_TEMPERATURE, "temperature", RemotePreferenceReader.isEnabled(
                module, "systemui_statusbar_device_temperature_at_right"));
        if (attached) {
            attachmentSeen = true;
            startWorkerIfNeeded();
        } else if (!attachmentSeen) {
            module.info("状态栏信息显示不支持：未找到时钟或系统图标容器");
        }
    }

    private boolean attachFeature(ViewGroup root, String featureKey, String name, boolean atRight) {
        if (!RemotePreferenceReader.isEnabled(module, featureKey)) {
            return false;
        }
        View clock = findNamedView(root, "clock");
        ViewGroup target = atRight ? findRightContainer(root) : parentOf(clock);
        if (target == null) {
            return false;
        }
        String tag = TAG_PREFIX + name;
        TextView textView = target.findViewWithTag(tag);
        if (textView == null) {
            textView = createTextView(root.getContext(), name, clock);
            try {
                int index = atRight || clock == null ? target.getChildCount()
                        : Math.min(target.getChildCount(), target.indexOfChild(clock) + 1);
                target.addView(textView, index);
            } catch (Throwable throwable) {
                module.error("添加状态栏信息控件失败: " + name, throwable);
                return false;
            }
        }
        List<TextView> featureViews = views.computeIfAbsent(featureKey, ignored -> new ArrayList<>());
        if (!featureViews.contains(textView)) {
            featureViews.add(textView);
        }
        applyTextStyle(textView, featureKey);
        if (clock instanceof TextView) {
            ColorStateList colors = ((TextView) clock).getTextColors();
            if (colors != null) {
                textView.setTextColor(colors);
            }
        }
        reportObserved(featureKey, "状态栏信息控件已插入" + (atRight ? "右侧" : "左侧"));
        return true;
    }

    private TextView createTextView(Context context, String name, View clock) {
        TextView textView = new TextView(context);
        textView.setTag(TAG_PREFIX + name);
        textView.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        textView.setMaxLines(2);
        int styleId = context.getResources().getIdentifier(
                "TextAppearance.StatusBar.Clock", "style", "com.android.systemui");
        if (styleId != 0) {
            textView.setTextAppearance(styleId);
        }
        if (clock instanceof TextView) {
            ColorStateList colors = ((TextView) clock).getTextColors();
            if (colors != null) {
                textView.setTextColor(colors);
            }
        }
        return textView;
    }

    private void applyTextStyle(TextView textView, String featureKey) {
        String prefix = getPreferencePrefix(featureKey);
        int textSize = RemotePreferenceReader.getInt(module, prefix + "text_size", 13);
        int fixedWidth = RemotePreferenceReader.getInt(module, prefix + "fixed_width", 0);
        int leftMargin = RemotePreferenceReader.getInt(module, prefix + "left_margin", 0);
        int rightMargin = RemotePreferenceReader.getInt(module, prefix + "right_margin", 0);
        int verticalOffset = RemotePreferenceReader.getInt(module, prefix + "vertical_offset", 0);
        float density = textView.getResources().getDisplayMetrics().density;

        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        textView.setTypeface(RemotePreferenceReader.isEnabled(module, prefix + "bold")
                ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        textView.setTranslationY(verticalOffset * density);
        String align = RemotePreferenceReader.getString(module, prefix + "align", "start");
        if ("center".equals(align)) {
            textView.setGravity(Gravity.CENTER);
        } else if ("end".equals(align)) {
            textView.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        } else {
            textView.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        }

        int width = fixedWidth > 0 ? Math.round(fixedWidth * density)
                : ViewGroup.LayoutParams.WRAP_CONTENT;
        ViewGroup parent = parentOf(textView);
        ViewGroup.MarginLayoutParams layoutParams;
        if (parent instanceof LinearLayout) {
            layoutParams = new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT);
        } else {
            layoutParams = new ViewGroup.MarginLayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        layoutParams.setMarginStart(Math.round(leftMargin * density));
        layoutParams.setMarginEnd(Math.round(rightMargin * density));
        textView.setLayoutParams(layoutParams);
        textView.setSingleLine(!usesMultipleLines(featureKey));
    }

    private boolean usesMultipleLines(String featureKey) {
        if (KEY_NETWORK.equals(featureKey)) {
            return "dual".equals(RemotePreferenceReader.getString(module,
                    "systemui_statusbar_network_speed_mode", "down"));
        }
        String prefix = KEY_BATTERY.equals(featureKey)
                ? "systemui_statusbar_battery_info_"
                : "systemui_statusbar_device_temperature_";
        boolean singleLine = RemotePreferenceReader.isEnabled(module, prefix + "single_line");
        String content = RemotePreferenceReader.getString(module, prefix + "content",
                KEY_BATTERY.equals(featureKey) ? "temp_current" : "both");
        return !singleLine && ("temp_current".equals(content)
                || "temp_power".equals(content)
                || "current_power".equals(content)
                || "both".equals(content));
    }

    private static String getPreferencePrefix(String featureKey) {
        if (KEY_NETWORK.equals(featureKey)) {
            return "systemui_statusbar_network_speed_";
        }
        if (KEY_BATTERY.equals(featureKey)) {
            return "systemui_statusbar_battery_info_";
        }
        return "systemui_statusbar_device_temperature_";
    }

    private void startWorkerIfNeeded() {
        synchronized (workerLock) {
            if (workerHandler != null) {
                return;
            }
            workerThread = new HandlerThread("PrismsonalStatusInfo");
            workerThread.start();
            workerHandler = new Handler(workerThread.getLooper());
            workerHandler.post(this::refreshOnWorker);
        }
    }

    private void refreshOnWorker() {
        Map<String, String> contents = new HashMap<>();
        boolean screenOn = isScreenOn();
        if (screenOn && RemotePreferenceReader.isEnabled(module, KEY_NETWORK)) {
            contents.put(KEY_NETWORK, buildNetworkSpeedText());
        }
        Properties batteryProperties = null;
        if (screenOn && (RemotePreferenceReader.isEnabled(module, KEY_BATTERY)
                || RemotePreferenceReader.isEnabled(module, KEY_TEMPERATURE))) {
            batteryProperties = readBatteryProperties();
        }
        if (screenOn && RemotePreferenceReader.isEnabled(module, KEY_BATTERY)) {
            contents.put(KEY_BATTERY, buildBatteryText(batteryProperties));
        }
        if (screenOn && RemotePreferenceReader.isEnabled(module, KEY_TEMPERATURE)) {
            contents.put(KEY_TEMPERATURE, buildTemperatureText(batteryProperties));
        }
        mainHandler.post(() -> updateViews(contents));

        Handler handler;
        synchronized (workerLock) {
            handler = workerHandler;
        }
        if (handler != null) {
            handler.postDelayed(this::refreshOnWorker, getUpdateIntervalMillis());
        }
    }

    private void updateViews(Map<String, String> contents) {
        for (Map.Entry<String, List<TextView>> entry : views.entrySet()) {
            String content = contents.get(entry.getKey());
            boolean visible = content != null && !content.isEmpty();
            for (TextView view : entry.getValue()) {
                if (view.getParent() == null) {
                    continue;
                }
                view.setVisibility(visible ? View.VISIBLE : View.GONE);
                if (visible) {
                    view.setText(content);
                }
            }
        }
    }

    private long getUpdateIntervalMillis() {
        int interval = 10;
        if (RemotePreferenceReader.isEnabled(module, KEY_NETWORK)) {
            interval = Math.min(interval, RemotePreferenceReader.getInt(module,
                    "systemui_statusbar_network_speed_interval", 2));
        }
        if (RemotePreferenceReader.isEnabled(module, KEY_BATTERY)) {
            interval = Math.min(interval, RemotePreferenceReader.getInt(module,
                    "systemui_statusbar_battery_info_interval", 2));
        }
        if (RemotePreferenceReader.isEnabled(module, KEY_TEMPERATURE)) {
            interval = Math.min(interval, RemotePreferenceReader.getInt(module,
                    "systemui_statusbar_device_temperature_interval", 2));
        }
        return Math.max(1, Math.min(10, interval)) * 1000L;
    }

    private boolean isScreenOn() {
        for (List<TextView> indicatorViews : views.values()) {
            for (TextView textView : indicatorViews) {
                PowerManager powerManager = textView.getContext().getSystemService(PowerManager.class);
                return powerManager == null || powerManager.isInteractive();
            }
        }
        return true;
    }

    private String buildNetworkSpeedText() {
        long now = System.currentTimeMillis();
        long tx = TrafficStats.getTotalTxBytes();
        long rx = TrafficStats.getTotalRxBytes();
        long txSpeed = 0;
        long rxSpeed = 0;
        if (tx >= 0 && rx >= 0 && lastTrafficSampleTime > 0) {
            long elapsed = Math.max(1, now - lastTrafficSampleTime);
            txSpeed = Math.max(0, (tx - lastTxBytes) * 1000L / elapsed);
            rxSpeed = Math.max(0, (rx - lastRxBytes) * 1000L / elapsed);
        }
        lastTrafficSampleTime = now;
        lastTxBytes = tx;
        lastRxBytes = rx;

        int threshold = RemotePreferenceReader.getInt(module,
                "systemui_statusbar_network_speed_slow_threshold", 64) * 1024;
        if (RemotePreferenceReader.isEnabled(module, "systemui_statusbar_network_speed_hide_slow")
                && Math.max(txSpeed, rxSpeed) < threshold) {
            return "";
        }
        boolean hideUnit = RemotePreferenceReader.isEnabled(module,
                "systemui_statusbar_network_speed_hide_unit");
        String mode = RemotePreferenceReader.getString(module,
                "systemui_statusbar_network_speed_mode", "down");
        if ("dual".equals(mode)) {
            return "↑" + formatSpeed(txSpeed, hideUnit) + "\n↓" + formatSpeed(rxSpeed, hideUnit);
        }
        if ("single".equals(mode)) {
            return "↑" + formatSpeed(txSpeed, hideUnit) + " ↓" + formatSpeed(rxSpeed, hideUnit);
        }
        return "↓" + formatSpeed(rxSpeed, hideUnit);
    }

    private String buildBatteryText(Properties properties) {
        if (properties == null || (RemotePreferenceReader.isEnabled(module,
                "systemui_statusbar_battery_info_charging_only")
                && !"Charging".equalsIgnoreCase(properties.getProperty("POWER_SUPPLY_STATUS")))) {
            return "";
        }
        int temperature = getIntProperty(properties, "POWER_SUPPLY_TEMP");
        float ratio = RemotePreferenceReader.isEnabled(module,
                "systemui_statusbar_battery_info_current_raw") ? 1f : 1000f;
        int rawCurrent = -Math.round(getIntProperty(properties, "POWER_SUPPLY_CURRENT_NOW") / ratio);
        if (RemotePreferenceReader.isEnabled(module, "systemui_statusbar_battery_info_positive_current")) {
            rawCurrent = Math.abs(rawCurrent);
        }
        float voltage = getIntProperty(properties, "POWER_SUPPLY_VOLTAGE_NOW") / 1000000f;
        String units = RemotePreferenceReader.getString(module,
                "systemui_statusbar_battery_info_hide_unit", "none");
        boolean hideTemperatureUnit = "all".equals(units) || "temperature".equals(units);
        boolean hideCurrentUnit = "all".equals(units) || "current_power".equals(units);
        boolean decimal = RemotePreferenceReader.isEnabled(module, "systemui_statusbar_battery_info_decimal");
        String temperatureText = (decimal ? String.format(Locale.getDefault(), "%.1f", temperature / 10f)
                : formatTemperature(temperature)) + (hideTemperatureUnit ? "" : "℃");
        String preferredUnit = Math.abs(rawCurrent) > 999 ? "A" : "mA";
        String currentText = (Math.abs(rawCurrent) > 999
                ? String.format(Locale.getDefault(), "%.2f", rawCurrent / 1000f)
                : String.valueOf(rawCurrent)) + (hideCurrentUnit ? "" : preferredUnit);
        String powerText = String.format(Locale.getDefault(), "%.2f", Math.abs(voltage * rawCurrent) / 1000f)
                + (hideCurrentUnit ? "" : "W");
        String separator = RemotePreferenceReader.isEnabled(module,
                "systemui_statusbar_battery_info_single_line") ? " " : "\n";
        boolean reverse = RemotePreferenceReader.isEnabled(module, "systemui_statusbar_battery_info_reverse");
        String content = RemotePreferenceReader.getString(module,
                "systemui_statusbar_battery_info_content", "temp_current");
        switch (content) {
            case "power":
                return powerText;
            case "current":
                return currentText;
            case "temp_power":
                return reverse ? powerText + separator + temperatureText
                        : temperatureText + separator + powerText;
            case "current_power":
                return reverse ? powerText + separator + currentText
                        : currentText + separator + powerText;
            case "temp_current":
            default:
                return reverse ? currentText + separator + temperatureText
                        : temperatureText + separator + currentText;
        }
    }

    private String buildTemperatureText(Properties properties) {
        if (properties == null) {
            return "";
        }
        int batteryTemperature = getIntProperty(properties, "POWER_SUPPLY_TEMP");
        Integer cpuTemperature = readCpuTemperature();
        if (cpuTemperature == null) {
            return "";
        }
        boolean hideUnit = RemotePreferenceReader.isEnabled(module,
                "systemui_statusbar_device_temperature_hide_unit");
        String unit = hideUnit ? "" : "℃";
        String battery = String.format(Locale.getDefault(), "%.1f", batteryTemperature / 10f) + unit;
        String cpu = String.format(Locale.getDefault(), "%.1f", cpuTemperature / 1000f) + unit;
        String content = RemotePreferenceReader.getString(module,
                "systemui_statusbar_device_temperature_content", "both");
        if ("battery".equals(content)) {
            return battery;
        }
        if ("cpu".equals(content)) {
            return cpu;
        }
        String separator = RemotePreferenceReader.isEnabled(module,
                "systemui_statusbar_device_temperature_single_line") ? " " : "\n";
        return RemotePreferenceReader.isEnabled(module, "systemui_statusbar_device_temperature_reverse")
                ? cpu + separator + battery : battery + separator + cpu;
    }

    private static String formatSpeed(long bytesPerSecond, boolean hideUnit) {
        double value = bytesPerSecond;
        String prefix = "B";
        if (value >= 1024d * 1024d) {
            value /= 1024d * 1024d;
            prefix = "M";
        } else if (value >= 1024d) {
            value /= 1024d;
            prefix = "K";
        }
        String number = value < 100d ? String.format(Locale.getDefault(), "%.1f", value)
                : String.format(Locale.getDefault(), "%.0f", value);
        return number + prefix + (hideUnit ? "" : "/s");
    }

    private static String formatTemperature(int value) {
        if (value % 10 == 0) {
            return String.valueOf(value / 10);
        }
        return String.format(Locale.getDefault(), "%.1f", value / 10f);
    }

    private static Properties readBatteryProperties() {
        try (FileInputStream input = new FileInputStream(BATTERY_UEVENT)) {
            Properties properties = new Properties();
            properties.load(input);
            return properties;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int getIntProperty(Properties properties, String key) {
        if (properties == null) {
            return 0;
        }
        try {
            return Integer.parseInt(properties.getProperty(key, "0"));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static Integer readCpuTemperature() {
        File[] zones = new File(THERMAL_ROOT).listFiles(pathname -> pathname.getName().startsWith("thermal_zone"));
        if (zones == null) {
            return null;
        }
        Integer fallback = null;
        for (File zone : zones) {
            try {
                int value = Integer.parseInt(readSmallFile(new File(zone, "temp")).trim());
                if (value < 10000 || value > 150000) {
                    continue;
                }
                String type = readSmallFile(new File(zone, "type")).toLowerCase(Locale.ROOT);
                if (type.contains("cpu") || type.contains("soc") || type.contains("ap")
                        || type.contains("cluster")) {
                    return value;
                }
                if (fallback == null) {
                    fallback = value;
                }
            } catch (Throwable ignored) {
                // 某些热区不对 SystemUI 开放，继续检查其余热区。
            }
        }
        return fallback;
    }

    private static String readSmallFile(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[128];
            int length = input.read(bytes);
            return length <= 0 ? "" : new String(bytes, 0, length, StandardCharsets.UTF_8);
        }
    }

    private static View findNamedView(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    private static ViewGroup findRightContainer(View root) {
        for (String name : new String[]{"statusIcons", "status_icons", "system_icon_area"}) {
            View candidate = findNamedView(root, name);
            if (candidate instanceof ViewGroup) {
                return (ViewGroup) candidate;
            }
        }
        return null;
    }

    private static ViewGroup parentOf(View view) {
        return view != null && view.getParent() instanceof ViewGroup
                ? (ViewGroup) view.getParent() : null;
    }

    private void reportObserved(String featureKey, String detail) {
        if (observedFeatures.add(featureKey)) {
            module.info("功能命中: " + featureKey + "；" + detail);
        }
    }
}
