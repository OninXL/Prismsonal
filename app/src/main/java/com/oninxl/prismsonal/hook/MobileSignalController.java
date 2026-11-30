package com.oninxl.prismsonal.hook;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.BlendModeColorFilter;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SubscriptionManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HyperOS 状态栏的双卡合并信号图标。
 *
 * <p>不替换 SystemUI 内部的 Kotlin Flow。不同版本的 Flow 字段和可见性语义变化很大，
 * 直接替换会让整个功能失效。这里记录两张 SIM 的真实根视图，监听信号 ImageView 的资源更新，
 * 并在主卡 ImageView 原位置绘制组合图标。</p>
 */
final class MobileSignalController {
    private static final String[] MOBILE_BINDER_CLASSES = {
            "com.android.systemui.statusbar.pipeline.mobile.ui.binder.MiuiMobileIconBinder"
    };
    private static final String[] MODERN_MOBILE_VIEW_CLASSES = {
            "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView"
    };
    private static final String MODERN_STATUS_BAR_VIEW =
            "com.android.systemui.statusbar.pipeline.shared.ui.view.ModernStatusBarView";
    private static final String DARK_ICON_DISPATCHER = "com.android.systemui.plugins.DarkIconDispatcher";
    private static final String[] MOBILE_SIGNAL_CONTROLLER_CLASSES = {
            "com.android.systemui.statusbar.connectivity.MobileSignalController"
    };
    private static final int INVALID_SUBSCRIPTION_ID = -1;
    private static final Pattern LEVEL_TOKEN = Pattern.compile("(?:^|_)([0-5])(?:_|$)");
    private static final Pattern LEVEL_SUFFIX = Pattern.compile("(?:level|signal)[^0-5]*([0-5])");

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;
    private final Map<Integer, Integer> signalLevels = new ConcurrentHashMap<>();
    private final List<RootBinding> boundRoots = Collections.synchronizedList(new ArrayList<>());
    private final Map<ImageView, DualRowBinding> dualRows = Collections.synchronizedMap(
            new IdentityHashMap<>());
    private final Map<ImageView, Integer> sourceSubscriptions = Collections.synchronizedMap(
            new WeakHashMap<>());
    private final ThreadLocal<Boolean> applyingCombinedDrawable = new ThreadLocal<>();
    private final ThreadLocal<Boolean> applyingVisibility = new ThreadLocal<>();
    private final Map<View, RootBinding> visibilityBindings = Collections.synchronizedMap(
            new WeakHashMap<>());
    private final Map<View, Boolean> watchedSignalViews = Collections.synchronizedMap(
            new WeakHashMap<>());
    private final Map<Object, Set<ViewGroup>> tintFlowRoots = Collections.synchronizedMap(
            new WeakHashMap<>());
    private final Map<ViewGroup, TintState> tintStates = Collections.synchronizedMap(
            new WeakHashMap<>());
    private final Map<ImageView, TintState> nativeSignalTints = Collections.synchronizedMap(
            new WeakHashMap<>());
    private final Map<View, Integer> systemDarkColors = Collections.synchronizedMap(
            new WeakHashMap<>());
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable refreshRunnable = this::refreshDualRowsSafely;

    private volatile Context systemUiContext;
    private volatile boolean wifiConnected;
    private boolean networkCallbackRegistered;
    private boolean constructBindHookInstalled;
    private boolean visibilityHookInstalled;
    private volatile boolean unsupportedReported;
    private boolean refreshFailureReported;

