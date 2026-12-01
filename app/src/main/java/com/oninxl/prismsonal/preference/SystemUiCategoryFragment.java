package com.oninxl.prismsonal.preference;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.systemui.StatusBarBatteryInfoFragment;
import com.oninxl.prismsonal.preference.systemui.StatusBarClockFragment;
import com.oninxl.prismsonal.preference.systemui.StatusBarIconsFragment;
import com.oninxl.prismsonal.preference.systemui.StatusBarMobileFragment;
import com.oninxl.prismsonal.preference.systemui.StatusBarNetworkSpeedFragment;
import androidx.preference.Preference;

public final class SystemUiCategoryFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_category; }
    @Override public int getScreenTitle() { return R.string.system_ui_category_title; }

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
            case "systemui_statusbar_battery_info_page":
                openPage(new StatusBarBatteryInfoFragment());
                return true;
            case "systemui_statusbar_clock_page":
                openPage(new StatusBarClockFragment());
                return true;
            default:
                return super.onPreferenceTreeClick(preference);
        }
    }
}
