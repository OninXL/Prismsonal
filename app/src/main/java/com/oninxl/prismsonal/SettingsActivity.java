package com.oninxl.prismsonal;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import com.oninxl.prismsonal.preference.MainSettingsFragment;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceBridge;

/** 模块的唯一设置入口。 */
public final class SettingsActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PreferenceStore.ensureRuntimeLogToken(this);
        PreferenceStore.migrateIconDisplayModes(this);
        RemotePreferenceBridge.initialize(getApplicationContext());
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_settings);

        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .setReorderingAllowed(true)
                    .add(R.id.settings_fragment_container, new MainSettingsFragment())
                    .commit();
        }
    }
}
