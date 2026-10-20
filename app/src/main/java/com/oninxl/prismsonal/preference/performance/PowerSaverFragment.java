package com.oninxl.prismsonal.preference.performance;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;

public final class PowerSaverFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_performance_power_saver; }
    @Override public int getScreenTitle() { return R.string.performance_power_saver_title; }
}
