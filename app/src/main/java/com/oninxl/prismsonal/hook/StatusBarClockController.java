package com.oninxl.prismsonal.hook;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.PowerManager;
import android.text.format.DateFormat;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.WeakHashMap;

/** Customize the status bar clock while retaining the system's normal clock updates. */
final class StatusBarClockController {
    private static final int DEFAULT_TEXT_SIZE_SP = 12;
    private static final String[] CLOCK_CLASSES = {
            "com.android.systemui.statusbar.views.MiuiClock",
            "com.android.systemui.statusbar.views.MiuiStatusBarClock",
            "com.android.systemui.statusbar.policy.Clock"
    };
    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;
    private final Map<TextView, ClockState> clocks = Collections.synchronizedMap(new WeakHashMap<>());
    private SharedPreferences.OnSharedPreferenceChangeListener preferenceListener;

    StatusBarClockController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED)) return;
        List<Method> targets = SystemUiHooks.findDeclaredMethods(classLoader, CLOCK_CLASSES,
                "updateTime", method -> method.getParameterCount() == 0);
        if (targets.isEmpty()) {
            module.info("状态栏时钟自定义不支持：未找到 MiuiClock.updateTime()");
            return;
        }
        for (Method target : targets) {
            target.setAccessible(true);
            hooks.interceptOnce("systemui.statusbar.clock." + target.getDeclaringClass().getName(), target, chain -> {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof TextView) {
                    updateClock((TextView) chain.getThisObject(), target);
                }
                return result;
            });
        }
        try {
            SharedPreferences prefs = module.getRemotePreferences(PreferenceStore.REMOTE_PREFERENCES_FILE);
            preferenceListener = (preferences, key) -> {
                if (key == null || !key.startsWith("systemui_statusbar_clock_")) return;
                synchronized (clocks) {
                    for (Map.Entry<TextView, ClockState> entry : clocks.entrySet()) {
                        TextView clock = entry.getKey();
                        ClockState state = entry.getValue();
                        clock.post(() -> refreshSystemClock(clock, state));
                    }
                }
            };
            prefs.registerOnSharedPreferenceChangeListener(preferenceListener);
        } catch (Throwable ignored) {
            module.info("状态栏时钟：无法监听设置变化，将在系统时钟下次更新时应用");
        }
    }

    private void updateClock(TextView clock, Method updateTime) {
        if (!"clock".equals(getResourceName(clock))) return;
        ClockState state = clocks.get(clock);
        if (state == null) {
            state = new ClockState(clock, updateTime);
            clocks.put(clock, state);
            ClockState captured = state;
            clock.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) { scheduleTick(clock, captured); }
                @Override public void onViewDetachedFromWindow(View view) { clock.removeCallbacks(captured.tick); }
            });
        }
        int size = RemotePreferenceReader.getInt(module, "systemui_statusbar_clock_text_size", DEFAULT_TEXT_SIZE_SP);
        float sizePx = size == DEFAULT_TEXT_SIZE_SP ? state.textSizePx
                : TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size,
                        clock.getResources().getDisplayMetrics());
        if (clock.getTextSize() != sizePx) clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx);
        Typeface typeface = RemotePreferenceReader.isEnabled(module, "systemui_statusbar_clock_bold")
                ? state.boldTypeface : state.typeface;
        if (!typeface.equals(clock.getTypeface())) clock.setTypeface(typeface);
        if (showSeconds()) renderSeconds(clock, state);
        scheduleTick(clock, state);
        if (observedFeatures.add(PreferenceStore.KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED)) {
            module.info("功能命中: " + PreferenceStore.KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED + "；状态栏时钟样式已应用");
        }
    }

    private boolean showSeconds() {
        return RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_STATUS_BAR_CLOCK_SHOW_SECONDS);
    }

    private void renderSeconds(TextView clock, ClockState state) {
        String pattern = DateFormat.is24HourFormat(clock.getContext()) ? "HH:mm:ss" : "h:mm:ss";
        Locale locale = Locale.getDefault();
        TimeZone zone = TimeZone.getDefault();
        if (state.formatter == null || !pattern.equals(state.pattern)
                || !locale.equals(state.locale) || !zone.equals(state.timeZone)) {
            state.pattern = pattern;
            state.locale = locale;
            state.timeZone = zone;
            state.formatter = new SimpleDateFormat(pattern, locale);
            state.formatter.setTimeZone(zone);
        }
        String text = state.formatter.format(System.currentTimeMillis());
        if (!TextUtils.equals(clock.getText(), text)) clock.setText(text);
    }

    private void scheduleTick(TextView clock, ClockState state) {
        clock.removeCallbacks(state.tick);
        if (clock.isAttachedToWindow() && showSeconds()) {
            clock.postOnAnimationDelayed(state.tick, 1000 - System.currentTimeMillis() % 1000);
        }
    }

    private void refreshSystemClock(TextView clock, ClockState state) {
        if (!clock.isAttachedToWindow()) return;
        try {
            state.updateTime.invoke(clock);
        } catch (Throwable throwable) {
            module.error("状态栏时钟刷新失败", throwable);
        }
    }

    private static String getResourceName(View view) {
        try { return view.getResources().getResourceEntryName(view.getId()); }
        catch (Throwable ignored) { return ""; }
    }

    private final class ClockState {
        final float textSizePx;
        final Typeface typeface;
        final Typeface boldTypeface;
        final Method updateTime;
        final Runnable tick;
        SimpleDateFormat formatter;
        String pattern;
        Locale locale;
        TimeZone timeZone;

        ClockState(TextView clock, Method updateTime) {
            textSizePx = clock.getTextSize();
            typeface = clock.getTypeface() == null ? Typeface.DEFAULT : clock.getTypeface();
            boldTypeface = Typeface.create(typeface, Typeface.BOLD);
            this.updateTime = updateTime;
            WeakReference<TextView> reference = new WeakReference<>(clock);
            tick = () -> {
                TextView view = reference.get();
                if (view == null || !view.isAttachedToWindow() || !showSeconds()) return;
                PowerManager power = view.getContext().getSystemService(PowerManager.class);
                if (view.isShown() && (power == null || power.isInteractive())) renderSeconds(view, this);
                scheduleTick(view, this);
            };
        }
    }
}
