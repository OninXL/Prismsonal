package com.oninxl.prismsonal.preference.performance;

import androidx.preference.Preference;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;

/** 电池与性能调校的独立功能页导航。 */
public final class PerformanceCategoryFragment extends XmlPreferenceFragment {
    @Override
    protected int getPreferenceXml() {
        return R.xml.pref_performance_category;
    }

    @Override
    public int getScreenTitle() {
        return R.string.performance_category_title;
    }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        switch (preference.getKey()) {
            case "performance_charging_page":
                openPage(new ChargingFragment());
                return true;
            case "performance_thermal_page":
                openPage(new ThermalFragment());
                return true;
            case "performance_power_saver_page":
                openPage(new PowerSaverFragment());
                return true;
            case "performance_mode_page":
                openPage(new PerformanceModeFragment());
                return true;
            default:
                return super.onPreferenceTreeClick(preference);
        }
    }
}
