package com.oninxl.prismsonal.hook;

import java.lang.reflect.Executable;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.oninxl.prismsonal.ModuleEntry;
import io.github.libxposed.api.XposedInterface;

/**
 * API 102 的最小 Hook 封装。
 *
 * 使用方式：先反射得到已确认的 Method/Constructor，再调用 interceptOnce。
 * Hooker 中如不改变行为，应调用 chain.proceed(...)；不要吞掉原方法调用。
 */
public final class HookTemplate {
    private static final Set<String> INSTALLED_IDS = ConcurrentHashMap.newKeySet();

    private final ModuleEntry module;

    public HookTemplate(ModuleEntry module) {
        this.module = module;
    }

    public boolean interceptOnce(
            String hookId,
            Executable executable,
            XposedInterface.Hooker hooker
    ) {
        if (!INSTALLED_IDS.add(hookId)) {
            return false;
        }

        try {
            module.hook(executable)
                    .setId(hookId)
                    .intercept(hooker);
            module.info("已安装 Hook: " + hookId);
            return true;
        } catch (Throwable throwable) {
            INSTALLED_IDS.remove(hookId);
            module.error("安装 Hook 失败: " + hookId, throwable);
            return false;
        }
    }
}
