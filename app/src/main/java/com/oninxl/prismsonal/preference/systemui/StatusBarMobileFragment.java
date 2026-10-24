package com.oninxl.prismsonal.preference.systemui;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.ListPreference;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;
import com.oninxl.prismsonal.util.PreferenceStore;

public final class StatusBarMobileFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_statusbar_mobile; }
    @Override public int getScreenTitle() { return R.string.statusbar_mobile_title; }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ListPreference signalMode = findPreference(PreferenceStore.KEY_STATUS_BAR_MOBILE_SIGNAL_MODE);
        if (signalMode == null) {
            return;
        }
        signalMode.setSummaryProvider(preference -> "当前：" + signalMode.getEntry()
                + "；配置同步后重启一次 SystemUI 或设备");
    }
}
