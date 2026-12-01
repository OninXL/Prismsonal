package com.oninxl.prismsonal.preference;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.preference.performance.PerformanceCategoryFragment;
import com.oninxl.prismsonal.util.PreferenceStore;

/** 模块主页面：三个功能分组与统一重置入口。 */
public final class MainSettingsFragment extends XmlPreferenceFragment {
    @Override
    protected int getPreferenceXml() {
        return R.xml.pref_main;
    }

    @Override
    public int getScreenTitle() {
        return R.string.app_name;
    }

    @Override
    protected boolean isHomePage() {
        return true;
    }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        String key = preference.getKey();
        if ("view_runtime_status".equals(key)) {
            RuntimeStatusDialog.newInstance()
                    .show(getParentFragmentManager(), "runtime-status");
            return true;
        }
        if ("navigate_system_ui".equals(key)) {
            openPage(new SystemUiCategoryFragment());
            return true;
        }
        if ("navigate_performance".equals(key)) {
            openPage(new PerformanceCategoryFragment());
            return true;
        }
        if ("navigate_debug_logs".equals(key)) {
            openPage(new DebugLogFragment());
            return true;
        }
        if ("reset_all_features".equals(key)) {
            showResetConfirmation();
            return true;
        }
        return super.onPreferenceTreeClick(preference);
    }

    private void showResetConfirmation() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.reset_all_features_title)
                .setMessage(R.string.reset_all_features_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.reset, (dialog, which) -> {
                    PreferenceStore.resetAllFeatures(requireContext());
                    getPreferenceScreen().removeAll();
                    setPreferencesFromResource(R.xml.pref_main, null);
                })
                .show();
    }
}
