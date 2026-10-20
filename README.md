# Prismsonal

这是面向 Android 17（API 37）和 LSPosed/libxposed API 102 的自用模块初始工程。业务代码全部位于当前 `Prismsonal` 顶层目录的 `app` 模块中；没有 native 代码、没有联网权限、没有 root shell 调用。

## 当前功能与边界

模块针对 Android 17（API 37）和 libxposed API 102 重构为“每个开关对应一个确定行为”，不再保留只写入配置却没有 Hook 的假开关。

- 已实现：隐藏锁屏时钟；隐藏状态栏时钟；按图标槽位隐藏闹钟、VPN、蓝牙、NFC、定位、热点、耳机、勿扰、音量和飞行模式图标。
- 每项功能都独立保存、同步到 LSPosed 远程配置，并在设置首页的“功能运行状态”中显示为“关闭”、“Hook 已安装”或“已真实生效”。最后一种状态来自目标 SystemUI 进程实际命中的运行记录。
- 未实现：导航栏、通知面板、控制中心、安全中心、充电、温控、省电及性能策略。它们不会显示成可启用开关，更不会以猜测的 ROM 私有类修改 system_server 或硬件保护策略。

两个参考项目使用大量 ROM 私有类及旧版 Xposed 辅助 API。这里仅借鉴了其状态栏图标槽位策略，并改为 libxposed API 102 的反射探测：Android/HyperOS 17 中只有在 `setIconVisibility(String, boolean)` 或对应时钟类实际存在时才安装 Hook；找不到签名时只记录“不支持”，不做近似匹配。

## 目录说明

```text
app/src/main/java/com/oninxl/prismsonal/
  ModuleEntry.java                 libxposed API 102 的唯一入口
  SettingsActivity.java            最小原生设置页与日志诊断说明
  hook/HookDispatcher.java         按进程分发 Hook
  hook/SystemUiHooks.java          SystemUI 美化扩展点
  hook/SecurityServiceHooks.java   预留：未来经设备验证后再接入
  hook/PowerPerformanceHooks.java  预留：未来经设备验证后再接入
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
4. 从 LSPosed 的模块设置或桌面图标打开设置页，先启用一个功能，再重启 SystemUI 或重启设备。
5. 回到首页点击“功能运行状态”。“Hook 已安装”说明当前 ROM 目标方法签名匹配；“已真实生效”说明目标界面实际经过该 Hook。对于状态栏图标，需要先触发该图标出现才会记录“已真实生效”。
6. 如需原始证据，在“调试日志”中查看或导出运行日志。目标进程的有效注入证据是“模块已注入进程”和“已收到包加载回调”。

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
3. 在对应的 `*Hooks.java` 中，只为已确认的类和方法添加 `HookTemplate.interceptOnce`，并设置稳定的 Hook ID。
4. 每个功能必须记录“Hook 已安装”与“功能命中”两个状态；首次实现先验证命中频率和异常处理，再改变界面行为。
5. 每个功能保留独立开关与恢复路径。不要在 system_server Hook 中直接执行 root shell 命令，也不要在未核验时修改充电、温控或性能保护。

## 增量功能：设置、配置与日志

设置页采用单 `SettingsActivity` 加 AndroidX Preference Fragment。主页面分为系统界面、电池与性能、调试日志三组；页面切换使用系统原生淡入淡出动画。可用功能默认关闭，首次启用或关闭后应重启 SystemUI 或设备。

配置由模块私有 `SharedPreferences` 文件 `prismsonal_preferences` 保存；注入进程通过 libxposed API 102 的 `getRemotePreferences` 只读访问。状态栏功能使用独立键 `systemui_statusbar_hide_*`，锁屏时钟使用 `systemui_lockscreen_hide_clock`。旧版的分类总开关不会迁移成真实行为，并会在“重置全部配置”时清理。

“重置全部配置”仅清除功能键，不会删除诊断日志或跨进程日志校验令牌。

调试日志页可查看、清除与导出 Prismsonal 日志。日志接收器使用显式广播与随机令牌校验，避免其他应用伪造记录；写入、读取和导出都在后台单线程执行。Android 17 使用 `MediaStore` 导出到 `Documents/Prismsonal/`，不需要申请宽泛存储权限。首次安装后先打开一次模块设置页以创建日志校验令牌，再重启设备或目标作用域进程；日志会包含进程注入、包加载、Hook 安装和异常堆栈。若某 ROM 阻止 `system_server` 获取系统 Context，其记录仍可从 LSPosed Manager 日志查看。

### 本次部署验证

1. 安装 `app/build/outputs/apk/debug/app-debug.apk`，在 LSPosed Manager 启用 `Prismsonal` 并确认静态作用域未改变。
2. 打开模块设置页，确认锁屏与状态栏页面只显示明确功能；导航栏、通知面板、控制中心和性能页面不应存在可点击的占位开关。
3. 启用一个状态栏图标隐藏项，重启 SystemUI 或设备，并主动触发相应图标出现。例如启用“隐藏 VPN 图标”后连接 VPN。
4. 点击“功能运行状态”，确认先出现“Hook 已安装”，随后在相应界面出现时转为“已真实生效”。
5. 在“调试日志”查看或导出记录到 `Documents/Prismsonal/`；使用“重置全部配置”后重启 SystemUI，确认功能恢复且状态显示关闭。
