package com.oninxl.prismsonal.hook;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Styles and updates SystemUI's own network-speed icon, without modifying its icon list. */
final class SystemNetworkSpeedController {
    private static final String CONTROLLER = "com.android.systemui.statusbar.policy.NetworkSpeedController";
    private static final String VIEW = "com.android.systemui.statusbar.views.NetworkSpeedView";
    private static final String ENABLED = PreferenceStore.KEY_STATUS_BAR_NETWORK_SPEED_ENABLED;
    private static final String PREFIX = "systemui_statusbar_network_speed_";
    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;
    private final Handler main = new Handler(Looper.getMainLooper());
    // Only touched on the main thread, and does not retain detached SystemUI views.
    private final Set<View> views = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> diagnosedViews = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> shownViews = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<TextView, Typeface> baseTypefaces = new WeakHashMap<>();
    private final NetworkSpeedSample sample = new NetworkSpeedSample();
    private final Runnable refreshTask = this::refreshOnWorker;
    private Handler worker;
    private Context application;
    private Method setNetworkSpeed;
    private volatile String latestText;
    private volatile boolean hasViews;

    SystemNetworkSpeedController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isEnabled(module, ENABLED)) return;
        allowNativeStatusBarIcon(classLoader);
        installControllerHook(classLoader);
        installViewHooks(classLoader);
    }

    /** Some MIUI versions exclude this stock slot from the ordinary status bar. */
    private void allowNativeStatusBarIcon(ClassLoader classLoader) {
        for (String className : new String[]{"com.android.systemui.statusbar.phone.MiuiIconManagerUtils",
                "com.android.systemui.statusbar.phone.ui.MiuiIconManagerUtils"}) {
            try {
                Class<?> owner = Class.forName(className, false, classLoader);
                Field field = owner.getDeclaredField("RIGHT_BLOCK_LIST");
                field.setAccessible(true);
                Object value = field.get(null);
                if (value instanceof List<?>) {
                    List<?> slots = (List<?>) value;
                    while (slots.remove("network_speed")) { /* remove duplicate entries */ }
                    module.info("已允许系统网速图标显示在普通状态栏");
                    return;
                }
            } catch (ClassNotFoundException | NoSuchFieldException ignored) {
                // Try the other ROM class name.
            } catch (Throwable throwable) {
                module.error("无法调整系统网速图标屏蔽列表", throwable);
                return;
            }
        }
    }

    private void installControllerHook(ClassLoader classLoader) {
        List<Method> methods = SystemUiHooks.findDeclaredMethods(classLoader, new String[]{CONTROLLER},
                "updateText", method -> method.getParameterCount() == 1
                        && method.getParameterTypes()[0] == String[].class);
        for (Method method : methods) {
            hooks.interceptOnce("systemui.statusbar.network-speed.controller-text."
                    + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                String text = latestText;
                if (text != null && RemotePreferenceReader.isEnabled(module, ENABLED)) {
                    return chain.proceed(new Object[]{new String[]{text, ""}});
                }
                return chain.proceed();
            });
        }
        if (methods.isEmpty()) module.info("网速控制器不支持：未找到 updateText(String[])；仅使用视图更新");
    }

    private void installViewHooks(ClassLoader classLoader) {
        List<Method> setters = SystemUiHooks.findDeclaredMethods(classLoader, new String[]{VIEW},
                "setNetworkSpeed", method -> method.getParameterCount() == 2
                        && method.getParameterTypes()[0].isAssignableFrom(String.class)
                        && method.getParameterTypes()[1].isAssignableFrom(String.class));
        if (!setters.isEmpty()) {
            setNetworkSpeed = setters.get(0);
            try {
                setNetworkSpeed.setAccessible(true);
            } catch (Throwable throwable) {
                module.error("无法访问系统网速视图更新接口", throwable);
                setNetworkSpeed = null;
            }
            for (Method method : setters) {
                hooks.interceptOnce("systemui.statusbar.network-speed.view-text."
                        + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                    View view = chain.getThisObject() instanceof View ? (View) chain.getThisObject() : null;
                    String text = latestText;
                    Object result = view != null && isNativeSpeedView(view) && text != null
                            && RemotePreferenceReader.isEnabled(module, ENABLED)
                            ? chain.proceed(new Object[]{text, ""}) : chain.proceed();
                    postViewUpdate(view);
                    return result;
                });
            }
        }
        boolean found = !setters.isEmpty();
        for (String name : new String[]{"onFinishInflate", "onAttachedToWindow", "updateResources", "updateNetworkSpeed"}) {
            List<Method> methods = SystemUiHooks.findDeclaredMethods(classLoader, new String[]{VIEW},
                    name, method -> method.getParameterCount() == 0);
            for (Method method : methods) {
                found |= hooks.interceptOnce("systemui.statusbar.network-speed.view."
                        + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                    Object result = chain.proceed();
                    if (chain.getThisObject() instanceof View) postViewUpdate((View) chain.getThisObject());
                    return result;
                });
            }
        }
        if (!found) module.info("网速显示不支持：未找到系统 NetworkSpeedView 挂接点");
    }

    private static boolean isNativeSpeedView(View view) {
        if ("slot_text_icon".equals(view.getTag())) return false;
        try {
            Object slot = view.getClass().getMethod("getSlot").invoke(view);
            return !(slot instanceof String) || ((String) slot).isEmpty()
                    || "network_speed".equals(slot);
        } catch (Throwable ignored) {
            // Older ROMs do not expose the slot on the view.
            return true;
        }
    }

    private void postViewUpdate(View view) {
        if (view == null || !isNativeSpeedView(view)) return;
        view.post(() -> registerView(view));
    }

    private void registerView(View view) {
        try {
            if (!RemotePreferenceReader.isEnabled(module, ENABLED) || !isNativeSpeedView(view)) return;
            TextView number = number(view);
            if (number == null) return;
            views.add(view);
            hasViews = true;
            rememberBaseTypeface(number);
            applyStyle(view, number);
            String text = latestText;
            if (text != null && !text.contentEquals(number.getText())) number.setText(text);
            if (view.isAttachedToWindow()) {
                if (diagnosedViews.add(view)) {
                    module.info("系统网速视图已挂接；当前可见=" + view.isShown()
                            + "；视图路径=" + describeViewPath(view));
                }
                if (view.isShown() && shownViews.add(view)) {
                    module.info("系统网速视图已显示；视图路径=" + describeViewPath(view));
                    if (observedFeatures.add(ENABLED)) {
                        module.info("功能命中: " + ENABLED + "；系统网速视图已接管");
                    }
                }
            }
            startWorker(view.getContext());
        } catch (Throwable throwable) {
            module.error("系统网速视图适配失败", throwable);
        }
    }

    private void startWorker(Context context) {
        if (worker != null) return;
        application = context.getApplicationContext();
        if (application == null) application = context;
        HandlerThread thread = new HandlerThread("PrismsonalNetworkSpeed");
        thread.start();
        worker = new Handler(thread.getLooper());
        try {
            registerReceivers();
        } catch (Throwable throwable) {
            module.error("网速设置即时刷新不可用", throwable);
        }
        requestRefresh(0L);
    }

    private void registerReceivers() {
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) worker.post(sample::reset);
                requestRefresh(250L);
            }
        };
        IntentFilter settings = new IntentFilter(PreferenceStore.ACTION_NETWORK_SPEED_SETTINGS_CHANGED);
        IntentFilter screen = new IntentFilter();
        screen.addAction(Intent.ACTION_SCREEN_ON);
        screen.addAction(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            application.registerReceiver(receiver, settings, Context.RECEIVER_EXPORTED);
            application.registerReceiver(receiver, screen, Context.RECEIVER_NOT_EXPORTED);
        } else {
            application.registerReceiver(receiver, settings);
            application.registerReceiver(receiver, screen);
        }
    }

    private void requestRefresh(long delay) {
        if (worker == null) return;
        worker.post(() -> {
            worker.removeCallbacks(refreshTask);
            worker.postDelayed(refreshTask, delay);
        });
    }

    private void refreshOnWorker() {
        try {
            boolean enabled = RemotePreferenceReader.isEnabled(module, ENABLED);
            PowerManager power = application.getSystemService(PowerManager.class);
            boolean active = enabled && hasViews && (power == null || power.isInteractive());
            String text = null;
            if (active) {
                long tx = TrafficStats.getTotalTxBytes();
                long rx = TrafficStats.getTotalRxBytes();
                sample.update(SystemClock.elapsedRealtime(), tx, rx);
                if (tx >= 0 && rx >= 0) {
                    text = sample.text(RemotePreferenceReader.getString(module, PREFIX + "mode", "down"),
                            RemotePreferenceReader.isEnabled(module, PREFIX + "hide_slow"),
                            RemotePreferenceReader.getInt(module, PREFIX + "slow_threshold", 64));
                }
            } else {
                sample.reset();
            }
            latestText = text;
            final String current = text;
            main.post(() -> updateViews(current));
            int seconds = Math.max(1, Math.min(10, RemotePreferenceReader.getInt(module, PREFIX + "interval", 2)));
            worker.postDelayed(refreshTask, active ? seconds * 1000L : 10000L);
        } catch (Throwable throwable) {
            module.error("网速采样失败", throwable);
            worker.postDelayed(refreshTask, 10000L);
        }
    }

    private void updateViews(String text) {
        try {
            hasViews = !views.isEmpty();
            for (View view : views.toArray(new View[0])) {
                if (!view.isAttachedToWindow() || !RemotePreferenceReader.isEnabled(module, ENABLED)) continue;
                if (text != null && setNetworkSpeed != null
                        && setNetworkSpeed.getDeclaringClass().isInstance(view)) {
                    try {
                        setNetworkSpeed.invoke(view, text, "");
                    } catch (Throwable throwable) {
                        module.error("系统网速视图刷新失败", throwable);
                    }
                }
                TextView number = number(view);
                if (number != null) {
                    applyStyle(view, number);
                    if (text != null && !text.contentEquals(number.getText())) number.setText(text);
                }
            }
        } catch (Throwable throwable) {
            module.error("网速显示更新失败", throwable);
        }
    }

    private void applyStyle(View view, TextView number) {
        boolean dual = "dual".equals(RemotePreferenceReader.getString(module, PREFIX + "mode", "down"));
        int size = Math.max(6, Math.min(40, RemotePreferenceReader.getInt(module, PREFIX + "text_size", 7)));
        number.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        boolean bold = RemotePreferenceReader.isEnabled(module, PREFIX + "bold");
        Typeface base = baseTypefaces.get(number);
        if (base == null) {
            base = number.getTypeface();
            if (base == null) base = Typeface.create("sans-serif", Typeface.NORMAL);
            baseTypefaces.put(number, base);
        }
        Typeface selected = bold ? base : Typeface.create("sans-serif", Typeface.NORMAL);
        number.setTypeface(selected, Typeface.NORMAL); // clear any synthetic bold
        number.setTypeface(selected);
        number.setSingleLine(!dual);
        number.setMinLines(dual ? 2 : 1);
        number.setMaxLines(dual ? 2 : 1);
        number.setIncludeFontPadding(!dual);
        number.setLineSpacing(0f, dual ? 0.9f : 1f);
        number.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        number.setTranslationY(0f);
        ViewGroup.LayoutParams params = number.getLayoutParams();
        if (params != null) {
            boolean changed = params.height != ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.MATCH_PARENT;
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
                changed |= margins.topMargin != 0 || margins.bottomMargin != 0;
                margins.topMargin = margins.bottomMargin = 0;
            }
            if (params instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams frame = (FrameLayout.LayoutParams) params;
                int gravity = Gravity.START | Gravity.CENTER_VERTICAL;
                changed |= frame.gravity != gravity;
                frame.gravity = gravity;
            }
            if (changed) number.setLayoutParams(params);
        }
        Object unit = SystemUiHooks.getFieldValue(view, "mNetworkSpeedUnitText");
        if (unit instanceof View) ((View) unit).setVisibility(View.GONE);
    }

    private static TextView number(View view) {
        Object value = SystemUiHooks.getFieldValue(view, "mNetworkSpeedNumberText");
        return value instanceof TextView ? (TextView) value : null;
    }

    private void rememberBaseTypeface(TextView number) {
        if (!baseTypefaces.containsKey(number)) {
            Typeface base = number.getTypeface();
            baseTypefaces.put(number, base == null
                    ? Typeface.create("sans-serif", Typeface.NORMAL) : base);
        }
    }

    private static String describeViewPath(View view) {
        StringBuilder path = new StringBuilder(view.getClass().getSimpleName());
        ViewParent parent = view.getParent();
        for (int depth = 0; parent instanceof View && depth < 10; depth++) {
            path.append(" <- ").append(parent.getClass().getSimpleName());
            parent = parent.getParent();
        }
        return path.toString();
    }
}
