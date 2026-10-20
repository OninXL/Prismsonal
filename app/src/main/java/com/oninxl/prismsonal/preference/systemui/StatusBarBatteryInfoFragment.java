package com.oninxl.prismsonal.preference.systemui;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;

public final class StatusBarBatteryInfoFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_statusbar_battery_info; }
    @Override public int getScreenTitle() { return R.string.statusbar_battery_info_title; }
}
