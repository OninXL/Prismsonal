package com.oninxl.prismsonal.hook;

import com.oninxl.prismsonal.ModuleEntry;

/**
 * SystemUI 美化功能入口。
 *
 * 可扩展点：状态栏图标、时钟、通知面板、锁屏布局、媒体卡片。
 * Android 17 与 ROM 更新经常改动 SystemUI 私有类名，先用 JADX/apktool 核验后再添加实际 Hook。
 */
public final class SystemUiHooks {
    private final ModuleEntry module;

    public SystemUiHooks(ModuleEntry module) {
        this.module = module;
    }

    public void prepare(ClassLoader classLoader) {
        module.info("SystemUI 已进入作用域，当前仅注册美化功能扩展点");

        // 后续示例：
        // Class<?> target = Class.forName("已核验的 SystemUI 私有类名", false, classLoader);
        // Method method = target.getDeclaredMethod("已核验的方法名", 参数类型...);
        // new HookTemplate(module).interceptOnce("systemui.feature", method, chain -> {
        //     return chain.proceed(chain.getArgs());
        // });
        // 注意：不要依据其他机型的类名直接启用，否则 SystemUI 可能循环崩溃。
    }
}
