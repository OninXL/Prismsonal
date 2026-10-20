package com.oninxl.prismsonal.preference.systemui;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;

public final class StatusBarNetworkSpeedFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_statusbar_network_speed; }
    @Override public int getScreenTitle() { return R.string.statusbar_network_speed_title; }
}
