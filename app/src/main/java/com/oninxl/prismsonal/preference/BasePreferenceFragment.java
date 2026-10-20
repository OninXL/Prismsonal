package com.oninxl.prismsonal.preference;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import androidx.preference.PreferenceFragmentCompat;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.util.PreferenceStore;

/** Preference 页公共逻辑：统一偏好文件和原生淡入淡出转场。 */
public abstract class BasePreferenceFragment extends PreferenceFragmentCompat
        implements PreferenceScreenTitle {
    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getPreferenceManager().setSharedPreferencesName(PreferenceStore.PREFERENCES_FILE);
        getPreferenceManager().setSharedPreferencesMode(android.content.Context.MODE_PRIVATE);
    }

    protected final void openPage(Fragment page) {
        FragmentTransaction transaction = requireActivity().getSupportFragmentManager()
                .beginTransaction()
                .setReorderingAllowed(true)
                .setCustomAnimations(
                        android.R.anim.fade_in,
                        android.R.anim.fade_out,
                        android.R.anim.fade_in,
                        android.R.anim.fade_out)
                .replace(R.id.settings_fragment_container, page)
                .addToBackStack(null);
        transaction.commit();
    }
}
