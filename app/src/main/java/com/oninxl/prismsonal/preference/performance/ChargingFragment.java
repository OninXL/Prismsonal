package com.oninxl.prismsonal.preference.performance;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;

public final class ChargingFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_performance_charging; }
    @Override public int getScreenTitle() { return R.string.performance_charging_title; }
}
