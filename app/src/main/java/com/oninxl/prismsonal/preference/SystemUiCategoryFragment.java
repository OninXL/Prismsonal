package com.oninxl.prismsonal.preference;

import androidx.preference.Preference;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.systemui.StatusBarFragment;

/** 系统界面设置只保留状态栏功能。 */
public final class SystemUiCategoryFragment extends XmlPreferenceFragment {
    @Override
    protected int getPreferenceXml() {
        return R.xml.pref_systemui_category;
    }

    @Override
    public int getScreenTitle() {
        return R.string.system_ui_category_title;
    }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        switch (preference.getKey()) {
            case "systemui_statusbar_page":
                openPage(new StatusBarFragment());
                return true;
            default:
                return super.onPreferenceTreeClick(preference);
        }
    }
}
