package com.oninxl.prismsonal.hook;

import com.oninxl.prismsonal.ModuleEntry;

/**
 * 安全服务功能入口。
 *
 * system_server 中可扩展 PermissionManagerService、AppOps、通知权限等；
 * 小米 ROM 的额外入口通常位于 com.miui.securitycenter。首版绝不绕过权限校验。
 */
public final class SecurityServiceHooks {
    private final ModuleEntry module;

    public SecurityServiceHooks(ModuleEntry module) {
        this.module = module;
    }

    public void prepareSystemServer(ClassLoader classLoader) {
        module.info("安全服务扩展点已进入 system_server，未启用任何权限策略修改");

        // 后续添加权限相关 Hook 前，必须明确：目标服务、Android 版本、原方法语义和恢复方案。
        // 不要把 root shell 命令放在这里；system_server 崩溃会导致设备重启或无法进入系统。
    }

    public void prepareVendorSecurityCenter(ClassLoader classLoader) {
        module.info("检测到 MIUI/HyperOS 安全中心，未启用厂商私有 Hook");
    }
}
