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
        signalMode.setPersistent(false);
        String savedMode = PreferenceStore.local(requireContext()).getString(
                PreferenceStore.KEY_STATUS_BAR_MOBILE_SIGNAL_MODE, "0");
        signalMode.setValue("1".equals(savedMode) ? "1" : "0");
        signalMode.setSummaryProvider(preference -> "当前：" + ((ListPreference) preference).getEntry()
                + "；配置同步后重启一次 SystemUI 或设备");
        signalMode.setOnPreferenceChangeListener((preference, value) -> {
            String mode = "1".equals(value) ? "1" : "0";
            PreferenceStore.setStringValue(requireContext(),
                    PreferenceStore.KEY_STATUS_BAR_MOBILE_SIGNAL_MODE, mode);
            return true;
        });
    }
}
