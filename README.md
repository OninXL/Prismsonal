# Prismsonal

自用的 HyperOS 状态栏增强模块，基于 libxposed API 102，作用域仅 `com.android.systemui`。

## 环境

| | |
| --- | --- |
| 编译 | JDK 17、Android SDK Platform 37.0、Gradle 8.13（含 Wrapper）、AGP 8.13.2 |
| 测试 | 小米 13（fuxi）、HyperOS 4、Android 17、LSPosed API 102 |
| 应用 ID | `com.oninxl.prismsonal` |
| 版本 | 0.5.0 |

## 功能

**图标管理**

- 交换 Wi-Fi 与移动网络位置（移动信号为“默认”时可用）
- 隐藏 Wi-Fi 标准标识、热点、飞行模式
- 隐藏蓝牙图标并显示蓝牙电量
- 隐藏定位、麦克风使用提示
- 隐藏 NFC、VPN、静音/音量、勿扰、隐身模式

**移动网络**

- 移动信号显示逻辑：默认 / 非 Wi-Fi 时显示
- 双排信号：双卡时上下分别显示 SIM 1 和 SIM 2

**网速指示器**

- 显示样式：仅下行 / 上下行双排 / 上下行单排
- 刷新间隔、低速隐藏及阈值
- 文本大小、加粗

**时钟指示器**

- 自定义状态栏时钟，可显示秒数
- 文本大小、加粗

**电池信息**

- 内容：温度和电流 / 功率 / 电流 / 温度和功率 / 电流和功率
- 单位显示、电流正负、单排、反转顺序、仅充电时显示
- 刷新间隔、文本大小、加粗

**工具**

- 功能运行状态：显示每项功能的同步、Hook 安装与实际调用情况
- 调试日志：查看、清除、导出到 `Documents/Prismsonal/`
- 重置全部配置

“电池与性能调校”下的充电、温控、省电、性能模式目前为说明页，尚未实现。

## 编译

1. 安装 JDK 17 与 Android SDK Platform 37.0。
2. 复制 `local.properties.example` 为 `local.properties`，填入 `sdk.dir`。
3. 执行：

```bash
./gradlew :app:assembleDebug
```

产物位于 `app/build/outputs/apk/debug/app-debug.apk`。也可直接用 Android Studio 打开工程构建。

## 安装

1. `adb install -r app/build/outputs/apk/debug/app-debug.apk`
2. 在 LSPosed 中启用 Prismsonal，作用域已固定为 `com.android.systemui`。
3. 重启设备或 SystemUI，打开模块设置页启用功能。

## 仓库结构

```text
app/src/main/java/com/oninxl/prismsonal/
  ModuleEntry.java                          模块入口
  SettingsActivity.java                     设置页
  hook/                                     各功能的 Hook 实现
    HookDispatcher.java                     按进程分发
    HookTemplate.java                       Hook 安装封装
    SystemUiHooks.java                      图标显隐
    WifiIndicatorController.java            Wi-Fi 标识
    MobileSignalController.java             移动信号
    StatusBarIconLayoutController.java      槽位重排
    StatusBarClockController.java           时钟
    SystemNetworkSpeedController.java       网速
    StatusBarTextIndicatorController.java   电池信息
  preference/                               设置页与状态、日志界面
  util/                                     配置同步与日志
app/src/main/resources/META-INF/xposed/
  java_init.list / scope.list / module.prop
```

## 致谢

本项目的部分实现思路参考了以下开源项目：

- [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler)：Android 17 状态栏文本注入的入口方式
- [customiuizer / Pengeek](https://github.com/MonwF/customiuizer)：状态栏图标槽位策略、电池 uevent 数据格式与网速视图的修改方式
