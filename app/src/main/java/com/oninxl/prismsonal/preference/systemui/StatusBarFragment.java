package com.oninxl.prismsonal.preference.systemui;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;
import androidx.preference.Preference;

public final class StatusBarFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_statusbar; }
    @Override public int getScreenTitle() { return R.string.systemui_statusbar_title; }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        switch (preference.getKey()) {
            case "systemui_statusbar_icons_page":
                openPage(new StatusBarIconsFragment());
                return true;
            case "systemui_statusbar_mobile_page":
                openPage(new StatusBarMobileFragment());
                return true;
            case "systemui_statusbar_network_speed_page":
                openPage(new StatusBarNetworkSpeedFragment());
                return true;
            case "systemui_statusbar_battery_style_page":
                openPage(new StatusBarBatteryStyleFragment());
                return true;
            case "systemui_statusbar_battery_info_page":
                openPage(new StatusBarBatteryInfoFragment());
                return true;
            case "systemui_statusbar_device_temperature_page":
                openPage(new StatusBarDeviceTemperatureFragment());
                return true;
            case "systemui_statusbar_clock_page":
                openPage(new StatusBarClockFragment());
                return true;
            default:
                return super.onPreferenceTreeClick(preference);
        }
    }
}
