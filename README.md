# Prismsonal

这是面向 Android 17（API 37）和 LSPosed/libxposed API 102 的自用模块初始工程。业务代码全部位于当前 `Prismsonal` 顶层目录的 `app` 模块中；没有 native 代码、没有联网权限、没有 root shell 调用。

## 当前行为

首版可以安装、被 LSPosed 识别，并通过 LSPosed 日志确认模块是否已进入目标进程。

- `com.android.systemui`、`android`（system_server）、`com.miui.securitycenter`、`com.miui.powerkeeper` 与 `com.xiaomi.joyose` 已进入静态作用域，但目前只输出日志和提供扩展入口。
- 不会修改 SystemUI、不改变权限、不更改充电、温控、性能调度，也不执行 root 命令。

这套默认策略很重要：SystemUI 与 system_server 的私有类会随 Android/ROM 更新变化，初始版本不应直接套用其他设备上的 Hook 名称。

## 目录说明

```text
app/src/main/java/com/oninxl/prismsonal/
  ModuleEntry.java                 libxposed API 102 的唯一入口
  SettingsActivity.java            最小原生设置页与日志诊断说明
  hook/HookDispatcher.java         按进程分发 Hook
  hook/SystemUiHooks.java          SystemUI 美化扩展点
  hook/SecurityServiceHooks.java   安全服务扩展点
  hook/PowerPerformanceHooks.java  电池/性能扩展点
  hook/HookTemplate.java           API 102 的防重复 Hook 包装
app/src/main/resources/META-INF/xposed/
  java_init.list                   入口类清单
  scope.list                       LSPosed 静态作用域
  module.prop                      min/target API 102 元数据
```

## 构建前准备

项目已包含 Gradle 8.13 Wrapper。用 Android Studio 打开本目录后，确认以下环境：

1. 在 **Settings > Android SDK** 安装 `Android SDK Platform 37.0`。它在 SDK 目录中的名称是 `platforms/android-37.0`。
2. 在 **Settings > Build Tools > Gradle** 选择 Android Studio 自带 JDK 17 或更高版本。
3. 在项目根目录创建 `local.properties`，写入 `sdk.dir=/你的/Android/Sdk/路径`。该文件已被 Git 忽略。
4. 让 IDE 同步 Gradle；依赖 `io.github.libxposed:api:102.0.0` 来自 Maven Central。Gradle 会选择或安装所需的 Build Tools。
5. 执行 `Build > Build APK(s)`，调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

命令行也可直接使用：

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 设备启用与验证

本版本的应用 ID 为 `com.oninxl.prismsonal`。它与此前安装的旧版是两个独立应用；为避免两个模块同时进入同一作用域，先在 LSPosed 停用或卸载旧版，再安装此 APK。

1. 安装 debug APK。
2. 在 LSPosed Manager 启用 `Prismsonal`；它会读取 APK 内的 `scope.list`，不需要手动勾选无关应用。
3. 重启设备，或在已经确认风险后重启对应作用域进程。
4. 从 LSPosed 的模块设置或桌面图标打开设置页；该页只显示配置状态，不以模块自身进程判断目标进程的注入结果。
5. 在 LSPosed 的“日志”页搜索 `Prismsonal`。目标进程的有效证据是“模块已注入进程”和“已收到包加载回调”。

若 SystemUI 发生异常，先在 LSPosed 停用本模块并重启。首版没有实际 SystemUI Hook，正常情况下不应改变系统行为。

## 运行时日志导出

设备通过 USB 调试连接后，先确认 `adb devices -l` 能列出设备。为了只采集本次启动后的日志，可在重启前清空日志，再在开机后导出：

```bash
adb shell su -c 'logcat -b all -c'
# 手动重启设备，等待系统完全进入桌面
adb wait-for-device
adb shell su -c 'logcat -b all -d -v threadtime' > prismsonal-lsposed.log
rg -n -i 'Prismsonal|com\.oninxl\.prismsonal|libxposed|LSPosed|java_init' prismsonal-lsposed.log
```

