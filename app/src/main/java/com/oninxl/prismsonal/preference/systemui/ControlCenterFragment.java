package com.oninxl.prismsonal.preference.systemui;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;

public final class ControlCenterFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_control_center; }
    @Override public int getScreenTitle() { return R.string.systemui_control_center_title; }
}
