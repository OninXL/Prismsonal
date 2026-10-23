package com.oninxl.prismsonal.hook;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Android 17 的移动信号显示控制。
 *
 * <p>HyperOS 4 的 {@code MiuiMobileIconBinder} 已直接消费 ViewModel 的 {@code isVisible}
 * StateFlow。这里在已确认的 binder 返回后替换该单一 Flow，不 Hook Kotlin collect 链或
 * 网络控制器内部状态，签名变化时会安全放弃，不会阻塞 SystemUI 的原始绑定流程。</p>
 */
final class MobileSignalController {
    private static final String[] MOBILE_BINDER_CLASSES = {
            "com.android.systemui.statusbar.pipeline.mobile.ui.binder.MiuiMobileIconBinder"
    };
    private static final String[] MODERN_MOBILE_VIEW_CLASSES = {
            "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView"
    };
    private static final String BINDER_METHOD = "bind";
    private static final String DUAL_ROW_TAG = "prismsonal.mobile.dual-row";
    private static final String DEFAULT_DATA_CHANGED =
            "android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED";
    private static final String SIM_STATE_CHANGED = "android.intent.action.SIM_STATE_CHANGED";

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;
    private final Set<Object> replacedViewModels = Collections.newSetFromMap(
            new ConcurrentHashMap<>());
    private final Map<Integer, FlowState> visibilityFlows = new ConcurrentHashMap<>();
    private final List<RootBinding> boundRoots = Collections.synchronizedList(new ArrayList<>());
    private final Map<View, DualRowBinding> dualRows = Collections.synchronizedMap(
            new IdentityHashMap<>());

    private volatile Context systemUiContext;
    private volatile boolean callbacksRegistered;
    private volatile boolean unsupportedReported;

