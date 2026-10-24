package com.oninxl.prismsonal.preference.systemui;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.SwitchPreferenceCompat;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.XmlPreferenceFragment;
import com.oninxl.prismsonal.util.PreferenceStore;

public final class StatusBarIconsFragment extends XmlPreferenceFragment {
    @Override protected int getPreferenceXml() { return R.xml.pref_systemui_statusbar_icons; }
    @Override public int getScreenTitle() { return R.string.statusbar_icons_title; }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        SwitchPreferenceCompat swap = findPreference(PreferenceStore.KEY_STATUS_BAR_SWAP_WIFI_MOBILE);
        if (swap == null) {
            return;
        }
        boolean defaultSignalMode = "0".equals(PreferenceStore.local(requireContext()).getString(
                PreferenceStore.KEY_STATUS_BAR_MOBILE_SIGNAL_MODE, "0"));
        swap.setEnabled(defaultSignalMode);
        if (!defaultSignalMode) {
            swap.setSummary(R.string.statusbar_swap_wifi_mobile_default_mode_only);
        }
    }
}
