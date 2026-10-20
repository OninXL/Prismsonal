package com.oninxl.prismsonal.hook;

import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;

import com.oninxl.prismsonal.ModuleEntry;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceReader;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Android 17 导航栏根/框架视图的尺寸调整，不使用已移除的旧 Xposed 资源替换 API。 */
final class NavigationBarSizeController {
    private static final String[] NAVIGATION_BAR_FRAME_CLASSES = {
            "com.android.systemui.navigationbar.NavigationBarFrame"
    };
    private static final String[] NAVIGATION_BAR_VIEW_CLASSES = {
            "com.android.systemui.navigationbar.NavigationBarView"
    };

    private final ModuleEntry module;
    private final HookTemplate hooks;
    private final Set<String> observedFeatures;
    private final Map<View, Integer> originalHeights = Collections.synchronizedMap(new IdentityHashMap<>());

    NavigationBarSizeController(ModuleEntry module, HookTemplate hooks, Set<String> observedFeatures) {
        this.module = module;
        this.hooks = hooks;
        this.observedFeatures = observedFeatures;
    }

    void install(ClassLoader classLoader) {
        if (!RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_NAVIGATION_CUSTOM_ENABLED)) {
            return;
        }
        boolean installed = installForClasses(classLoader, NAVIGATION_BAR_FRAME_CLASSES, true);
        installed |= installForClasses(classLoader, NAVIGATION_BAR_VIEW_CLASSES, false);
        if (!installed) {
            module.info("自定义导航栏不支持：未找到 Android 17 导航栏根视图挂接点");
        }
    }

    private boolean installForClasses(ClassLoader classLoader, String[] classNames, boolean frame) {
        List<Method> methods = new ArrayList<>();
        methods.addAll(SystemUiHooks.findDeclaredMethods(classLoader, classNames,
                "onAttachedToWindow", method -> method.getParameterCount() == 0));
        methods.addAll(SystemUiHooks.findDeclaredMethods(classLoader, classNames,
                "onFinishInflate", method -> method.getParameterCount() == 0));
        for (Method method : methods) {
            String hookId = "systemui.navigation.size." + method.getDeclaringClass().getName()
                    + "." + method.getName();
            hooks.interceptOnce(hookId, method, chain -> {
                Object result = chain.proceed();
                Object candidate = chain.getThisObject();
                if (candidate instanceof View) {
                    ((View) candidate).post(() -> applySize((View) candidate, frame));
                }
                return result;
            });
        }
        return !methods.isEmpty();
    }

    private void applySize(View view, boolean frame) {
        if (!RemotePreferenceReader.isEnabled(module, PreferenceStore.KEY_NAVIGATION_CUSTOM_ENABLED)) {
            return;
        }
        ViewGroup.LayoutParams layoutParams = view.getLayoutParams();
        int measuredHeight = view.getHeight();
        if (layoutParams == null || measuredHeight <= 0) {
            return;
        }
        int baseline = originalHeights.computeIfAbsent(view, ignored -> measuredHeight);
        boolean landscape = view.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        String key;
        if (frame) {
            key = landscape ? "navigation_custom_frame_height_landscape"
                    : "navigation_custom_frame_height_portrait";
        } else {
            key = landscape ? "navigation_custom_height_landscape"
                    : "navigation_custom_height_portrait";
        }
        int percentage = Math.max(0, Math.min(200, RemotePreferenceReader.getInt(module, key, 100)));
        int targetHeight = Math.round(baseline * percentage / 100f);
        if (layoutParams.height == targetHeight) {
            return;
        }
        layoutParams.height = targetHeight;
        view.setLayoutParams(layoutParams);
        view.requestLayout();
        if (observedFeatures.add(PreferenceStore.KEY_NAVIGATION_CUSTOM_ENABLED)) {
            module.info("功能命中: " + PreferenceStore.KEY_NAVIGATION_CUSTOM_ENABLED
                    + "；导航栏" + (frame ? "框架" : "内容") + "高度已调整为 " + percentage + "%");
        }
    }
}
