package com.oninxl.prismsonal.hook;

import com.oninxl.prismsonal.ModuleEntry;

/**
 * 电池与性能功能入口。
 *
 * 可扩展点：PowerManagerService 的显示/充电提示、厂商电量页面显示、性能模式 UI。
 * 不应在这里伪造温度、电流、充电状态或绕过热管理，避免损坏硬件或触发系统保护异常。
 */
public final class PowerPerformanceHooks {
    private final ModuleEntry module;

    public PowerPerformanceHooks(ModuleEntry module) {
        this.module = module;
    }

    public void prepareSystemServer(ClassLoader classLoader) {
        module.info("电源服务扩展点已进入 system_server，未改变功耗或热管理策略");
    }

    public void prepareVendorProcess(String packageName, ClassLoader classLoader) {
        module.info("检测到厂商电源/性能进程: " + packageName + "，未启用私有 Hook");
    }
}