若日志包含 `模块已注入进程`，随后又包含目标包的 `已收到包加载回调`，则该包的模块入口已实际运行。若完全没有 `Prismsonal`，请同时从 LSPosed Manager 的“日志”页面导出或截图模块加载错误，并保留含有 `java_init`、`ModuleEntry`、`ClassNotFoundException`、`VerifyError` 或 `HookFailedError` 的行用于排查。

## 后续添加功能的流程

1. 先确认设备 ROM、SystemUI/安全中心/电源管理 APK 的准确版本。
2. 用 `apktool d <apk>` 解包资源和清单；需要阅读 Java 结构时使用 JADX GUI 打开 APK。
3. 在对应的 `*Hooks.java` 中，只为已确认的类和方法添加 `HookTemplate.interceptOnce`。
4. 首次 Hook 必须只记录日志并调用 `chain.proceed(...)`；验证稳定后才考虑可见效果。
5. 每个功能都保留独立开关与恢复路径。不要在 system_server Hook 中直接执行 root shell 命令。

## 增量功能：设置、配置与日志

设置页现在采用单 `SettingsActivity` 加 AndroidX Preference Fragment。主页面分为系统界面美化、电池与性能调校、调试日志三组；页面切换使用系统原生淡入淡出动画。所有功能开关默认关闭，修改开关后需要重启对应作用域进程或重启设备才会被目标进程重新读取。

配置由模块私有 `SharedPreferences` 文件 `prismsonal_preferences` 保存；注入进程通过 libxposed API 102 的 `getRemotePreferences` 只读访问。键与绑定关系如下：

| SP key | 设置子页面 | 分发目标 |
| --- | --- | --- |
| `systemui_lock_screen_enabled` | 锁屏 | `SystemUiHooks` |
| `systemui_status_bar_enabled` | 状态栏 | `SystemUiHooks` |
| `systemui_navigation_bar_enabled` | 导航栏 | `SystemUiHooks` |
| `systemui_notification_panel_enabled` | 通知面板 | `SystemUiHooks` |
| `systemui_control_center_enabled` | 控制中心 | `SystemUiHooks` |
| `systemui_other_enabled` | 其他 SystemUI 扩展 | `SystemUiHooks` |
| `performance_charging_enabled` | 充电信息 | `PowerPerformanceHooks` |
| `performance_thermal_enabled` | 温控信息 | `PowerPerformanceHooks` |
| `performance_power_saver_enabled` | 省电模式 | `PowerPerformanceHooks` |
| `performance_mode_enabled` | 性能模式 | `PowerPerformanceHooks` |

“重置全部配置”仅清除上述功能键，不会删除诊断日志或跨进程日志校验令牌。当前版本打开开关后仅进入相应扩展点并输出日志；由于未核验此设备 ROM 的私有类和方法签名，不安装任何实际 SystemUI、充电、温控或性能策略 Hook。

调试日志页可查看、清除与导出 Prismsonal 日志。日志接收器使用显式广播与随机令牌校验，避免其他应用伪造记录；写入、读取和导出都在后台单线程执行。Android 17 使用 `MediaStore` 导出到 `Documents/Prismsonal/`，不需要申请宽泛存储权限。首次安装后先打开一次模块设置页以创建日志校验令牌，再重启设备或目标作用域进程；日志会包含进程注入、包加载、Hook 安装和异常堆栈。若某 ROM 阻止 `system_server` 获取系统 Context，其记录仍可从 LSPosed Manager 日志查看。

### 本次部署验证

1. 安装 `app/build/outputs/apk/debug/app-debug.apk`，在 LSPosed Manager 启用 `Prismsonal` 并确认原有静态作用域未改变。
2. 打开模块设置页，确认三大分组可进入、返回按钮平滑返回，所有开关初始为关闭。
3. 打开任一 SystemUI 或性能开关，重启设备；当前不应出现任何系统行为变化。
4. 回到“调试日志”，确认可查看 `模块已注入进程`、`已收到包加载回调` 等记录，并导出一个带时间戳的文本文件到 `Documents/Prismsonal/`。
5. 使用“重置全部配置”，重启对应进程后确认日志出现“功能开关均关闭，跳过扩展点”。
