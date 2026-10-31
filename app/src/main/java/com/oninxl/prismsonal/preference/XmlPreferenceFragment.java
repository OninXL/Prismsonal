package com.oninxl.prismsonal.preference;

import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.SwitchPreferenceCompat;
import androidx.preference.SeekBarPreference;

import com.oninxl.prismsonal.util.PreferenceStore;

import java.util.Locale;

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
                bindListPreference((ListPreference) preference);
            } else if (preference instanceof EditTextPreference) {
                ((EditTextPreference) preference).setSummaryProvider(
                        EditTextPreference.SimpleSummaryProvider.getInstance());
            } else if (preference instanceof SeekBarPreference) {
                bindSeekBar((SeekBarPreference) preference);
            }
        }
    }

    /** 列表项与 Hook 共用模块配置文件，避免界面回显和远程配置分离。 */
    private void bindListPreference(ListPreference preference) {
        String fallback = preference.getValue();
        preference.setPersistent(false);
        preference.setValue(PreferenceStore.getStringValue(requireContext(), preference.getKey(), fallback));
        preference.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        preference.setOnPreferenceChangeListener((changed, value) -> {
            if (!(value instanceof String)) {
                return false;
            }
            PreferenceStore.setStringValue(requireContext(), changed.getKey(), (String) value);
            return true;
        });
    }

    private void bindSeekBar(SeekBarPreference preference) {
        // Preference 在关闭持久化前可能已经加载了旧的框架默认值，不能将该值当作模块默认值。
        int fallback = defaultValueFor(preference.getKey(), preference.getValue());
        preference.setPersistent(false);
        preference.setValue(PreferenceStore.getIntValue(requireContext(), preference.getKey(), fallback));
        updateSeekBarSummary(preference);
        preference.setOnPreferenceClickListener(clicked -> {
            showSeekBarEditor(preference);
            return true;
        });
        preference.setOnPreferenceChangeListener((changed, value) -> {
            if (value instanceof Integer) {
                int number = (Integer) value;
                PreferenceStore.setIntValue(requireContext(), preference.getKey(), number);
                updateSeekBarSummary(preference, number);
            }
            return true;
        });
    }

    private void updateSeekBarSummary(SeekBarPreference preference) {
        updateSeekBarSummary(preference, preference.getValue());
    }

    private void updateSeekBarSummary(SeekBarPreference preference, int value) {
        String unit = unitFor(preference.getKey());
        String format = unit.isEmpty() ? "%d" : "%d%s";
        String current = String.format(Locale.ROOT, format, value, unit);
        String range = String.format(Locale.ROOT, format, preference.getMin(), unit)
                + "–" + String.format(Locale.ROOT, format, preference.getMax(), unit);
        String defaultValue = String.format(Locale.ROOT, format,
                defaultValueFor(preference.getKey(), preference.getValue()), unit);
        preference.setSummary("当前 " + current + "  ·  范围 " + range + "  ·  默认 " + defaultValue);
    }

    private void showSeekBarEditor(SeekBarPreference preference) {
        EditText input = new EditText(requireContext());
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER
                | (preference.getMin() < 0 ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        input.setText(String.valueOf(preference.getValue()));
        input.setSelectAllOnFocus(true);

        LinearLayout content = new LinearLayout(requireContext());
        int horizontalPadding = (int) (24 * getResources().getDisplayMetrics().density);
        content.setPadding(horizontalPadding, 0, horizontalPadding, 0);
        content.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        String unit = unitFor(preference.getKey());
        String range = preference.getMin() + (unit.isEmpty() ? "" : unit)
                + "–" + preference.getMax() + unit;
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(preference.getTitle())
                .setMessage("请输入数值（范围 " + range + "，默认 "
                        + defaultValueFor(preference.getKey(), preference.getValue()) + unit + "）")
                .setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    int value;
                    try {
                        value = Integer.parseInt(input.getText().toString().trim());
                    } catch (NumberFormatException exception) {
                        input.setError("请输入整数");
                        return;
                    }
                    if (value < preference.getMin() || value > preference.getMax()) {
                        input.setError("数值必须在 " + range + " 内");
                        return;
                    }
                    preference.setValue(value);
                    updateSeekBarSummary(preference);
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private static String unitFor(String key) {
        if (key == null) {
            return "";
        }
        if (key.startsWith("navigation_custom_")) {
            return "%";
        }
        if (key.contains("text_size")) {
            return "sp";
        }
        if (key.contains("interval")) {
            return "s";
        }
        if (key.contains("threshold")) {
            return "KB/s";
        }
        if (key.contains("margin") || key.contains("offset") || key.contains("width")
                || key.contains("spacing") || key.contains("radius")
                || key.contains("height")) {
            return "dp";
        }
        return "";
    }

    private static int defaultValueFor(String key, int fallback) {
        if (key == null) {
            return fallback;
        }
        if (key.startsWith("navigation_custom_")) {
            return 100;
        }
        if ("systemui_statusbar_network_speed_interval".equals(key)) {
            return 4;
        }
        if (key.contains("interval")) {
            return 2;
        }
        if (key.contains("threshold")) {
            return 64;
        }
        if (key.contains("margin") || key.contains("offset") || key.contains("width")) {
            return 0;
        }
        if (key.contains("battery_text_size")) {
            return 15;
        }
        if (key.contains("clock_text_size")) {
            return 12;
        }
        if ("systemui_statusbar_network_speed_text_size".equals(key)
                || "systemui_statusbar_battery_info_text_size".equals(key)) {
            return 7;
        }
        if (key.contains("text_size")) {
            return 13;
        }
        return fallback;
    }
}
