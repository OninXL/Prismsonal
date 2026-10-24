package com.oninxl.prismsonal.hook;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.telephony.SubscriptionManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;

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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
            new IdentityHashMap<>());
    private final ThreadLocal<Boolean> applyingCombinedDrawable = new ThreadLocal<>();

    private volatile Context systemUiContext;
    private volatile boolean unsupportedReported;

    MobileSignalController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        // 开关关闭时也安装观察点，启用后下一次 SystemUI 刷新即可生效。
        installMobileBinderHook(classLoader);
        installModernMobileConstructors(classLoader);
        installLegacySignalLevelHook(classLoader);
        installImageHooks();
    }

    private void installMobileBinderHook(ClassLoader classLoader) {
        List<Method> targets = SystemUiHooks.findDeclaredMethods(classLoader, MOBILE_BINDER_CLASSES,
                "bind", method -> method.getParameterCount() >= 3
                        && ViewGroup.class.isAssignableFrom(method.getParameterTypes()[0]));
        if (targets.isEmpty()) {
            reportUnsupported("未找到 MiuiMobileIconBinder.bind(ViewGroup, ...)");
            return;
        }
        for (Method target : targets) {
            String hookId = "systemui.statusbar.mobile-signal.binder."
                    + Integer.toHexString(target.toGenericString().hashCode());
            hooks.interceptOnce(hookId, target, chain -> {
                Object result = chain.proceed();
                try {
                    onMobileBound(chain.getArgs().toArray());
                } catch (Throwable throwable) {
                    reportUnsupported("移动网络绑定参数不兼容: "
                            + throwable.getClass().getSimpleName());
                }
                return result;
            });
        }
    }

    private void installModernMobileConstructors(ClassLoader classLoader) {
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
                            onImageResourceChanged((ImageView) chain.getThisObject(),
                                    (Integer) chain.getArg(0));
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
                            onImageDrawableChanged((ImageView) chain.getThisObject(),
                                    (Drawable) chain.getArg(0));
                        }
                        return result;
                    });
        } catch (Throwable throwable) {
            reportUnsupported("无法监听 ImageView.setImageDrawable");
        }
    }

    private void onMobileBound(Object[] arguments) {
        if (arguments.length == 0 || !(arguments[0] instanceof ViewGroup)) {
            return;
        }
        ViewGroup root = (ViewGroup) arguments[0];
        Context context = root.getContext();
        if (context != null) {
            systemUiContext = context.getApplicationContext();
            if (systemUiContext == null) {
                systemUiContext = context;
            }
        }
        int subId = resolveSubId(root, arguments);
        if (subId == INVALID_SUBSCRIPTION_ID) {
            reportUnsupported("无法读取移动网络订阅 ID");
            return;
        }
        trackRoot(subId, root);
    }

    private void trackRootFromView(ViewGroup root) {
        int subId = firstValidSubId(getIntField(root, "subId"),
                getIntField(root, "subscriptionId"), getIntField(root, "mSubId"));
        if (subId != INVALID_SUBSCRIPTION_ID) {
            trackRoot(subId, root);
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
            if (level >= 0 && level <= 5) {
                signalLevels.put(subId, normalizeSignalLevel(level));
            }
        }
        refreshDualRowsAsync();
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
        String name = entryName == null ? "" : entryName.toLowerCase();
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
        for (RootBinding binding : rootSnapshot()) {
            ViewGroup root = binding.root.get();
            if (root != null) {
                root.post(this::refreshDualRows);
                return;
            }
        }
    }

    private void refreshDualRows() {
        if (!dualRowEnabled() || isSingleSim()) {
            restoreAllDualRows();
            return;
        }
        List<RootBinding> roots = rootSnapshot();
        roots.sort(Comparator.comparingInt(binding -> subscriptionOrder(binding.subId)));
        int primarySubId = primarySubscriptionId(roots);
        for (RootBinding primary : roots) {
            ViewGroup primaryRoot = primary.root.get();
            if (primaryRoot == null || primary.subId != primarySubId) {
                continue;
            }
            for (RootBinding secondary : roots) {
                ViewGroup secondaryRoot = secondary.root.get();
                if (secondaryRoot == null || secondary.subId == primary.subId
                        || subscriptionOrder(secondary.subId) <= subscriptionOrder(primary.subId)
                        || !isSameSurface(primaryRoot, secondaryRoot)) {
                    continue;
                }
                if (attachDualRow(primary.subId, primaryRoot, secondary.subId, secondaryRoot)) {
                    reportObserved(PreferenceStore.KEY_STATUS_BAR_MOBILE_DUAL_ROW_ENABLED,
                            "双排移动网络图标已渲染");
                    return;
                }
            }
        }
    }

    private int primarySubscriptionId(List<RootBinding> roots) {
        for (RootBinding binding : roots) {
            if (slotIndex(binding.subId) == 0) {
                return binding.subId;
            }
        }
        return roots.isEmpty() ? INVALID_SUBSCRIPTION_ID : roots.get(0).subId;
    }

    private int subscriptionOrder(int subId) {
        int slot = slotIndex(subId);
        return slot == SubscriptionManager.INVALID_SIM_SLOT_INDEX ? Integer.MAX_VALUE / 2 + subId
                : slot;
    }

    private static boolean isSameSurface(View first, View second) {
        return first.getRootView() == second.getRootView();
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

        DualRowBinding binding = new DualRowBinding(primarySubId, secondarySubId, secondaryRoot,
                primarySignal, secondarySignal, new DualSignalDrawable(primarySignal),
                primarySignal.getDrawable());
        synchronized (dualRows) {
            dualRows.put(primarySignal, binding);
        }
        synchronized (sourceSubscriptions) {
            sourceSubscriptions.put(primarySignal, primarySubId);
            sourceSubscriptions.put(secondarySignal, secondarySubId);
        }
        refreshInitialSignalLevel(primarySignal, primarySubId);
        refreshInitialSignalLevel(secondarySignal, secondarySubId);
        primarySignal.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (!primarySignal.isAttachedToWindow() || !dualRowEnabled()) {
                    ViewTreeObserver observer = primarySignal.getViewTreeObserver();
                    if (observer.isAlive()) {
                        observer.removeOnPreDrawListener(this);
                    }
                    restoreDualRow(binding);
                    return true;
                }
                syncDualRow(binding);
                return true;
            }
        });
        syncDualRow(binding);
        return true;
    }

    private void syncDualRow(DualRowBinding binding) {
        if (!dualRowEnabled()) {
            restoreDualRow(binding);
            return;
        }
        binding.secondaryRoot.setVisibility(View.GONE);
        binding.drawable.update(signalLevel(binding.primarySubId, binding.primarySignal),
                signalLevel(binding.secondarySubId, binding.secondarySignal),
                resolveTint(binding.primarySignal));
        applyingCombinedDrawable.set(Boolean.TRUE);
        try {
            binding.primarySignal.setImageDrawable(binding.drawable);
            binding.primarySignal.setVisibility(View.VISIBLE);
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
            signalLevels.put(subId, resourceLevel);
            return;
        }
        Drawable drawable = source.getDrawable();
        if (drawable != null) {
            signalLevels.put(subId, normalizeSignalLevel(drawable.getLevel()));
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
        synchronized (sourceSubscriptions) {
            sourceSubscriptions.remove(binding.primarySignal);
            sourceSubscriptions.remove(binding.secondarySignal);
        }
        binding.secondaryRoot.setVisibility(View.VISIBLE);
        if (binding.primaryStockDrawable != null) {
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

    private boolean isSingleSim() {
        Set<Integer> subIds = ConcurrentHashMap.newKeySet();
        for (RootBinding binding : rootSnapshot()) {
            subIds.add(binding.subId);
        }
        if (subIds.size() > 1) {
            return false;
        }
        try {
            SubscriptionManager manager = systemUiContext == null ? null
                    : systemUiContext.getSystemService(SubscriptionManager.class);
            return manager == null || manager.getActiveSubscriptionInfoCount() <= 1;
        } catch (Throwable ignored) {
            return true;
        }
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
        return tint == null ? Color.WHITE
                : tint.getColorForState(source.getDrawableState(), tint.getDefaultColor());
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

        RootBinding(int subId, ViewGroup root) {
            this.subId = subId;
            this.root = new WeakReference<>(root);
        }
    }

    private static final class DualRowBinding {
        final int primarySubId;
        final int secondarySubId;
        final ViewGroup secondaryRoot;
        final ImageView primarySignal;
        final ImageView secondarySignal;
        final DualSignalDrawable drawable;
        Drawable primaryStockDrawable;

        DualRowBinding(int primarySubId, int secondarySubId, ViewGroup secondaryRoot,
                ImageView primarySignal, ImageView secondarySignal,
                DualSignalDrawable drawable, Drawable primaryStockDrawable) {
            this.primarySubId = primarySubId;
            this.secondarySubId = secondarySubId;
            this.secondaryRoot = secondaryRoot;
            this.primarySignal = primarySignal;
            this.secondarySignal = secondarySignal;
            this.drawable = drawable;
            this.primaryStockDrawable = primaryStockDrawable;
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

        void update(int upper, int lower, int color) {
            upper = normalizeSignalLevel(upper);
            lower = normalizeSignalLevel(lower);
            if (upperLevel == upper && lowerLevel == lower && tint == color) {
                return;
            }
            upperLevel = upper;
            lowerLevel = lower;
            tint = color;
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
            paint.setColorFilter(colorFilter);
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
