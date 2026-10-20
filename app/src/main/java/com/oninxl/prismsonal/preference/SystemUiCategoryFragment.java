package com.oninxl.prismsonal.preference;

import androidx.preference.Preference;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.systemui.ControlCenterFragment;
import com.oninxl.prismsonal.preference.systemui.LockScreenFragment;
import com.oninxl.prismsonal.preference.systemui.NavigationBarFragment;
import com.oninxl.prismsonal.preference.systemui.NotificationPanelFragment;
import com.oninxl.prismsonal.preference.systemui.OtherSystemUiFragment;
import com.oninxl.prismsonal.preference.systemui.StatusBarFragment;

/** SystemUI 六个独立功能页的导航页。 */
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
            case "systemui_lockscreen_page":
                openPage(new LockScreenFragment());
                return true;
            case "systemui_statusbar_page":
                openPage(new StatusBarFragment());
                return true;
            case "systemui_navigation_page":
                openPage(new NavigationBarFragment());
                return true;
            case "systemui_notification_page":
                openPage(new NotificationPanelFragment());
                return true;
            case "systemui_control_center_page":
                openPage(new ControlCenterFragment());
                return true;
            case "systemui_other_page":
                openPage(new OtherSystemUiFragment());
                return true;
            default:
                return super.onPreferenceTreeClick(preference);
        }
    }
}
