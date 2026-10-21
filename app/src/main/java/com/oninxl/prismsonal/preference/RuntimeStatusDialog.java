package com.oninxl.prismsonal.preference;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.util.LogTaskExecutor;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceBridge;
import com.oninxl.prismsonal.util.RuntimeLogStore;

/** 将用户配置和注入进程的实际命中记录放在同一个可读视图中。 */
public final class RuntimeStatusDialog extends DialogFragment {
    private static final Feature[] FEATURES = createFeatures();

    private TextView contentView;

    public static RuntimeStatusDialog newInstance() {
        return new RuntimeStatusDialog();
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        int padding = (int) (16 * requireContext().getResources().getDisplayMetrics().density);
        contentView = new TextView(requireContext());
        contentView.setPadding(padding, padding, padding, padding);
        contentView.setTextSize(14);
        contentView.setText(R.string.runtime_status_loading);
        contentView.setTextIsSelectable(true);

        ScrollView scrollView = new ScrollView(requireContext());
        scrollView.addView(contentView);

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.runtime_status_dialog_title)
                .setView(scrollView)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.refresh, null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> loadStatus());
            loadStatus();
        });
        return dialog;
    }

    private void loadStatus() {
        contentView.setText(R.string.runtime_status_loading);
        Context applicationContext = requireContext().getApplicationContext();
        LogTaskExecutor.IO.execute(() -> {
            String report = buildReport(applicationContext);
            LogTaskExecutor.MAIN.post(() -> {
                if (isAdded() && contentView != null) {
                    contentView.setText(report);
                }
            });
        });
    }

    private static String buildReport(Context context) {
        String logs = RuntimeLogStore.readForDisplay(context);
        StringBuilder report = new StringBuilder();
        report.append("说明：\n")
                .append("已开启 = 配置已保存到本地。\n")
                .append("配置已同步 = LSPosed 远程配置与本地一致。\n")
                .append("Hook 已安装 = 当前 ROM 的目标签名已匹配。\n")
                .append("已真实生效 = 目标界面行为已经被本模块拦截。\n\n");

        for (Feature feature : FEATURES) {
            report.append(feature.label).append("：");
            boolean enabled = PreferenceStore.isFeatureEnabled(context, feature.key);
            boolean remoteConnected = RemotePreferenceBridge.isRemoteServiceConnected();
            boolean synced = RemotePreferenceBridge.isFeatureSynced(context, feature.key);
            if (!enabled) {
                if (remoteConnected && !synced) {
                    report.append("本地已关闭，等待 LSPosed 远程配置同步\n");
                    continue;
                }
                report.append("关闭\n");
                continue;
            }
            if (!remoteConnected) {
                report.append("已开启，等待 LSPosed 服务连接并同步配置\n");
            } else if (!synced) {
                report.append("已开启，LSPosed 远程配置同步中\n");
            } else if (logs.contains("功能命中: " + feature.key)) {
                report.append("已真实生效\n");
            } else if (logs.contains("已安装 Hook: " + feature.hookIdPrefix)) {
                report.append("Hook 已安装，等待目标界面实际调用\n");
            } else if (logs.contains(feature.unsupportedMarker)) {
                report.append("当前 ROM 不支持该目标，未安装 Hook\n");
            } else {
                report.append("已开启，等待 SystemUI 重启并写入日志\n");
            }
        }
        report.append("\n最近运行记录：\n");
        appendRecentRuntimeLines(report, logs);
        return report.toString();
    }

    private static void appendRecentRuntimeLines(StringBuilder report, String logs) {
        String[] lines = logs.split("\\n");
        int included = 0;
        for (int index = lines.length - 1; index >= 0 && included < 12; index--) {
            String line = lines[index];
            if (line.contains("Prismsonal")
                    || line.contains("Hook")
                    || line.contains("功能命中")
                    || line.contains("SystemUI")) {
                report.insert(report.length(), line + "\n");
                included++;
            }
        }
        if (included == 0) {
            report.append("暂无运行记录。先打开设置页，再重启 SystemUI 或设备。\n");
        }
    }

    private static Feature[] createFeatures() {
        return new Feature[]{
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI, "隐藏 Wi-Fi 图标"),
                new Feature(PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_ACTIVITY, "隐藏 Wi-Fi 网络活动指示器",
                        "systemui.statusbar.wifi-flow", "Wi-Fi 网络活动指示器不支持"),
                new Feature(PreferenceStore.KEY_STATUS_BAR_SWAP_WIFI_MOBILE, "交换 Wi-Fi 与移动网络位置",
                        "systemui.statusbar.icon-order", "交换 Wi-Fi 与移动网络不支持"),
                new Feature(PreferenceStore.KEY_STATUS_BAR_NOTIFICATION_LIMIT_ENABLED, "限制通知图标数量",
                        "systemui.statusbar.notification-limit", "通知图标数量限制不支持"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_WIFI_STANDARD, "隐藏 Wi-Fi 标准标识"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_HOTSPOT, "隐藏热点图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_AIRPLANE, "隐藏飞行模式图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_BLUETOOTH, "隐藏蓝牙图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_BLUETOOTH_BATTERY, "隐藏蓝牙电量图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_LOCATION, "隐藏定位图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_MICROPHONE, "隐藏麦克风提示"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_ALARM, "隐藏闹钟图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_NFC, "隐藏 NFC 图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_VPN, "隐藏 VPN 图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_DATA_SAVER, "隐藏流量节省图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_VOLUME, "隐藏音量图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_DND, "隐藏勿扰图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_STEALTH, "隐藏隐身模式图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_MUTE, "隐藏通话静音图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_SPEAKERPHONE, "隐藏免提图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_CALL_RECORD, "隐藏录音图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_CAR, "隐藏汽车互联图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_TABLET, "隐藏平板互联图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_PC, "隐藏电脑互联图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_PHONE, "隐藏手机互联图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_STEREO, "隐藏音箱图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_TV, "隐藏电视图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_WIRED_HEADSET, "隐藏有线耳机图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_WIRELESS_HEADSET, "隐藏无线耳机图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_ICON, "隐藏电池图标"),
                battery(PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_PERCENT, "隐藏电量数字"),
                battery(PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_PERCENT_MARK, "隐藏百分号"),
                battery(PreferenceStore.KEY_STATUS_BAR_HIDE_BATTERY_CHARGING, "隐藏充电指示器"),
                battery(PreferenceStore.KEY_STATUS_BAR_BATTERY_STYLE_ENABLED, "自定义电池文本样式"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_NO_SIM, "隐藏无 SIM 图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_SIM1, "隐藏 SIM 1 图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_SIM2, "隐藏 SIM 2 图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_HD, "隐藏 HD 图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_ROAMING, "隐藏漫游图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_VOWIFI, "隐藏 VoWiFi 图标"),
                icon(PreferenceStore.KEY_STATUS_BAR_HIDE_VOLTE, "隐藏 VoLTE 图标"),
                new Feature(PreferenceStore.KEY_STATUS_BAR_MOBILE_TYPE_CUSTOM_ENABLED, "自定义网络类型文本",
                        "systemui.statusbar.mobile-type", "移动网络类型自定义不支持"),
                new Feature(PreferenceStore.KEY_STATUS_BAR_CLOCK_CUSTOM_ENABLED, "自定义状态栏时钟",
                        "systemui.statusbar.clock", "状态栏时钟自定义不支持"),
                textIndicator(PreferenceStore.KEY_STATUS_BAR_NETWORK_SPEED_ENABLED, "显示网速"),
                textIndicator(PreferenceStore.KEY_STATUS_BAR_BATTERY_INFO_ENABLED, "显示电池信息"),
                textIndicator(PreferenceStore.KEY_STATUS_BAR_DEVICE_TEMPERATURE_ENABLED, "显示设备温度"),
                new Feature(PreferenceStore.KEY_NAVIGATION_CUSTOM_ENABLED, "自定义导航栏尺寸",
                        "systemui.navigation.size", "自定义导航栏不支持")
        };
    }

    private static Feature icon(String key, String label) {
        return new Feature(key, label, "systemui.statusbar.icon-",
                "状态栏图标隐藏不支持");
    }

    private static Feature battery(String key, String label) {
        return new Feature(key, label, "systemui.statusbar.battery-meter",
                "电池图标样式不支持");
    }

    private static Feature textIndicator(String key, String label) {
        return new Feature(key, label, "systemui.statusbar.text-indicator",
                "状态栏信息显示不支持");
    }

    private static final class Feature {
        final String key;
        final String label;
        final String hookIdPrefix;
        final String unsupportedMarker;

        Feature(String key, String label, String hookIdPrefix, String unsupportedMarker) {
            this.key = key;
            this.label = label;
            this.hookIdPrefix = hookIdPrefix;
            this.unsupportedMarker = unsupportedMarker;
        }
    }
}