    MobileSignalController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (!dualRowEnabled() && !hideOnWifiEnabled()) return;
        installModernMobileConstructors(classLoader);
        if (dualRowEnabled()) installDarkColorHook(classLoader);
        installMobileBinderHook(classLoader);
        installVisibilityHook();
        if (dualRowEnabled()) {
            installLegacySignalLevelHook(classLoader);
            installImageHooks();
            installNativeSignalTintHook(classLoader);
        }
    }

    /** Read the tint triple passed to the stock signal renderer, including shade icons. */
    private void installNativeSignalTintHook(ClassLoader classLoader) {
        List<Method> methods = SystemUiHooks.findDeclaredMethods(classLoader, MOBILE_BINDER_CLASSES,
                "access$setImageResWithTintLight", method -> {
                    Class<?>[] types = method.getParameterTypes();
                    return types.length >= 3 && ImageView.class.isAssignableFrom(types[0]);
                });
        if (methods.isEmpty()) {
            module.info("移动信号颜色：未找到原生信号着色入口，使用备用颜色来源");
            return;
        }
        for (Method method : methods) {
            hooks.interceptOnce("systemui.statusbar.mobile-signal.native-tint."
                    + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                Object result = chain.proceed();
                if (chain.getArg(0) instanceof ImageView) {
                    ImageView image = (ImageView) chain.getArg(0);
                    int id = image.getResources().getIdentifier("mobile_signal", "id", "com.android.systemui");
                    if (id != 0 && image.getId() == id) {
                        TintState state = parseTintTriple(chain.getArg(2));
                        if (state != null) {
                            nativeSignalTints.put(image, state);
                            image.post(this::refreshDualRowsAsync);
                        }
                    }
                }
                return result;
            });
        }
    }

    private void installMobileBinderHook(ClassLoader classLoader) {
        List<Method> targets = SystemUiHooks.findDeclaredMethods(classLoader, MOBILE_BINDER_CLASSES,
                "bind", method -> method.getParameterCount() >= 3
                        && ViewGroup.class.isAssignableFrom(method.getParameterTypes()[0]));
        if (targets.isEmpty()) {
            if (!constructBindHookInstalled) {
                reportUnsupported("未找到 MiuiMobileIconBinder.bind(ViewGroup, ...)");
            }
            return;
        }
        for (Method target : targets) {
            String hookId = "systemui.statusbar.mobile-signal.binder."
                    + Integer.toHexString(target.toGenericString().hashCode());
            hooks.interceptOnce(hookId, target, chain -> {
                Object result = chain.proceed();
                try {
                    Object[] arguments = chain.getArgs().toArray();
                    onMobileBound(arguments);
                    if (arguments.length > 0 && arguments[0] instanceof ViewGroup && result != null) {
                        registerTintFlow((ViewGroup) arguments[0], result);
                    }
                } catch (Throwable throwable) {
                    reportUnsupported("移动网络绑定参数不兼容: "
                            + throwable.getClass().getSimpleName());
                }
                return result;
            });
        }
    }

    private void installModernMobileConstructors(ClassLoader classLoader) {
        List<Method> bindMethods = SystemUiHooks.findDeclaredMethods(classLoader,
                MODERN_MOBILE_VIEW_CLASSES, "constructAndBind",
                method -> ViewGroup.class.isAssignableFrom(method.getReturnType()));
        for (Method method : bindMethods) {
            constructBindHookInstalled |= hooks.interceptOnce("systemui.statusbar.mobile-signal.construct-bind."
                    + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                Object result = chain.proceed();
                if (result instanceof ViewGroup) {
                    ViewGroup root = (ViewGroup) result;
                    root.post(() -> trackRootFromView(root));
                }
                return result;
            });
        }
        for (Method method : SystemUiHooks.findDeclaredMethods(classLoader,
                MODERN_MOBILE_VIEW_CLASSES, "setVisibleState", target -> target.getParameterCount() > 0)) {
            hooks.interceptOnce("systemui.statusbar.mobile-signal.visible-state."
                    + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof View) {
                    ((View) chain.getThisObject()).post(this::refreshDualRowsAsync);
                }
                return result;
            });
        }
        for (String name : new String[]{"onDarkChanged", "onLightDarkTintChanged", "onDarkChangedWithContrast"}) {
            for (Method method : SystemUiHooks.findDeclaredMethods(classLoader,
                    MODERN_MOBILE_VIEW_CLASSES, name, ignored -> true)) {
                hooks.interceptOnce("systemui.statusbar.mobile-signal.dark-state."
                        + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                    Object result = chain.proceed();
                    refreshDualRowsAsync();
                    return result;
                });
            }
        }
        List<Constructor<?>> constructors = SystemUiHooks.findDeclaredConstructors(classLoader,
                MODERN_MOBILE_VIEW_CLASSES);
        for (Constructor<?> constructor : constructors) {
            String hookId = "systemui.statusbar.mobile-signal.modern-view."
                    + Integer.toHexString(constructor.toGenericString().hashCode());
            hooks.interceptOnce(hookId, constructor, chain -> {
                Object result = chain.proceed();
                Object instance = chain.getThisObject();
                if (instance instanceof ViewGroup) {
                    ViewGroup root = (ViewGroup) instance;
                    root.post(() -> trackRootFromView(root));
                }
                return result;
            });
        }
    }

    /** ModernStatusBarMobileView inherits this callback from ModernStatusBarView. */
    private void installDarkColorHook(ClassLoader classLoader) {
        final Method inAreas;
        final Method getTint;
        try {
            Class<?> dispatcher = Class.forName(DARK_ICON_DISPATCHER, false, classLoader);
            inAreas = dispatcher.getMethod("isInAreas", Collection.class, View.class);
            getTint = dispatcher.getMethod("getTint", Collection.class, View.class, int.class);
        } catch (Throwable throwable) {
            module.info("移动信号颜色：系统暗色区域接口不可用，继续使用图标及状态栏颜色");
            return;
        }
        List<Method> methods = SystemUiHooks.findDeclaredMethods(classLoader,
                new String[]{MODERN_STATUS_BAR_VIEW}, "onDarkChanged", method -> {
                    Class<?>[] types = method.getParameterTypes();
                    return types.length == 6 && Collection.class.isAssignableFrom(types[0])
                            && types[1] == float.class && types[2] == int.class
                            && types[3] == int.class && types[4] == int.class
                            && types[5] == boolean.class;
                });
        for (Method method : methods) {
            hooks.interceptOnce("systemui.statusbar.mobile-signal.system-dark."
                    + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                Object result = chain.proceed();
                Object target = chain.getThisObject();
                if (!(target instanceof ViewGroup)) return result;
                ViewGroup view = (ViewGroup) target;
                View signal = findNamedView(view, "mobile_signal");
                if (!(signal instanceof ImageView)) return result;
                try {
                    Object areas = chain.getArg(0);
                    float intensity = (Float) chain.getArg(1);
                    int tint = (Integer) chain.getArg(2);
                    int lightColor = (Integer) chain.getArg(3);
                    int darkColor = (Integer) chain.getArg(4);
                    boolean useTint = (Boolean) chain.getArg(5);
                    int color = useTint ? (Integer) getTint.invoke(null, areas, signal, tint)
                            : (Boolean) inAreas.invoke(null, areas, signal) && intensity > 0f
                            ? darkColor : lightColor;
                    systemDarkColors.put(view, color);
                    refreshDualRowsAsync();
                } catch (Throwable throwable) {
                    reportRefreshFailure(throwable);
                }
                return result;
            });
        }
    }

    private void installVisibilityHook() {
        try {
            Method method = View.class.getMethod("setVisibility", int.class);
            visibilityHookInstalled = hooks.interceptOnce("systemui.statusbar.mobile-signal.visibility", method, chain -> {
                if (!(chain.getThisObject() instanceof View)
                        || Boolean.TRUE.equals(applyingVisibility.get())) return chain.proceed();
                View view = (View) chain.getThisObject();
                RootBinding binding = visibilityBindings.get(view);
                if (!(chain.getArg(0) instanceof Integer)) return chain.proceed();
                if (binding == null) {
                    boolean changed = watchedSignalViews.containsKey(view)
                            && view.getVisibility() != (Integer) chain.getArg(0);
                    Object result = chain.proceed();
                    if (changed) refreshDualRowsAsync();
                    return result;
                }
                int nextVisibility = (Integer) chain.getArg(0);
                boolean changed = binding.systemVisibility != nextVisibility;
                binding.systemVisibility = nextVisibility;
                Object result = binding.hideForWifi || binding.hideForDual
                        ? chain.proceed(new Object[]{View.GONE}) : chain.proceed();
                if (changed) refreshDualRowsAsync();
                return result;
            });
            if (!visibilityHookInstalled) reportUnsupported("无法安装移动信号可见性 Hook");
        } catch (Throwable throwable) {
            module.error("移动信号可见性挂接失败", throwable);
        }
    }

    private void installLegacySignalLevelHook(ClassLoader classLoader) {
        List<Method> targets = SystemUiHooks.findDeclaredMethods(classLoader,
                MOBILE_SIGNAL_CONTROLLER_CLASSES, "notifyListeners",
                method -> method.getParameterCount() == 0);
        for (Method target : targets) {
            String hookId = "systemui.statusbar.mobile-signal.legacy-level."
                    + target.getDeclaringClass().getName();
            hooks.interceptOnce(hookId, target, chain -> {
                Object result = chain.proceed();
                updateLegacySignalLevel(chain.getThisObject());
                return result;
            });
        }
    }

    private void installImageHooks() {
        try {
            Method setImageResource = ImageView.class.getMethod("setImageResource", int.class);
            hooks.interceptOnce("systemui.statusbar.mobile-signal.image-resource", setImageResource,
                    chain -> {
                        Object result = chain.proceed();
                        if (chain.getThisObject() instanceof ImageView
                                && chain.getArg(0) instanceof Integer) {
                            try {
                                onImageResourceChanged((ImageView) chain.getThisObject(),
                                        (Integer) chain.getArg(0));
                            } catch (Throwable throwable) {
                                reportRefreshFailure(throwable);
                            }
                        }
                        return result;
                    });
        } catch (Throwable throwable) {
            reportUnsupported("无法监听 ImageView.setImageResource");
        }
        try {
            Method setImageDrawable = ImageView.class.getMethod("setImageDrawable", Drawable.class);
            hooks.interceptOnce("systemui.statusbar.mobile-signal.image-drawable", setImageDrawable,
                    chain -> {
                        Object result = chain.proceed();
                        if (!Boolean.TRUE.equals(applyingCombinedDrawable.get())
                                && chain.getThisObject() instanceof ImageView) {
                            try {
                                onImageDrawableChanged((ImageView) chain.getThisObject(),
                                        (Drawable) chain.getArg(0));
                            } catch (Throwable throwable) {
                                reportRefreshFailure(throwable);
                            }
                        }
                        return result;
                    });
        } catch (Throwable throwable) {
            reportUnsupported("无法监听 ImageView.setImageDrawable");
        }
        try {
            Method setImageTintList = ImageView.class.getMethod("setImageTintList", ColorStateList.class);
            hooks.interceptOnce("systemui.statusbar.mobile-signal.image-tint-list", setImageTintList,
                    chain -> {
                        Object result = chain.proceed();
                        if (chain.getThisObject() instanceof ImageView
                                && subscriptionForSource((ImageView) chain.getThisObject()) != null) {
                            refreshDualRowsAsync();
                        }
                        return result;
                    });
        } catch (Throwable throwable) {
            reportUnsupported("无法监听移动信号图标颜色更新");
        }
        for (Method method : ImageView.class.getMethods()) {
            if (!"setColorFilter".equals(method.getName()) || method.getParameterCount() == 0) continue;
            hooks.interceptOnce("systemui.statusbar.mobile-signal.color-filter."
                    + Integer.toHexString(method.toGenericString().hashCode()), method, chain -> {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof ImageView
                        && subscriptionForSource((ImageView) chain.getThisObject()) != null) {
                    refreshDualRowsAsync();
                }
                return result;
            });
        }
    }

    private void registerTintFlow(ViewGroup root, Object binding) {
        Class<?> current = binding.getClass();
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                try {
                    field.setAccessible(true);
                    Object value = field.get(binding);
                    if (value == null || !value.getClass().getSimpleName().contains("StateFlow")) continue;
                    TintState initial = readTintState(value);
                    if (initial == null) continue;
                    synchronized (tintFlowRoots) {
                        Set<ViewGroup> roots = tintFlowRoots.computeIfAbsent(value,
                                ignored -> Collections.newSetFromMap(new WeakHashMap<>()));
                        roots.add(root);
                    }
                    tintStates.put(root, initial);
                    applyTintStateToSurface(root, initial);
                    hookTintFlowUpdates(value.getClass());
                    refreshDualRowsAsync();
                    return;
                } catch (Throwable ignored) {
                    // A binding can contain inaccessible implementation fields; inspect the rest.
                }
            }
            current = current.getSuperclass();
        }
    }

    private void hookTintFlowUpdates(Class<?> flowClass) {
        Class<?> current = flowClass;
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                String name = method.getName();
                if (!("setValue".equals(name) || "updateState".equals(name)
                        || "compareAndSet".equals(name)) || method.getParameterCount() < 1) continue;
                String id = "systemui.statusbar.mobile-signal.tint-flow."
                        + Integer.toHexString(method.toGenericString().hashCode());
                hooks.interceptOnce(id, method, chain -> {
                    Object result = chain.proceed();
                    updateTintFlow(chain.getThisObject());
                    return result;
                });
            }
            current = current.getSuperclass();
        }
    }

    private void updateTintFlow(Object flow) {
        TintState state = readTintState(flow);
        if (state == null) return;
        Set<ViewGroup> roots;
        synchronized (tintFlowRoots) {
            Set<ViewGroup> registered = tintFlowRoots.get(flow);
            roots = registered == null ? Collections.emptySet() : new java.util.HashSet<>(registered);
        }
        for (ViewGroup root : roots) {
            if (root != null) {
                tintStates.put(root, state);
                applyTintStateToSurface(root, state);
            }
        }
        if (!roots.isEmpty()) refreshDualRowsAsync();
    }

    private void applyTintStateToSurface(ViewGroup source, TintState state) {
        for (RootBinding binding : rootSnapshot()) {
            ViewGroup root = binding.root.get();
            if (root != null && isSameSurface(source, root)) tintStates.put(root, state);
        }
    }

    private TintState findTintStateForSurface(View root) {
        synchronized (tintStates) {
            for (Map.Entry<ViewGroup, TintState> entry : tintStates.entrySet()) {
                if (entry.getKey() != null && isSameSurface(root, entry.getKey())) return entry.getValue();
            }
        }
        return null;
    }

    private static TintState readTintState(Object flow) {
        try {
            Object triple = flow.getClass().getMethod("getValue").invoke(flow);
            return parseTintTriple(triple);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static TintState parseTintTriple(Object triple) {
        try {
            if (triple == null || !triple.getClass().getSimpleName().contains("Triple")) return null;
            Class<?> type = triple.getClass();
            Object useTint = type.getMethod("getFirst").invoke(triple);
            Object light = type.getMethod("getSecond").invoke(triple);
            Object color = type.getMethod("getThird").invoke(triple);
            if (!(useTint instanceof Boolean) || !(light instanceof Boolean)
                    || (color != null && !(color instanceof Number))) return null;
            return new TintState((Boolean) useTint, (Boolean) light,
                    color instanceof Number ? ((Number) color).intValue() : 0);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void onMobileBound(Object[] arguments) {
        if (arguments.length == 0 || !(arguments[0] instanceof ViewGroup)) {
            return;
        }
        ViewGroup root = (ViewGroup) arguments[0];
        int subId = resolveSubId(root, arguments);
        if (subId == INVALID_SUBSCRIPTION_ID) {
            reportUnsupported("无法读取移动网络订阅 ID");
            return;
        }
        root.post(() -> trackRootSafely(subId, root));
    }

    private void trackRootFromView(ViewGroup root) {
        int subId = firstValidSubId(getIntField(root, "subId"),
                getIntField(root, "subscriptionId"), getIntField(root, "mSubId"),
                invokeIntMethod(root, "getSubId"), invokeIntMethod(root, "getSubscriptionId"));
        if (subId != INVALID_SUBSCRIPTION_ID) {
            trackRootSafely(subId, root);
        }
    }

    private void trackRootSafely(int subId, ViewGroup root) {
        try {
            trackRoot(subId, root);
        } catch (Throwable throwable) {
            reportRefreshFailure(throwable);
        }
    }

    private int resolveSubId(ViewGroup root, Object[] arguments) {
        int direct = firstValidSubId(getIntField(root, "subId"),
                getIntField(root, "subscriptionId"), getIntField(root, "mSubId"));
        if (direct != INVALID_SUBSCRIPTION_ID) {
            return direct;
        }
        for (Object argument : arguments) {
            if (argument == null || argument instanceof View) {
                continue;
            }
            int candidate = firstValidSubId(getIntField(argument, "subId"),
                    getIntField(argument, "subscriptionId"), getIntField(argument, "mSubId"),
                    invokeIntMethod(argument, "getSubscriptionId"));
            if (candidate != INVALID_SUBSCRIPTION_ID) {
                return candidate;
            }
            Object interactor = getFieldValue(argument, "iconInteractor");
            candidate = firstValidSubId(getIntField(interactor, "subId"),
                    getIntField(interactor, "subscriptionId"),
                    invokeIntMethod(interactor, "getSubscriptionId"));
            if (candidate != INVALID_SUBSCRIPTION_ID) {
                return candidate;
            }
            Object common = getFieldValue(argument, "commonImpl");
            candidate = firstValidSubId(invokeIntMethod(common, "getSubscriptionId"));
            if (candidate != INVALID_SUBSCRIPTION_ID) return candidate;
        }
        return INVALID_SUBSCRIPTION_ID;
    }

    private static int firstValidSubId(Integer... candidates) {
        for (Integer candidate : candidates) {
            if (candidate != null && candidate >= 0) {
                return candidate;
            }
        }
        return INVALID_SUBSCRIPTION_ID;
    }

    private void trackRoot(int subId, ViewGroup root) {
        Context context = root.getContext();
        if (context != null && systemUiContext == null) {
            systemUiContext = context.getApplicationContext();
            if (systemUiContext == null) systemUiContext = context;
        }
        TintState existingTint = findTintStateForSurface(root);
        if (existingTint != null) tintStates.put(root, existingTint);
        if (hideOnWifiEnabled()) registerNetworkCallback();
        synchronized (boundRoots) {
            for (int i = boundRoots.size() - 1; i >= 0; i--) {
                RootBinding old = boundRoots.get(i);
                if (old.root.get() != root) continue;
                if (old.subId == subId) {
                    if (old.mobileType == null || old.mobileType.get() != findNamedView(root, "mobile_type")) {
                        applyMobileTypeScale(root, old);
                    }
                    refreshDualRowsAsync();
                    return;
                }
                old.hideForWifi = false;
                old.hideForDual = false;
                applyRootVisibility(old, root);
                if (old.attachListener != null) root.removeOnAttachStateChangeListener(old.attachListener);
                visibilityBindings.remove(root);
                boundRoots.remove(i);
                List<DualRowBinding> stale;
                synchronized (dualRows) {
                    stale = new ArrayList<>(dualRows.values());
                }
                for (DualRowBinding row : stale) {
                    if (row.primaryRoot == root || row.secondaryRoot == root) restoreDualRow(row);
                }
            }
            RootBinding binding = new RootBinding(subId, root);
            boundRoots.add(binding);
            visibilityBindings.put(root, binding);
            applyMobileTypeScale(root, binding);
            binding.attachListener = new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {
                    refreshDualRowsAsync();
                }
                @Override public void onViewDetachedFromWindow(View view) {
                    refreshDualRowsAsync();
                }
            };
            root.addOnAttachStateChangeListener(binding.attachListener);
            View signal = findNamedView(root, "mobile_signal");
            if (dualRowEnabled() && signal instanceof ImageView) {
                ImageView image = (ImageView) signal;
                sourceSubscriptions.put(image, subId);
                watchedSignalViews.put(image, Boolean.TRUE);
                for (String name : new String[]{"mobile_group", "mobile_signal_container"}) {
                    View child = findNamedView(root, name);
                    if (child != null) watchedSignalViews.put(child, Boolean.TRUE);
                }
                refreshInitialSignalLevel(image, subId);
            }
        }
        refreshDualRowsAsync();
    }

    // These calls run inside SystemUI, which owns the network/phone permissions.
    @SuppressLint("MissingPermission")
    private void registerNetworkCallback() {
        if (networkCallbackRegistered || systemUiContext == null) return;
        try {
            ConnectivityManager manager = systemUiContext.getSystemService(ConnectivityManager.class);
            if (manager == null) return;
            manager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) { updateWifiState(); }
                @Override public void onLost(Network network) { updateWifiState(); }
                @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    updateWifiState();
                }
            });
            networkCallbackRegistered = true;
            updateWifiState();
        } catch (Throwable throwable) {
            module.error("移动信号 Wi-Fi 状态监听失败", throwable);
        }
    }

    @SuppressLint("MissingPermission")
    private void updateWifiState() {
        try {
            ConnectivityManager manager = systemUiContext.getSystemService(ConnectivityManager.class);
            Network network = manager == null ? null : manager.getActiveNetwork();
            NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
            wifiConnected = capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            refreshDualRowsAsync();
        } catch (Throwable throwable) {
            module.error("读取移动信号 Wi-Fi 状态失败", throwable);
        }
    }

    private void updateLegacySignalLevel(Object controller) {
        try {
            Object subscription = getFieldValue(controller, "mSubscriptionInfo");
            Integer subId = invokeIntMethod(subscription, "getSubscriptionId");
            Object state = getFieldValue(controller, "mCurrentState");
            if (subId == null || state == null) {
                return;
            }
            Object strength = getFieldValue(state, "signalStrength");
            Integer level = invokeIntMethod(strength, "getMiuiLevel");
            if (level == null) {
                level = getIntField(state, "level");
            }
            if (level != null) {
                boolean connected = Boolean.TRUE.equals(getBooleanField(state, "connected"));
                signalLevels.put(subId, connected ? normalizeSignalLevel(level) : 0);
                refreshDualRowsAsync();
            }
        } catch (Throwable ignored) {
            // 新管线通常不会经过旧控制器，信号资源监听仍会提供等级。
        }
    }

    private void onImageResourceChanged(ImageView source, int resourceId) {
        Integer subId = subscriptionForSource(source);
        if (subId == null) {
            return;
        }
        Integer level = levelFromResource(source, resourceId);
        if (level != null) {
            signalLevels.put(subId, level);
        }
        rememberStockDrawable(source, source.getDrawable());
        restoreCombinedDrawable(source);
        refreshDualRowsAsync();
    }

    private void onImageDrawableChanged(ImageView source, Drawable drawable) {
        Integer subId = subscriptionForSource(source);
        if (subId == null) {
            return;
        }
        rememberStockDrawable(source, drawable);
        if (drawable != null && !(drawable instanceof DualSignalDrawable)) {
            int level = drawable.getLevel();
            // Static drawable resources typically report zero regardless of signal.
            if (level > 0 && level <= 5) {
                signalLevels.put(subId, normalizeSignalLevel(level));
            }
        }
        restoreCombinedDrawable(source);
        refreshDualRowsAsync();
    }

    /** Avoid exposing the stock image for a frame while its asynchronous refresh is pending. */
    private void restoreCombinedDrawable(ImageView source) {
        DualRowBinding binding = dualRows.get(source);
        if (binding == null || source.getDrawable() == binding.drawable) return;
        applyingCombinedDrawable.set(Boolean.TRUE);
        try {
            source.setImageDrawable(binding.drawable);
        } finally {
            applyingCombinedDrawable.remove();
        }
    }

    private Integer subscriptionForSource(ImageView source) {
        synchronized (sourceSubscriptions) {
            return sourceSubscriptions.get(source);
        }
    }

    private void rememberStockDrawable(ImageView source, Drawable drawable) {
        synchronized (dualRows) {
            DualRowBinding binding = dualRows.get(source);
            if (binding != null && drawable != null && drawable != binding.drawable) {
                binding.primaryStockDrawable = drawable;
            }
        }
    }

    private static Integer levelFromResource(ImageView source, int resourceId) {
        if (resourceId == 0) {
            return 0;
        }
        String entryName;
        try {
            entryName = source.getResources().getResourceEntryName(resourceId);
        } catch (Throwable ignored) {
            return null;
        }
        String name = entryName == null ? "" : entryName.toLowerCase(Locale.ROOT);
        if (!name.contains("signal") && !name.contains("mobile") && !name.contains("cell")) {
            return null;
        }
        if (name.contains("null") || name.contains("no_service") || name.contains("disconnected")) {
            return 0;
        }
        Matcher suffix = LEVEL_SUFFIX.matcher(name);
        if (suffix.find()) {
            return normalizeSignalLevel(Integer.parseInt(suffix.group(1)));
        }
        Matcher tokens = LEVEL_TOKEN.matcher(name);
        int level = -1;
        while (tokens.find()) {
            level = Integer.parseInt(tokens.group(1));
        }
        return level < 0 ? null : normalizeSignalLevel(level);
    }

    private void refreshDualRowsAsync() {
        mainHandler.removeCallbacks(refreshRunnable);
        mainHandler.post(refreshRunnable);
    }

    private void refreshDualRowsSafely() {
        try {
            refreshDualRows();
        } catch (Throwable throwable) {
            reportRefreshFailure(throwable);
        }
    }

    private void reportRefreshFailure(Throwable throwable) {
        if (!refreshFailureReported) {
            refreshFailureReported = true;
            module.error("移动信号刷新失败", throwable);
        }
    }

    private void refreshDualRows() {
        if (!visibilityHookInstalled) return;
        List<RootBinding> roots = rootSnapshot();
        List<DualRowBinding> existing;
        synchronized (dualRows) {
            existing = new ArrayList<>(dualRows.values());
        }
        for (DualRowBinding binding : existing) {
            if (!dualRowEnabled() || !isSameSurface(binding.primaryRoot, binding.secondaryRoot)) {
                restoreDualRow(binding);
            }
        }
        for (RootBinding binding : roots) {
            binding.hideForDual = false;
            binding.hideForWifi = hideOnWifiEnabled() && wifiConnected;
        }
        roots.sort(Comparator.comparingInt(binding -> subscriptionOrder(binding.subId)));
        if (dualRowEnabled() && !isSingleSim()) {
            Set<View> paired = Collections.newSetFromMap(new IdentityHashMap<>());
            for (RootBinding primary : roots) {
                ViewGroup primaryRoot = primary.root.get();
                if (primaryRoot == null || !primaryRoot.isAttachedToWindow()
                        || paired.contains(primaryRoot)) continue;
                for (RootBinding secondary : roots) {
                    ViewGroup secondaryRoot = secondary.root.get();
                    if (secondaryRoot == null || !secondaryRoot.isAttachedToWindow()
                            || paired.contains(secondaryRoot)
                            || secondary.subId == primary.subId
                            || subscriptionOrder(secondary.subId) <= subscriptionOrder(primary.subId)
                            || !isSameSurface(primaryRoot, secondaryRoot)) continue;
                    boolean primaryVisible = isSystemVisible(primaryRoot, primary);
                    boolean secondaryVisible = isSystemVisible(secondaryRoot, secondary);
                    if (!primaryVisible && !secondaryVisible) {
                        restoreRowsFor(primaryRoot, secondaryRoot);
                        break;
                    }
                    boolean useSecondary = !primaryVisible;
                    RootBinding host = useSecondary ? secondary : primary;
                    RootBinding hidden = useSecondary ? primary : secondary;
                    ViewGroup hostRoot = useSecondary ? secondaryRoot : primaryRoot;
                    ViewGroup hiddenRoot = useSecondary ? primaryRoot : secondaryRoot;
                    if (attachDualRow(host.subId, hostRoot, hidden.subId, hiddenRoot)) {
                        hidden.hideForDual = true;
                        paired.add(primaryRoot);
                        paired.add(secondaryRoot);
                        reportObserved(PreferenceStore.KEY_STATUS_BAR_MOBILE_DUAL_ROW_ENABLED,
                                "双排移动网络图标已渲染");
                        break;
                    }
                }
            }
        } else {
            restoreAllDualRows();
        }
        for (RootBinding binding : roots) {
            ViewGroup root = binding.root.get();
            if (root != null && root.isAttachedToWindow()) {
                applyRootVisibility(binding, root);
                if (hideOnWifiEnabled()) {
                    reportObserved(PreferenceStore.KEY_STATUS_BAR_MOBILE_SIGNAL_MODE,
                            "移动信号 Wi-Fi 显示逻辑已应用");
                }
            }
        }
    }

    private void applyRootVisibility(RootBinding binding, View root) {
        int target = binding.hideForWifi || binding.hideForDual ? View.GONE : binding.systemVisibility;
        if (root.getVisibility() == target) return;
        applyingVisibility.set(Boolean.TRUE);
        try {
            root.setVisibility(target);
        } finally {
            applyingVisibility.remove();
        }
    }

    private static boolean isSystemVisible(ViewGroup root, RootBinding binding) {
        if (binding.systemVisibility != View.VISIBLE) return false;
        View signal = findNamedView(root, "mobile_signal");
        if (signal == null) return false;
        View current = signal;
        while (current != root) {
            if (current.getVisibility() != View.VISIBLE) return false;
            ViewParent parent = current.getParent();
            if (!(parent instanceof View)) return false;
            current = (View) parent;
        }
        return true;
    }

    private boolean hideOnWifiEnabled() {
        return "1".equals(RemotePreferenceReader.getString(module,
                PreferenceStore.KEY_STATUS_BAR_MOBILE_SIGNAL_MODE, "0"));
    }

    private int subscriptionOrder(int subId) {
        int slot = slotIndex(subId);
        return slot == SubscriptionManager.INVALID_SIM_SLOT_INDEX ? Integer.MAX_VALUE / 2 + subId
                : slot;
    }

    private static boolean isSameSurface(View first, View second) {
        View firstContainer = iconContainer(first);
        View secondContainer = iconContainer(second);
        if (firstContainer != null && secondContainer != null) return firstContainer == secondContainer;
        return first.getRootView() == second.getRootView();
    }

    private static View iconContainer(View view) {
        ViewParent parent = view.getParent();
        while (parent instanceof View) {
            View current = (View) parent;
            String name = current.getClass().getSimpleName();
            if (name.contains("StatusIconContainer") || name.contains("StatusBarIconContainer")) return current;
            parent = current.getParent();
        }
        return null;
    }

    private void applyMobileTypeScale(ViewGroup root, RootBinding binding) {
        if (!dualRowEnabled()) return;
        View type = findNamedView(root, "mobile_type");
        if (type == null) return;
        binding.mobileType = new WeakReference<>(type);
        binding.originalTypeScaleX = type.getScaleX();
        binding.originalTypeScaleY = type.getScaleY();
        type.setScaleX(0.86f);
        type.setScaleY(0.86f);
    }

    private void restoreRowsFor(View first, View second) {
        List<DualRowBinding> bindings;
        synchronized (dualRows) {
            bindings = new ArrayList<>(dualRows.values());
        }
        for (DualRowBinding binding : bindings) {
            if ((binding.primaryRoot == first && binding.secondaryRoot == second)
                    || (binding.primaryRoot == second && binding.secondaryRoot == first)) {
                restoreDualRow(binding);
            }
        }
    }

    private boolean attachDualRow(int primarySubId, ViewGroup primaryRoot, int secondarySubId,
            ViewGroup secondaryRoot) {
        View primaryView = findNamedView(primaryRoot, "mobile_signal");
        View secondaryView = findNamedView(secondaryRoot, "mobile_signal");
        if (!(primaryView instanceof ImageView) || !(secondaryView instanceof ImageView)) {
            reportUnsupported("未找到 mobile_signal 图标视图");
            return false;
        }
        ImageView primarySignal = (ImageView) primaryView;
        ImageView secondarySignal = (ImageView) secondaryView;
        DualRowBinding reversed;
        synchronized (dualRows) {
            reversed = dualRows.get(secondarySignal);
        }
        if (reversed != null && reversed.secondarySignal == primarySignal) restoreDualRow(reversed);
        DualRowBinding existing;
        synchronized (dualRows) {
            existing = dualRows.get(primarySignal);
        }
        if (existing != null) {
            if (existing.secondarySignal == secondarySignal) {
                syncDualRow(existing);
                return true;
            }
            restoreDualRow(existing);
        }

        DualRowBinding binding = new DualRowBinding(primarySubId, secondarySubId, primaryRoot, secondaryRoot,
                primarySignal, secondarySignal, new DualSignalDrawable(primarySignal),
                primarySignal.getDrawable(),
                subscriptionOrder(primarySubId) > subscriptionOrder(secondarySubId),
                isControlCenter(primarySignal));
        synchronized (dualRows) {
            dualRows.put(primarySignal, binding);
        }
        synchronized (sourceSubscriptions) {
            sourceSubscriptions.put(primarySignal, primarySubId);
            sourceSubscriptions.put(secondarySignal, secondarySubId);
        }
        refreshInitialSignalLevel(primarySignal, primarySubId);
        refreshInitialSignalLevel(secondarySignal, secondarySubId);
        binding.listener = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                try {
                    if (!primarySignal.isAttachedToWindow()) {
                        restoreDualRow(binding);
                        return true;
                    }
                    syncDualRow(binding);
                } catch (Throwable throwable) {
                    reportRefreshFailure(throwable);
                }
                return true;
            }
        };
        primarySignal.getViewTreeObserver().addOnPreDrawListener(binding.listener);
        syncDualRow(binding);
        return true;
    }

    private void syncDualRow(DualRowBinding binding) {
        int primaryLevel = signalLevel(binding.primarySubId, binding.primarySignal);
        int secondaryLevel = signalLevel(binding.secondarySubId, binding.secondarySignal);
        boolean reversed = binding.reversed;
        // Control center has its own icon group and date, separate from the status bar clock.
        boolean controlCenter = binding.controlCenter;
        Integer clockColor = referenceTextColor(binding);
        if (clockColor == null && controlCenter) clockColor = networkSpeedColor(binding.primarySignal);
        if (clockColor == null) clockColor = systemColor(binding.primarySignal);
        if (clockColor == null) clockColor = nativeSignalColor(binding.primarySignal);
        if (clockColor == null && !controlCenter) clockColor = networkSpeedColor(binding.primarySignal);
        binding.drawable.update(reversed ? secondaryLevel : primaryLevel,
                reversed ? primaryLevel : secondaryLevel,
                clockColor != null ? clockColor : resolveTint(binding), clockColor != null);
        applyingCombinedDrawable.set(Boolean.TRUE);
        try {
            if (binding.primarySignal.getDrawable() != binding.drawable) {
                binding.primarySignal.setImageDrawable(binding.drawable);
            }
        } finally {
            applyingCombinedDrawable.remove();
        }
    }

    private int signalLevel(int subId, ImageView source) {
        Integer level = signalLevels.get(subId);
        if (level != null) {
            return level;
        }
        Drawable drawable = source.getDrawable();
        return drawable == null ? 0 : normalizeSignalLevel(drawable.getLevel());
    }

    private void refreshInitialSignalLevel(ImageView source, int subId) {
        Integer resourceId = getIntField(source, "mResource");
        Integer resourceLevel = resourceId == null ? null : levelFromResource(source, resourceId);
        if (resourceLevel != null) {
            signalLevels.putIfAbsent(subId, resourceLevel);
            return;
        }
        Drawable drawable = source.getDrawable();
        if (drawable != null && drawable.getLevel() > 0) {
            signalLevels.putIfAbsent(subId, normalizeSignalLevel(drawable.getLevel()));
        }
    }

    private void restoreAllDualRows() {
        List<DualRowBinding> bindings;
        synchronized (dualRows) {
            bindings = new ArrayList<>(dualRows.values());
        }
        for (DualRowBinding binding : bindings) {
            restoreDualRow(binding);
        }
    }

    private void restoreDualRow(DualRowBinding binding) {
        synchronized (dualRows) {
            dualRows.remove(binding.primarySignal);
        }
        ViewTreeObserver observer = binding.primarySignal.getViewTreeObserver();
        if (observer.isAlive() && binding.listener != null) observer.removeOnPreDrawListener(binding.listener);
        RootBinding secondary = visibilityBindings.get(binding.secondaryRoot);
        if (secondary != null) {
            secondary.hideForDual = false;
            applyRootVisibility(secondary, binding.secondaryRoot);
        }
        if (binding.primarySignal.getDrawable() == binding.drawable) {
            applyingCombinedDrawable.set(Boolean.TRUE);
            try {
                binding.primarySignal.setImageDrawable(binding.primaryStockDrawable);
            } finally {
                applyingCombinedDrawable.remove();
            }
        }
    }

    private List<RootBinding> rootSnapshot() {
        List<RootBinding> result = new ArrayList<>();
        synchronized (boundRoots) {
            for (int index = boundRoots.size() - 1; index >= 0; index--) {
                RootBinding binding = boundRoots.get(index);
                if (binding.root.get() == null) {
                    boundRoots.remove(index);
                } else {
                    result.add(binding);
                }
            }
        }
        return result;
    }

    private boolean dualRowEnabled() {
        return RemotePreferenceReader.isEnabled(module,
                PreferenceStore.KEY_STATUS_BAR_MOBILE_DUAL_ROW_ENABLED);
    }

    @SuppressLint("MissingPermission")
    private boolean isSingleSim() {
        try {
            SubscriptionManager manager = systemUiContext == null ? null
                    : systemUiContext.getSystemService(SubscriptionManager.class);
            int count = manager == null ? 0 : manager.getActiveSubscriptionInfoCount();
            if (count > 0) return count <= 1;
        } catch (Throwable ignored) {
            // Fall back to the attached views if subscription information is unavailable.
        }
        Set<Integer> subIds = ConcurrentHashMap.newKeySet();
        for (RootBinding binding : rootSnapshot()) {
            View root = binding.root.get();
            if (root != null && root.isAttachedToWindow()) subIds.add(binding.subId);
        }
        return subIds.size() <= 1;
    }

    private static int slotIndex(int subId) {
        try {
            return SubscriptionManager.getSlotIndex(subId);
        } catch (Throwable ignored) {
            return SubscriptionManager.INVALID_SIM_SLOT_INDEX;
        }
    }

    private static View findNamedView(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    private static int resolveTint(ImageView source) {
        ColorStateList tint = source.getImageTintList();
        if (tint != null) return tint.getColorForState(source.getDrawableState(), tint.getDefaultColor());
        ColorFilter filter = source.getColorFilter();
        if (filter instanceof BlendModeColorFilter) return ((BlendModeColorFilter) filter).getColor();
        Integer filteredColor = getIntField(filter, "mColor");
        if (filteredColor != null) return filteredColor;
        View clock = findNamedView(source.getRootView(), "clock");
        return clock instanceof TextView ? ((TextView) clock).getCurrentTextColor() : Color.WHITE;
    }

    /** The battery/temperature indicator uses this same live status-bar clock color. */
    private static Integer referenceTextColor(DualRowBinding binding) {
        TextView text = binding.colorReference == null ? null : binding.colorReference.get();
        if (text == null || !text.isAttachedToWindow()) {
            View root = binding.primarySignal.getRootView();
            View found = root == null ? null : findNamedView(root,
                    binding.controlCenter ? "normal_control_center_date_view" : "clock");
            text = found instanceof TextView ? (TextView) found : null;
            binding.colorReference = text == null ? null : new WeakReference<>(text);
        }
        return text != null && (!binding.controlCenter || text.isShown())
                ? text.getCurrentTextColor() : null;
    }

    private static boolean isControlCenter(View view) {
        View current = view;
        while (current != null) {
            if (current.getClass().getName().toLowerCase(java.util.Locale.ROOT)
                    .contains("controlcenter")) {
                return true;
            }
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private static Integer networkSpeedColor(View view) {
        View container = iconContainer(view);
        return container == null ? null : findNetworkSpeedColor(container);
    }

    private static Integer findNetworkSpeedColor(View view) {
        if (view.getClass().getSimpleName().contains("NetworkSpeedView")) {
            Object number = getFieldValue(view, "mNetworkSpeedNumberText");
            if (number instanceof TextView && ((TextView) number).isShown()) {
                return ((TextView) number).getCurrentTextColor();
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                Integer color = findNetworkSpeedColor(group.getChildAt(i));
                if (color != null) return color;
            }
        }
        return null;
    }

    private Integer systemColor(View view) {
        View current = view;
        while (current != null) {
            Integer color = systemDarkColors.get(current);
            if (color != null) return color;
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    private Integer nativeSignalColor(ImageView view) {
        TintState state = nativeSignalTints.get(view);
        if (state == null) return null;
        if (state.useTint && Color.alpha(state.color) != 0) return state.color;
        return state.isLight ? Color.WHITE : Color.rgb(32, 32, 32);
    }

    private int resolveTint(DualRowBinding binding) {
        TintState tint = tintStates.get(binding.primaryRoot);
        if (tint == null) tint = tintStates.get(binding.secondaryRoot);
        if (tint != null) {
            if (tint.useTint && tint.color != 0) return tint.color;
            return tint.isLight ? Color.WHITE : Color.rgb(32, 32, 32);
        }
        return resolveTint(binding.primarySignal);
    }

    private void reportObserved(String featureKey, String detail) {
        if (observedFeatures.add(featureKey)) {
            module.info("功能命中: " + featureKey + "；" + detail);
        }
    }

    private void reportUnsupported(String detail) {
        if (!unsupportedReported) {
            unsupportedReported = true;
            module.info("移动网络图标不支持：" + detail);
        }
    }

    private static Object getFieldValue(Object target, String name) {
        Field field = findField(target, name);
        if (field == null) {
            return null;
        }
        try {
            field.setAccessible(true);
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Integer getIntField(Object target, String name) {
        Object value = getFieldValue(target, name);
        return value instanceof Integer ? (Integer) value : null;
    }

    private static Boolean getBooleanField(Object target, String name) {
        Object value = getFieldValue(target, name);
        return value instanceof Boolean ? (Boolean) value : null;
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

    private static Integer invokeIntMethod(Object target, String name) {
        if (target == null) {
            return null;
        }
        try {
            Method method = target.getClass().getMethod(name);
            Object value = method.invoke(target);
            return value instanceof Integer ? (Integer) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int normalizeSignalLevel(int level) {
        return level <= 0 ? 0 : Math.min(4, level);
    }

    private static final class RootBinding {
        final int subId;
        final WeakReference<ViewGroup> root;
        volatile int systemVisibility;
        volatile boolean hideForWifi;
        volatile boolean hideForDual;
        View.OnAttachStateChangeListener attachListener;
        WeakReference<View> mobileType;
        float originalTypeScaleX = 1f;
        float originalTypeScaleY = 1f;

        RootBinding(int subId, ViewGroup root) {
            this.subId = subId;
            this.root = new WeakReference<>(root);
            this.systemVisibility = root.getVisibility();
        }
    }

    private static final class TintState {
        final boolean useTint;
        final boolean isLight;
        final int color;

        TintState(boolean useTint, boolean isLight, int color) {
            this.useTint = useTint;
            this.isLight = isLight;
            this.color = color;
        }
    }

    private static final class DualRowBinding {
        final int primarySubId;
        final int secondarySubId;
        final ViewGroup primaryRoot;
        final ViewGroup secondaryRoot;
        final ImageView primarySignal;
        final ImageView secondarySignal;
        final DualSignalDrawable drawable;
        final boolean reversed;
        final boolean controlCenter;
        WeakReference<TextView> colorReference;
        Drawable primaryStockDrawable;
        ViewTreeObserver.OnPreDrawListener listener;

        DualRowBinding(int primarySubId, int secondarySubId, ViewGroup primaryRoot, ViewGroup secondaryRoot,
                ImageView primarySignal, ImageView secondarySignal,
                DualSignalDrawable drawable, Drawable primaryStockDrawable,
                boolean reversed, boolean controlCenter) {
            this.primarySubId = primarySubId;
            this.secondarySubId = secondarySubId;
            this.primaryRoot = primaryRoot;
            this.secondaryRoot = secondaryRoot;
            this.primarySignal = primarySignal;
            this.secondarySignal = secondarySignal;
            this.drawable = drawable;
            this.primaryStockDrawable = primaryStockDrawable;
            this.reversed = reversed;
            this.controlCenter = controlCenter;
        }
    }

    /** 主卡使用阶梯柱，副卡使用短点，尺寸固定在一个原生信号图标区域内。 */
    private static final class DualSignalDrawable extends Drawable {
        private static final int BAR_COUNT = 4;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int intrinsicWidth;
        private final int intrinsicHeight;
        private int upperLevel;
        private int lowerLevel;
        private int tint = Color.WHITE;
        private int alpha = 255;
        private ColorFilter colorFilter;
        private boolean useClockColor;

        DualSignalDrawable(ImageView source) {
            Drawable sourceDrawable = source.getDrawable();
            int fallback = Math.max(1, Math.round(18 * source.getResources()
                    .getDisplayMetrics().density));
            intrinsicWidth = sourceDrawable != null && sourceDrawable.getIntrinsicWidth() > 0
                    ? sourceDrawable.getIntrinsicWidth()
                    : (source.getMeasuredWidth() > 0 ? source.getMeasuredWidth() : fallback);
            intrinsicHeight = sourceDrawable != null && sourceDrawable.getIntrinsicHeight() > 0
                    ? sourceDrawable.getIntrinsicHeight()
                    : (source.getMeasuredHeight() > 0 ? source.getMeasuredHeight() : fallback);
        }

        void update(int upper, int lower, int color, boolean clockColor) {
            upper = normalizeSignalLevel(upper);
            lower = normalizeSignalLevel(lower);
            if (upperLevel == upper && lowerLevel == lower && tint == color
                    && useClockColor == clockColor) {
                return;
            }
            upperLevel = upper;
            lowerLevel = lower;
            tint = color;
            useClockColor = clockColor;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) {
                return;
            }
            float scaleX = bounds.width() / 60f;
            float scaleY = bounds.height() / 56f;
            for (int index = 0; index < BAR_COUNT; index++) {
                float left = bounds.left + (6f + index * 15f) * scaleX;
                float right = left + 8f * scaleX;
                drawSegment(canvas, left, bounds.top + (23f - index * 4f) * scaleY, right,
                        bounds.top + 33f * scaleY, index < upperLevel, scaleX, scaleY);
                drawSegment(canvas, left, bounds.top + 37f * scaleY, right,
                        bounds.top + 45f * scaleY, index < lowerLevel, scaleX, scaleY);
            }
        }

        private void drawSegment(Canvas canvas, float left, float top, float right, float bottom,
                boolean active, float scaleX, float scaleY) {
            paint.setColor(Color.rgb(Color.red(tint), Color.green(tint), Color.blue(tint)));
            paint.setAlpha(Math.round(alpha * (active ? 0.90f : 0.36f)
                    * (Color.alpha(tint) / 255f)));
            // ImageView may reapply the stock icon's stale filter after setImageDrawable.
            // A live clock color already contains the final status-bar color.
            paint.setColorFilter(useClockColor ? null : colorFilter);
            float radius = Math.max(0.5f, Math.min(3f * scaleX, 3f * scaleY));
            canvas.drawRoundRect(new RectF(left, top, right, bottom), radius, radius, paint);
        }

        @Override public void setAlpha(int value) { alpha = value; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { colorFilter = filter; invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return intrinsicWidth; }
        @Override public int getIntrinsicHeight() { return intrinsicHeight; }
    }
}
