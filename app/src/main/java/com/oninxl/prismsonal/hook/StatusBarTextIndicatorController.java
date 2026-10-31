package com.oninxl.prismsonal.hook;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 在 Android 17 的状态栏根视图上插入独立文本控件。
 *
 * <p>参考 HyperCeiler 的 Android 17 入口类，并保留 customiuizer 的电池 uevent 数据格式。
 * 不依赖隐藏的 Kotlin Flow 实现，因此 Android/HyperOS 更新时只会失去文本注入，不会破坏原有
 * 状态栏图标管线。</p>
 */
final class StatusBarTextIndicatorController {
    private static final String[] STATUS_BAR_VIEW_CLASSES = {
            "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView",
            "com.android.systemui.statusbar.phone.PhoneStatusBarView"
    };
    private static final String KEY_BATTERY = PreferenceStore.KEY_STATUS_BAR_BATTERY_INFO_ENABLED;
    private static final String TAG_PREFIX = "prismsonal.statusbar.text.";
    private static final String BATTERY_UEVENT = "/sys/class/power_supply/battery/uevent";
    /**
     * 双行状态栏信息应比时钟更紧凑。HyperCeiler 的双行样式会把 13 的配置值折半，
     * 这里直接使用等效的 sp 值，避免把时钟字号原样套用到信息控件上。
     */
    private static final int DEFAULT_TEXT_SIZE_SP = 7;

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;
    private final Map<String, List<TextView>> views = new HashMap<>();
    private final Map<TextView, TextStyle> baseTextStyles = new WeakHashMap<>();
    private final Map<TextView, TextView> sourceClocks = new WeakHashMap<>();
    private final Map<ViewGroup, ViewTreeObserver.OnPreDrawListener> clockColorObservers =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final Handler mainHandler = new Handler();
    private final Object workerLock = new Object();

    private HandlerThread workerThread;
    private Handler workerHandler;
    private boolean attachmentSeen;

