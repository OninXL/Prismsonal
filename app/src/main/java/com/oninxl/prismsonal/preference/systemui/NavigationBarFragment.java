package com.oninxl.prismsonal.preference.systemui;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;

public final class NavigationBarFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_navigation; }
    @Override public int getScreenTitle() { return R.string.systemui_navigation_title; }
}
