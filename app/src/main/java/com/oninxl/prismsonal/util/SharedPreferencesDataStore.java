package com.oninxl.prismsonal.util;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceDataStore;

/**
 * Preference 的显式 SharedPreferences 适配器。
 * 避免不同 Fragment 回退或重建时误用默认偏好文件。
 */
public final class SharedPreferencesDataStore extends PreferenceDataStore {
    private final SharedPreferences preferences;

    public SharedPreferencesDataStore(Context context) {
        preferences = PreferenceStore.local(context);
    }

    @Override
    public void putBoolean(String key, boolean value) {
        preferences.edit().putBoolean(key, value).apply();
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        return preferences.getBoolean(key, defaultValue);
    }

    @Override
    public void putString(String key, String value) {
        preferences.edit().putString(key, value).apply();
    }

    @Override
    public String getString(String key, String defaultValue) {
        return preferences.getString(key, defaultValue);
    }

    @Override
    public void putInt(String key, int value) {
        preferences.edit().putInt(key, value).apply();
    }

    @Override
    public int getInt(String key, int defaultValue) {
        return preferences.getInt(key, defaultValue);
    }

    @Override
    public void putLong(String key, long value) {
        preferences.edit().putLong(key, value).apply();
    }

    @Override
    public long getLong(String key, long defaultValue) {
        return preferences.getLong(key, defaultValue);
    }

    @Override
    public void putStringSet(String key, java.util.Set<String> values) {
        preferences.edit().putStringSet(key, values).apply();
    }

    @Override
    public java.util.Set<String> getStringSet(String key, java.util.Set<String> defaultValues) {
        return preferences.getStringSet(key, defaultValues);
    }
}
