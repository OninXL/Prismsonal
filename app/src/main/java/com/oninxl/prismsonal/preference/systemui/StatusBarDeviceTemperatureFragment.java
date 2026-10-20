package com.oninxl.prismsonal.preference.systemui;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;

public final class StatusBarDeviceTemperatureFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_statusbar_device_temperature; }
    @Override public int getScreenTitle() { return R.string.statusbar_device_temperature_title; }
}