    StatusBarTextIndicatorController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isEnabled(module, KEY_BATTERY)) {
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
                    ((ViewGroup) targetView).post(() -> attachSafely((ViewGroup) targetView));
                }
                return result;
            });
        }
    }

    /** 任何布局差异都只能禁用本模块的文本控件，绝不能影响 SystemUI 自身生命周期。 */
    private void attachSafely(ViewGroup root) {
        try {
            attach(root);
        } catch (Throwable throwable) {
            module.error("状态栏信息控件挂接失败", throwable);
        }
    }

    private void attach(ViewGroup root) {
        boolean attached = false;
        try {
            attached |= attachFeature(root, KEY_BATTERY, "battery", false);
        } catch (Throwable throwable) {
            module.error("电池信息挂接失败", throwable);
        }
        if (attached) {
            attachmentSeen = true;
            ensureClockColorObserver(root);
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
        RightContainer rightContainer = atRight ? findSafeRightContainer(root) : null;
        ViewGroup target = atRight ? rightContainer == null ? null : rightContainer.parent : parentOf(clock);
        if (target == null) {
            return false;
        }
        String tag = TAG_PREFIX + name;
        TextView textView = target.findViewWithTag(tag);
        if (textView == null) {
            textView = createTextView(root.getContext(), name, clock);
            try {
                // 只能插入状态图标列表的外层父容器，禁止向 statusIcons 本身添加普通 TextView。
                int index = atRight ? rightContainer.index : clock == null ? target.getChildCount()
                        : Math.min(target.getChildCount(), target.indexOfChild(clock) + 1);
                target.addView(textView, index);
            } catch (Throwable throwable) {
                module.error("添加状态栏信息控件失败: " + name, throwable);
                return false;
            }
        }
        TextView clockText = clock instanceof TextView ? (TextView) clock : null;
        rememberBaseTextStyle(textView, clockText);
        List<TextView> featureViews = views.computeIfAbsent(featureKey, ignored -> new ArrayList<>());
        if (!featureViews.contains(textView)) {
            featureViews.add(textView);
        }
        applyTextStyle(textView, featureKey);
        syncClockTextColor(textView, clockText);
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
            copyClockTextAppearance(textView, (TextView) clock);
        }
        return textView;
    }

    private void rememberBaseTextStyle(TextView textView, TextView clock) {
        if (!baseTextStyles.containsKey(textView)) {
            baseTextStyles.put(textView, TextStyle.from(clock == null ? textView : clock));
        }
        if (clock != null) {
            sourceClocks.put(textView, clock);
        }
    }

    private static void copyClockTextAppearance(TextView target, TextView clock) {
        target.setTextSize(TypedValue.COMPLEX_UNIT_PX, clock.getTextSize());
        target.setTypeface(clock.getTypeface());
        target.setTextScaleX(clock.getTextScaleX());
        target.setLetterSpacing(clock.getLetterSpacing());
        target.setIncludeFontPadding(clock.getIncludeFontPadding());
        syncClockTextColor(target, clock);
    }

    private static void syncClockTextColor(TextView target, TextView clock) {
        if (clock == null) {
            return;
        }
        ColorStateList colors = clock.getTextColors();
        if (colors != null && !colors.equals(target.getTextColors())) {
            target.setTextColor(colors);
        }
    }

    private void ensureClockColorObserver(ViewGroup root) {
        synchronized (clockColorObservers) {
            if (clockColorObservers.containsKey(root)) {
                return;
            }
            ViewTreeObserver.OnPreDrawListener listener = new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (!root.isAttachedToWindow()) {
                        ViewTreeObserver observer = root.getViewTreeObserver();
                        if (observer.isAlive()) {
                            observer.removeOnPreDrawListener(this);
                        }
                        synchronized (clockColorObservers) {
                            clockColorObservers.remove(root);
                        }
                        return true;
                    }
                    View clock = findNamedView(root, "clock");
                    if (!(clock instanceof TextView)) {
                        return true;
                    }
                    TextView source = (TextView) clock;
                    for (Map.Entry<TextView, TextView> entry : sourceClocks.entrySet()) {
                        TextView target = entry.getKey();
                        if (target != null && target.getParent() != null
                                && entry.getValue() == source) {
                            syncClockTextColor(target, source);
                        }
                    }
                    return true;
                }
            };
            root.getViewTreeObserver().addOnPreDrawListener(listener);
            clockColorObservers.put(root, listener);
        }
    }

    private void applyTextStyle(TextView textView, String featureKey) {
        String prefix = getPreferencePrefix(featureKey);
        int textSize = RemotePreferenceReader.getInt(module, prefix + "text_size",
                DEFAULT_TEXT_SIZE_SP);
        TextStyle baseStyle = baseTextStyles.get(textView);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        Typeface baseTypeface = baseStyle == null ? Typeface.DEFAULT : baseStyle.typeface;
        textView.setTypeface(RemotePreferenceReader.isEnabled(module, prefix + "bold")
                ? Typeface.create(baseTypeface, Typeface.BOLD) : baseTypeface);
        textView.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        boolean multipleLines = usesMultipleLines(featureKey);
        textView.setSingleLine(!multipleLines);
        TextView sourceClock = sourceClocks.get(textView);
        textView.setIncludeFontPadding(multipleLines ? false
                : sourceClock == null || sourceClock.getIncludeFontPadding());
        textView.setLineSpacing(0f, multipleLines ? 0.9f : 1f);
        ViewGroup.LayoutParams layoutParams = textView.getLayoutParams();
        if (layoutParams != null) {
            // 让双行文本在状态栏固定高度内居中，避免 wrap-content 的基线下沉。
            layoutParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT;
            textView.setLayoutParams(layoutParams);
        }
    }

    private boolean usesMultipleLines(String featureKey) {
        String prefix = "systemui_statusbar_battery_info_";
        boolean singleLine = RemotePreferenceReader.isEnabled(module, prefix + "single_line");
        String content = RemotePreferenceReader.getString(module, prefix + "content", "temp_current");
        return !singleLine && ("temp_current".equals(content)
                || "temp_power".equals(content)
                || "current_power".equals(content));
    }

    private static String getPreferencePrefix(String featureKey) {
        return "systemui_statusbar_battery_info_";
    }

    private void startWorkerIfNeeded() {
        synchronized (workerLock) {
            if (workerHandler != null) {
                return;
            }
            workerThread = new HandlerThread("PrismsonalStatusInfo");
            workerThread.start();
            workerHandler = new Handler(workerThread.getLooper());
            if (RemotePreferenceReader.isEnabled(module, KEY_BATTERY)) {
                workerHandler.post(this::refreshBatteryOnWorker);
            }
        }
    }

    private void refreshBatteryOnWorker() {
        boolean enabled = RemotePreferenceReader.isEnabled(module, KEY_BATTERY);
        String content = enabled && isScreenOn() ? buildBatteryText(readBatteryProperties()) : "";
        mainHandler.post(() -> updateFeatureViews(KEY_BATTERY, content));
        if (enabled) {
            Handler handler = getWorkerHandler();
            if (handler != null) {
                handler.postDelayed(this::refreshBatteryOnWorker,
                        getIntervalMillis("systemui_statusbar_battery_info_interval"));
            }
        }
    }

    private Handler getWorkerHandler() {
        synchronized (workerLock) {
            return workerHandler;
        }
    }

    private void updateFeatureViews(String featureKey, String content) {
        List<TextView> featureViews = views.get(featureKey);
        if (featureViews == null) {
            return;
        }
        boolean visible = content != null && !content.isEmpty();
        for (TextView view : featureViews) {
            if (view.getParent() == null) {
                continue;
            }
            view.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (visible) {
                view.setText(content);
            }
        }
    }

    private long getIntervalMillis(String key) {
        int interval = RemotePreferenceReader.getInt(module, key, 2);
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

    private String buildBatteryText(Properties properties) {
        if (properties == null || (RemotePreferenceReader.isEnabled(module,
                "systemui_statusbar_battery_info_charging_only")
                && !"Charging".equalsIgnoreCase(properties.getProperty("POWER_SUPPLY_STATUS")))) {
            return "";
        }
        int temperature = getIntProperty(properties, "POWER_SUPPLY_TEMP");
        int rawCurrent = -Math.round(getIntProperty(properties, "POWER_SUPPLY_CURRENT_NOW") / 1000f);
        if (RemotePreferenceReader.isEnabled(module, "systemui_statusbar_battery_info_positive_current")) {
            rawCurrent = Math.abs(rawCurrent);
        }
        float voltage = getIntProperty(properties, "POWER_SUPPLY_VOLTAGE_NOW") / 1000000f;
        String units = RemotePreferenceReader.getString(module,
                "systemui_statusbar_battery_info_hide_unit", "none");
        boolean hideTemperatureUnit = "all".equals(units) || "temperature".equals(units);
        boolean hideCurrentUnit = "all".equals(units) || "current_power".equals(units);
        String temperatureText = formatThreeSignificantDigits(temperature / 10d)
                + (hideTemperatureUnit ? "" : "℃");
        String preferredUnit = Math.abs(rawCurrent) > 999 ? "A" : "mA";
        String currentText = (Math.abs(rawCurrent) > 999
                ? formatThreeSignificantDigits(rawCurrent / 1000d)
                : formatThreeSignificantDigits(rawCurrent)) + (hideCurrentUnit ? "" : preferredUnit);
        String powerText = formatThreeSignificantDigits(Math.abs(voltage * rawCurrent) / 1000d)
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

    /**
     * 保持显示宽度稳定且可比较：个位数保留两位、小于百的数保留一位，
     * 其余保留整数，统一显示三位有效数字。
     */
    private static String formatThreeSignificantDigits(double value) {
        int fractionDigits = Math.abs(value) < 10d ? 2 : Math.abs(value) < 100d ? 1 : 0;
        double scale = Math.pow(10d, fractionDigits);
        double rounded = Math.round(value * scale) / scale;
        if (fractionDigits == 2 && Math.abs(rounded) >= 10d) {
            fractionDigits = 1;
        }
        if (fractionDigits == 1 && Math.abs(rounded) >= 100d) {
            fractionDigits = 0;
        }
        return String.format(Locale.getDefault(), "%." + fractionDigits + "f", value);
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

    private static View findNamedView(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    /**
     * statusIcons 是 SystemUI 的受管图标列表，只能容纳系统图标视图。自定义文本必须放到其父
     * 容器，位置紧邻 statusIcons 之前，才能既位于右侧最左端又避免 IconManager 类型转换崩溃。
     */
    private static RightContainer findSafeRightContainer(View root) {
        for (String name : new String[]{"statusIcons", "status_icons"}) {
            View icons = findNamedView(root, name);
            ViewGroup parent = parentOf(icons);
            if (parent != null && !isManagedIconContainer(parent)) {
                int index = parent.indexOfChild(icons);
                if (index >= 0) {
                    return new RightContainer(parent, index);
                }
            }
        }
        return null;
    }

    private static boolean isManagedIconContainer(ViewGroup view) {
        return view.getClass().getName().contains("StatusIconContainer");
    }

    private static ViewGroup parentOf(View view) {
        return view != null && view.getParent() instanceof ViewGroup
                ? (ViewGroup) view.getParent() : null;
    }

    private static final class TextStyle {
        final Typeface typeface;

        TextStyle(Typeface typeface) {
            this.typeface = typeface == null ? Typeface.DEFAULT : typeface;
        }

        static TextStyle from(TextView textView) {
            return new TextStyle(textView.getTypeface());
        }
    }

    private static final class RightContainer {
        final ViewGroup parent;
        final int index;

        RightContainer(ViewGroup parent, int index) {
            this.parent = parent;
            this.index = index;
        }
    }

    private void reportObserved(String featureKey, String detail) {
        if (observedFeatures.add(featureKey)) {
            module.info("功能命中: " + featureKey + "；" + detail);
        }
    }
}