    MobileSignalController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (signalMode() == 0 && !dualRowEnabled()) {
            return;
        }
        List<Method> targets = SystemUiHooks.findDeclaredMethods(classLoader, MOBILE_BINDER_CLASSES,
                BINDER_METHOD, method -> method.getParameterCount() >= 3
                        && ViewGroup.class.isAssignableFrom(method.getParameterTypes()[0]));
        if (targets.isEmpty()) {
            reportUnsupported("未找到 MiuiMobileIconBinder.bind(ViewGroup, ..., ViewModel)");
            return;
        }
        for (Method target : targets) {
            String hookId = "systemui.statusbar.mobile-signal.binder."
                    + target.getDeclaringClass().getName() + "."
                    + Integer.toHexString(target.toGenericString().hashCode());
            hooks.interceptOnce(hookId, target, chain -> {
                Object result = chain.proceed();
                try {
                    onBinderBound(chain.getArgs().toArray());
                } catch (Throwable throwable) {
                    // 只记录一次并继续原始 SystemUI 流程，防止某个 ROM 的字段变动导致重启循环。
                    reportUnsupported("绑定参数不兼容: " + throwable.getClass().getSimpleName());
                }
                return result;
            });
        }
        if (dualRowEnabled()) {
            installModernMobileViewHook(classLoader);
        }
    }

    private void installModernMobileViewHook(ClassLoader classLoader) {
        List<Method> targets = SystemUiHooks.findDeclaredMethods(classLoader,
                MODERN_MOBILE_VIEW_CLASSES, "constructAndBind",
                method -> ViewGroup.class.isAssignableFrom(method.getReturnType()));
        if (targets.isEmpty()) {
            reportUnsupported("未找到 ModernStatusBarMobileView.constructAndBind");
            return;
        }
        for (Method target : targets) {
            String hookId = "systemui.statusbar.mobile-signal.view."
                    + target.getDeclaringClass().getName() + "."
                    + Integer.toHexString(target.toGenericString().hashCode());
            hooks.interceptOnce(hookId, target, chain -> {
                Object result = chain.proceed();
                if (result instanceof ViewGroup) {
                    ViewGroup root = (ViewGroup) result;
                    Integer subId = getIntField(root, "subId");
                    if (subId != null && subId >= 0) {
                        trackRoot(subId, root);
                    }
                }
                return result;
            });
        }
    }

    private void onBinderBound(Object[] arguments) {
        if (signalMode() == 0 && !dualRowEnabled()) {
            return;
        }
        if (arguments.length < 3 || !(arguments[0] instanceof ViewGroup) || arguments[2] == null) {
            return;
        }
        ViewGroup root = (ViewGroup) arguments[0];
        Object viewModel = arguments[2];
        int subId = resolveSubId(viewModel, arguments);
        if (subId < 0) {
            reportUnsupported("无法从移动网络 ViewModel 读取订阅 ID");
            return;
        }

        Context context = root.getContext();
        Context applicationContext = context == null ? null : context.getApplicationContext();
        systemUiContext = applicationContext == null ? context : applicationContext;

        FlowState state = visibilityFlows.get(subId);
        if (!replacedViewModels.contains(viewModel)) {
            FlowState replacement = createVisibilityFlow(viewModel);
            if (replacement == null || !replaceVisibilityFlow(viewModel, replacement.readonlyFlow)) {
                reportUnsupported("isVisible StateFlow 签名不兼容");
                return;
            }
            replacedViewModels.add(viewModel);
            visibilityFlows.put(subId, replacement);
            state = replacement;
        }
        if (state == null) {
            return;
        }
        refreshVisibility(subId, state);
        registerCallbacks(systemUiContext);
    }

    private int resolveSubId(Object viewModel, Object[] arguments) {
        Integer direct = getIntField(viewModel, "subId");
        if (direct != null) {
            return direct;
        }
        Object interactor = getFieldValue(viewModel, "iconInteractor");
        Integer fromInteractor = getIntField(interactor, "subId");
        if (fromInteractor != null) {
            return fromInteractor;
        }
        if (arguments.length > 1) {
            Object commonImpl = getFieldValue(arguments[1], "commonImpl");
            Integer fromCommon = invokeIntMethod(commonImpl, "getSubscriptionId");
            if (fromCommon != null) {
                return fromCommon;
            }
        }
        return -1;
    }

    private FlowState createVisibilityFlow(Object viewModel) {
        try {
            ClassLoader loader = viewModel.getClass().getClassLoader();
            Object currentFlow = getFieldValue(viewModel, "isVisible");
            Object currentValue = getFlowValue(currentFlow);
            boolean usesPair = currentValue != null
                    && "kotlin.Pair".equals(currentValue.getClass().getName());
            Object initialValue = usesPair ? createPair(loader, false) : Boolean.FALSE;
            if (initialValue == null) {
                return null;
            }

            Class<?> stateFlowKt = Class.forName("kotlinx.coroutines.flow.StateFlowKt", false, loader);
            Method mutableFactory = findStaticMethod(stateFlowKt, "MutableStateFlow", 1);
            if (mutableFactory == null) {
                return null;
            }
            mutableFactory.setAccessible(true);
            Object mutable = mutableFactory.invoke(null, initialValue);
            if (mutable == null) {
                return null;
            }

            Class<?> readonlyClass = Class.forName("kotlinx.coroutines.flow.ReadonlyStateFlow", false, loader);
            Constructor<?> readonlyConstructor = findCompatibleConstructor(readonlyClass, mutable);
            if (readonlyConstructor == null) {
                return null;
            }
            readonlyConstructor.setAccessible(true);
            Object readonly = readonlyConstructor.newInstance(mutable);
            Method setValue = findMethod(mutable.getClass(), "setValue", 1);
            if (readonly == null || setValue == null) {
                return null;
            }
            setValue.setAccessible(true);
            return new FlowState(mutable, readonly, setValue, usesPair, loader);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean replaceVisibilityFlow(Object viewModel, Object replacement) {
        Field field = findField(viewModel, "isVisible");
        if (field == null || field.getType().isPrimitive()
                || !field.getType().isAssignableFrom(replacement.getClass())) {
            return false;
        }
        try {
            field.setAccessible(true);
            field.set(viewModel, replacement);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // 代码仅在 SystemUI 注入进程执行，该进程具备网络与电话状态权限；模块 APK 不请求它们。
    @SuppressLint("MissingPermission")
    private void registerCallbacks(Context context) {
        if (context == null || callbacksRegistered) {
            return;
        }
        synchronized (this) {
            if (callbacksRegistered) {
                return;
            }
            try {
                IntentFilter filter = new IntentFilter();
                filter.addAction(DEFAULT_DATA_CHANGED);
                filter.addAction(SIM_STATE_CHANGED);
                filter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
                BroadcastReceiver receiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context receiverContext, Intent intent) {
                        refreshAllVisibility();
                    }
                };
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } catch (Throwable ignored) {
                // 初始 bind 和网络回调仍可完成显示；广播在部分 ROM 受限时不是必须路径。
            }
            try {
                ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
                if (manager != null) {
                    manager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                        @Override
                        public void onAvailable(Network network) {
                            refreshAllVisibility();
                        }

                        @Override
                        public void onLost(Network network) {
                            refreshAllVisibility();
                        }

                        @Override
                        public void onCapabilitiesChanged(Network network,
                                NetworkCapabilities capabilities) {
                            refreshAllVisibility();
                        }
                    });
                }
            } catch (Throwable ignored) {
                // 网络回调不可用时仍会在下次 binder 调用和系统重启后更新。
            }
            callbacksRegistered = true;
        }
    }

    private void refreshAllVisibility() {
        for (Map.Entry<Integer, FlowState> entry : visibilityFlows.entrySet()) {
            refreshVisibility(entry.getKey(), entry.getValue());
        }
        refreshDualRowsAsync();
    }

    private void refreshVisibility(int subId, FlowState state) {
        boolean visible = shouldShowSignal(subId);
        if (!state.setVisible(visible)) {
            reportUnsupported("无法更新移动信号可见性 Flow");
            return;
        }
        int mode = signalMode();
        if (mode != 0) {
            reportObserved(PreferenceStore.KEY_STATUS_BAR_MOBILE_SIGNAL_MODE,
                    "移动信号显示逻辑已应用");
        } else if (dualRowEnabled()) {
            reportObserved(PreferenceStore.KEY_STATUS_BAR_MOBILE_DUAL_ROW_ENABLED,
                    "双排移动网络图标已应用");
        }
    }

    private boolean shouldShowSignal(int subId) {
        int mode = signalMode();
        if (mode == 0 && !dualRowEnabled()) {
            return true;
        }
        if (isAirplaneMode()) {
            return false;
        }
        switch (mode) {
            case 1:
                return !isWifiConnected();
            case 2:
                return subId == defaultDataSubId() && isMobileDataConnected();
            case 3:
                return subId == defaultDataSubId();
            default:
                return isSingleSim() || slotIndex(subId) == 0;
        }
    }

    private int signalMode() {
        String value = RemotePreferenceReader.getString(module,
                PreferenceStore.KEY_STATUS_BAR_MOBILE_SIGNAL_MODE, "0");
        try {
            int mode = Integer.parseInt(value);
            return mode >= 0 && mode <= 3 ? mode : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private boolean dualRowEnabled() {
        return signalMode() == 0 && RemotePreferenceReader.isEnabled(module,
                PreferenceStore.KEY_STATUS_BAR_MOBILE_DUAL_ROW_ENABLED);
    }

    private boolean isAirplaneMode() {
        Context context = systemUiContext;
        try {
            return context != null && Settings.Global.getInt(context.getContentResolver(),
                    Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isWifiConnected() {
        NetworkCapabilities capabilities = activeNetworkCapabilities();
        return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    private boolean isMobileDataConnected() {
        NetworkCapabilities capabilities = activeNetworkCapabilities();
        return capabilities != null && capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_CELLULAR);
    }

    @SuppressLint("MissingPermission")
    private NetworkCapabilities activeNetworkCapabilities() {
        Context context = systemUiContext;
        if (context == null) {
            return null;
        }
        try {
            ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
            Network network = manager == null ? null : manager.getActiveNetwork();
            return network == null || manager == null ? null : manager.getNetworkCapabilities(network);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int defaultDataSubId() {
        try {
            return SubscriptionManager.getDefaultDataSubscriptionId();
        } catch (Throwable ignored) {
            return SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        }
    }

    private int slotIndex(int subId) {
        try {
            return SubscriptionManager.getSlotIndex(subId);
        } catch (Throwable ignored) {
            return SubscriptionManager.INVALID_SIM_SLOT_INDEX;
        }
    }

    @SuppressLint("MissingPermission")
    private boolean isSingleSim() {
        Context context = systemUiContext;
        try {
            SubscriptionManager manager = context == null ? null
                    : context.getSystemService(SubscriptionManager.class);
            return manager != null && manager.getActiveSubscriptionInfoCount() <= 1;
        } catch (Throwable ignored) {
            return visibilityFlows.size() <= 1;
        }
    }

    private void trackRoot(int subId, ViewGroup root) {
        synchronized (boundRoots) {
            for (RootBinding binding : boundRoots) {
                if (binding.subId == subId && binding.root.get() == root) {
                    refreshDualRowsAsync();
                    return;
                }
            }
            boundRoots.add(new RootBinding(subId, root));
        }
        refreshDualRowsAsync();
    }

    private void refreshDualRowsAsync() {
        Context context = systemUiContext;
        if (context == null) {
            return;
        }
        List<RootBinding> roots = rootSnapshot();
        if (roots.isEmpty()) {
            return;
        }
        for (RootBinding binding : roots) {
            ViewGroup root = binding.root.get();
            if (root != null) {
                root.post(this::refreshDualRows);
                return;
            }
        }
    }

    private void refreshDualRows() {
        if (!dualRowEnabled() || isSingleSim()) {
            return;
        }
        List<RootBinding> roots = rootSnapshot();
        roots.sort(Comparator.comparingInt(binding -> {
            int slot = slotIndex(binding.subId);
            return slot == SubscriptionManager.INVALID_SIM_SLOT_INDEX ? Integer.MAX_VALUE : slot;
        }));
        for (RootBinding primary : roots) {
            if (slotIndex(primary.subId) != 0) {
                continue;
            }
            ViewGroup primaryRoot = primary.root.get();
            if (primaryRoot == null) {
                continue;
            }
            for (RootBinding secondary : roots) {
                if (secondary.subId == primary.subId || slotIndex(secondary.subId) <= 0) {
                    continue;
                }
                ViewGroup secondaryRoot = secondary.root.get();
                if (secondaryRoot != null && primaryRoot.getParent() == secondaryRoot.getParent()
                        && attachDualRow(primaryRoot, secondaryRoot)) {
                    reportObserved(PreferenceStore.KEY_STATUS_BAR_MOBILE_DUAL_ROW_ENABLED,
                            "双排移动网络图标已渲染");
                    break;
                }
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

    private boolean attachDualRow(ViewGroup primaryRoot, ViewGroup secondaryRoot) {
        View primaryContainer = findNamedView(primaryRoot, "mobile_signal_container");
        View primarySignal = findNamedView(primaryRoot, "mobile_signal");
        View secondarySignal = findNamedView(secondaryRoot, "mobile_signal");
        if (!(primaryContainer instanceof ViewGroup) || !(primarySignal instanceof ImageView)
                || !(secondarySignal instanceof ImageView)) {
            reportUnsupported("未找到 mobile_signal_container 或 mobile_signal 视图");
            return false;
        }
        ViewGroup container = (ViewGroup) primaryContainer;
        View existing = container.findViewWithTag(DUAL_ROW_TAG);
        if (existing != null) {
            return dualRows.containsKey(existing);
        }

        ImageView firstSource = (ImageView) primarySignal;
        ImageView secondSource = (ImageView) secondarySignal;
        LinearLayout dualContainer = new LinearLayout(container.getContext());
        dualContainer.setTag(DUAL_ROW_TAG);
        dualContainer.setOrientation(LinearLayout.VERTICAL);
        dualContainer.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        dualContainer.setClipChildren(false);
        dualContainer.setClipToPadding(false);
        dualContainer.setLayoutParams(copyLayoutParams(firstSource.getLayoutParams()));

        ImageView firstCopy = createSignalCopy(container.getContext(), firstSource);
        ImageView secondCopy = createSignalCopy(container.getContext(), secondSource);
        dualContainer.addView(firstCopy);
        dualContainer.addView(secondCopy);
        try {
            int index = Math.min(container.getChildCount(), container.indexOfChild(firstSource) + 1);
            container.addView(dualContainer, index);
        } catch (Throwable throwable) {
            reportUnsupported("无法插入双排信号容器");
            return false;
        }

        DualRowBinding binding = new DualRowBinding(firstSource, secondSource, firstCopy, secondCopy);
        dualRows.put(dualContainer, binding);
        dualContainer.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (!dualContainer.isAttachedToWindow() || !dualRowEnabled()) {
                    if (dualContainer.getViewTreeObserver().isAlive()) {
                        dualContainer.getViewTreeObserver().removeOnPreDrawListener(this);
                    }
                    dualRows.remove(dualContainer);
                    return true;
                }
                syncDualRow(binding, dualContainer);
                return true;
            }
        });
        syncDualRow(binding, dualContainer);
        return true;
    }

    private void syncDualRow(DualRowBinding binding, LinearLayout container) {
        binding.firstSource.setVisibility(View.INVISIBLE);
        syncSignalImage(binding.firstSource, binding.firstCopy, true, binding);
        syncSignalImage(binding.secondSource, binding.secondCopy, false, binding);
        int sourceHeight = Math.max(binding.firstSource.getHeight(), binding.secondSource.getHeight());
        int rowHeight = sourceHeight > 0 ? Math.max(1, sourceHeight / 2)
                : Math.max(1, Math.round(10 * container.getResources().getDisplayMetrics().density));
        ensureRowHeight(binding.firstCopy, rowHeight);
        ensureRowHeight(binding.secondCopy, rowHeight);
    }

    private void syncSignalImage(ImageView source, ImageView target, boolean first,
            DualRowBinding binding) {
        Drawable sourceDrawable = source.getDrawable();
        Drawable lastDrawable = first ? binding.firstDrawable : binding.secondDrawable;
        if (sourceDrawable != lastDrawable) {
            target.setImageDrawable(copyDrawable(sourceDrawable, target));
            if (first) {
                binding.firstDrawable = sourceDrawable;
            } else {
                binding.secondDrawable = sourceDrawable;
            }
        }
        ColorStateList tint = source.getImageTintList();
        target.setImageTintList(tint);
        target.setImageLevel(sourceDrawable == null ? 0 : sourceDrawable.getLevel());
        target.setImageAlpha(source.getImageAlpha());
        target.setVisibility(sourceDrawable == null ? View.INVISIBLE : View.VISIBLE);
    }

    private static Drawable copyDrawable(Drawable source, ImageView target) {
        if (source == null) {
            return null;
        }
        Drawable.ConstantState state = source.getConstantState();
        if (state == null) {
            return source;
        }
        try {
            return state.newDrawable(target.getResources()).mutate();
        } catch (Throwable ignored) {
            return source;
        }
    }

    private static void ensureRowHeight(ImageView imageView, int height) {
        ViewGroup.LayoutParams params = imageView.getLayoutParams();
        if (params == null || params.height == height) {
            return;
        }
        params.height = height;
        imageView.setLayoutParams(params);
    }

    private static ImageView createSignalCopy(Context context, ImageView source) {
        ImageView copy = new ImageView(context);
        copy.setAdjustViewBounds(true);
        copy.setScaleType(source.getScaleType());
        copy.setContentDescription(source.getContentDescription());
        copy.setImageTintList(source.getImageTintList());
        copy.setImageDrawable(copyDrawable(source.getDrawable(), copy));
        Drawable sourceDrawable = source.getDrawable();
        copy.setImageLevel(sourceDrawable == null ? 0 : sourceDrawable.getLevel());
        copy.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return copy;
    }

    private static View findNamedView(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    private static ViewGroup.LayoutParams copyLayoutParams(ViewGroup.LayoutParams original) {
        if (original == null) {
            return new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        for (Constructor<?> constructor : original.getClass().getConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length == 1 && parameters[0].isAssignableFrom(original.getClass())) {
                try {
                    Object copy = constructor.newInstance(original);
                    if (copy instanceof ViewGroup.LayoutParams) {
                        return (ViewGroup.LayoutParams) copy;
                    }
                } catch (Throwable ignored) {
                    // 继续使用下一个兼容构造器。
                }
            }
        }
        return new ViewGroup.LayoutParams(original);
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

    private static Object getFlowValue(Object flow) {
        if (flow == null) {
            return null;
        }
        try {
            Method method = flow.getClass().getMethod("getValue");
            return method.invoke(flow);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method findStaticMethod(Class<?> owner, String name, int parameterCount) {
        for (Method method : owner.getDeclaredMethods()) {
            if (name.equals(method.getName()) && method.getParameterCount() == parameterCount
                    && Modifier.isStatic(method.getModifiers())) {
                return method;
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> owner, String name, int parameterCount) {
        Class<?> current = owner;
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (name.equals(method.getName()) && method.getParameterCount() == parameterCount) {
                    return method;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static Constructor<?> findCompatibleConstructor(Class<?> owner, Object argument) {
        for (Constructor<?> constructor : owner.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length == 1 && parameters[0].isAssignableFrom(argument.getClass())) {
                return constructor;
            }
        }
        return null;
    }

    private static Object createPair(ClassLoader loader, boolean value) {
        try {
            Class<?> pair = Class.forName("kotlin.Pair", false, loader);
            return pair.getConstructor(Object.class, Object.class).newInstance(value, value);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final class FlowState {
        final Object mutableFlow;
        final Object readonlyFlow;
        final Method setValue;
        final boolean usesPair;
        final ClassLoader classLoader;

        FlowState(Object mutableFlow, Object readonlyFlow, Method setValue, boolean usesPair,
                ClassLoader classLoader) {
            this.mutableFlow = mutableFlow;
            this.readonlyFlow = readonlyFlow;
            this.setValue = setValue;
            this.usesPair = usesPair;
            this.classLoader = classLoader;
        }

        boolean setVisible(boolean visible) {
            try {
                Object value = usesPair ? createPair(classLoader, visible) : visible;
                if (value == null) {
                    return false;
                }
                setValue.invoke(mutableFlow, value);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    private static final class RootBinding {
        final int subId;
        final WeakReference<ViewGroup> root;

        RootBinding(int subId, ViewGroup root) {
            this.subId = subId;
            this.root = new WeakReference<>(root);
        }
    }

    private static final class DualRowBinding {
        final ImageView firstSource;
        final ImageView secondSource;
        final ImageView firstCopy;
        final ImageView secondCopy;
        Drawable firstDrawable;
        Drawable secondDrawable;

        DualRowBinding(ImageView firstSource, ImageView secondSource, ImageView firstCopy,
                ImageView secondCopy) {
            this.firstSource = firstSource;
            this.secondSource = secondSource;
            this.firstCopy = firstCopy;
            this.secondCopy = secondCopy;
        }
    }
}
