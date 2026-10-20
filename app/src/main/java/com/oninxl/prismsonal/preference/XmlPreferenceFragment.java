package com.oninxl.prismsonal.preference;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.SwitchPreferenceCompat;

import com.oninxl.prismsonal.util.PreferenceStore;

/** 每个独立子功能页只声明自己的 XML 资源，避免重复样板代码。 */
public abstract class XmlPreferenceFragment extends BasePreferenceFragment {
    @Override
    public final void onCreatePreferences(@Nullable Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(getPreferenceXml(), rootKey);
        bindFeatureSwitches(getPreferenceScreen());
        bindValueSummaries(getPreferenceScreen());
    }

    protected abstract int getPreferenceXml();

    /**
     * 每个功能开关均直接映射到固定 SharedPreferences 文件。
     * 这样 Fragment 重建、页面切换和远程同步都不会改变页面显示状态。
     */
    private void bindFeatureSwitches(PreferenceGroup group) {
        for (int index = 0; index < group.getPreferenceCount(); index++) {
            Preference preference = group.getPreference(index);
            if (preference instanceof PreferenceGroup) {
                bindFeatureSwitches((PreferenceGroup) preference);
                continue;
            }
            if (!(preference instanceof SwitchPreferenceCompat)
                    || !PreferenceStore.isFeatureKey(preference.getKey())) {
                continue;
            }

            SwitchPreferenceCompat featureSwitch = (SwitchPreferenceCompat) preference;
            featureSwitch.setPersistent(false);
            featureSwitch.setChecked(PreferenceStore.isFeatureEnabled(
                    requireContext(), featureSwitch.getKey()));
            featureSwitch.setOnPreferenceChangeListener((changedPreference, value) -> {
                if (!(value instanceof Boolean)) {
                    return false;
                }
                PreferenceStore.setFeatureEnabled(
                        requireContext(), changedPreference.getKey(), (Boolean) value);
                return true;
            });
        }
    }

    private void bindValueSummaries(PreferenceGroup group) {
        for (int index = 0; index < group.getPreferenceCount(); index++) {
            Preference preference = group.getPreference(index);
            if (preference instanceof PreferenceGroup) {
                bindValueSummaries((PreferenceGroup) preference);
            } else if (preference instanceof ListPreference) {
                ((ListPreference) preference).setSummaryProvider(
                        ListPreference.SimpleSummaryProvider.getInstance());
            } else if (preference instanceof EditTextPreference) {
                ((EditTextPreference) preference).setSummaryProvider(
                        EditTextPreference.SimpleSummaryProvider.getInstance());
            }
        }
    }
}
