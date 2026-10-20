package com.oninxl.prismsonal.hook;

import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 使用 MiuiClock 的精确更新时间回调，只修改资源名为 clock 的状态栏时钟。 */
final class StatusBarClockController {
    private static final String[] CLOCK_CLASSES = {
            "com.android.systemui.statusbar.views.MiuiClock",
            "com.android.systemui.statusbar.views.MiuiStatusBarClock",
            "com.android.systemui.statusbar.policy.Clock"
    };

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;

    StatusBarClockController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED)) {
            return;
        }
        List<Method> targets = SystemUiHooks.findDeclaredMethods(classLoader, CLOCK_CLASSES,
                "updateTime", method -> method.getParameterCount() == 0);
        if (targets.isEmpty()) {
            module.info("状态栏时钟自定义不支持：未找到 MiuiClock.updateTime()");
            return;
        }
        for (Method target : targets) {
            String hookId = "systemui.statusbar.clock." + target.getDeclaringClass().getName();
            hooks.interceptOnce(hookId, target, chain -> {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof TextView) {
                    updateClock((TextView) chain.getThisObject());
                }
                return result;
            });
        }
    }

    private void updateClock(TextView clock) {
        if (!"clock".equals(getResourceName(clock))) {
            return;
        }
        String pattern = RemotePreferenceReader.getString(module,
                "systemui_statusbar_clock_format", "HH:mm");
        try {
            clock.setText(new SimpleDateFormat(pattern, Locale.getDefault())
                    .format(System.currentTimeMillis()));
        } catch (IllegalArgumentException exception) {
            module.info("状态栏时钟格式无效：保留系统时钟文本");
            return;
        }
        int size = RemotePreferenceReader.getInt(module, "systemui_statusbar_clock_text_size", 12);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        clock.setTypeface(RemotePreferenceReader.isEnabled(module, "systemui_statusbar_clock_bold")
                ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        String align = RemotePreferenceReader.getString(module, "systemui_statusbar_clock_align", "start");
        clock.setGravity("center".equals(align) ? Gravity.CENTER
                : "end".equals(align) ? Gravity.CENTER_VERTICAL | Gravity.END
                : Gravity.CENTER_VERTICAL | Gravity.START);
        float density = clock.getResources().getDisplayMetrics().density;
        clock.setPaddingRelative(
                Math.round(RemotePreferenceReader.getInt(module,
                        "systemui_statusbar_clock_left_margin", 0) * density),
                Math.round(RemotePreferenceReader.getInt(module,
                        "systemui_statusbar_clock_vertical_offset", 0) * density),
                Math.round(RemotePreferenceReader.getInt(module,
                        "systemui_statusbar_clock_right_margin", 0) * density), 0);
        int fixedWidth = RemotePreferenceReader.getInt(module,
                "systemui_statusbar_clock_fixed_width", 0);
        if (fixedWidth > 0) {
            ViewGroup parent = clock.getParent() instanceof ViewGroup ? (ViewGroup) clock.getParent() : null;
            ViewGroup.LayoutParams params = parent instanceof LinearLayout
                    ? new LinearLayout.LayoutParams(Math.round(fixedWidth * density),
                    ViewGroup.LayoutParams.MATCH_PARENT)
                    : new ViewGroup.MarginLayoutParams(Math.round(fixedWidth * density),
                    ViewGroup.LayoutParams.MATCH_PARENT);
            clock.setLayoutParams(params);
        }
        if (observedFeatures.add(PreferenceStore.KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED)) {
            module.info("功能命中: " + PreferenceStore.KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED
                    + "；状态栏时钟格式和样式已应用");
        }
    }

    private static String getResourceName(View view) {
        try {
            return view.getResources().getResourceEntryName(view.getId());
        } catch (Throwable ignored) {
            return "";
        }
    }
}
