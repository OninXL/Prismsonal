package com.oninxl.prismsonal;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.oninxl.prismsonal.preference.MainSettingsFragment;
import com.oninxl.prismsonal.preference.PreferenceScreenTitle;
import com.oninxl.prismsonal.util.PreferenceStore;
import com.oninxl.prismsonal.util.RemotePreferenceBridge;

/**
 * 模块的唯一设置入口，使用单 Activity 承载 AndroidX Preference Fragment。
 */
public final class SettingsActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PreferenceStore.ensureRuntimeLogToken(this);
        RemotePreferenceBridge.initialize(getApplicationContext());
        Window window = getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        setContentView(R.layout.activity_settings);

        View root = findViewById(R.id.settings_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(
                    systemBars.left,
                    systemBars.top,
                    systemBars.right,
                    systemBars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        new WindowInsetsControllerCompat(window, root).setAppearanceLightStatusBars(false);
        ViewCompat.requestApplyInsets(root);

        Toolbar toolbar = findViewById(R.id.settings_toolbar);
        setSupportActionBar(toolbar);

        FragmentManager fragmentManager = getSupportFragmentManager();
        fragmentManager.addOnBackStackChangedListener(this::updateToolbar);
        if (savedInstanceState == null) {
            fragmentManager.beginTransaction()
                    .replace(R.id.settings_fragment_container, new MainSettingsFragment())
                    .commit();
        }
        updateToolbar();
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void updateToolbar() {
        Fragment current = getSupportFragmentManager()
                .findFragmentById(R.id.settings_fragment_container);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar == null) {
            return;
        }

        boolean canNavigateUp = getSupportFragmentManager().getBackStackEntryCount() > 0;
        actionBar.setDisplayHomeAsUpEnabled(canNavigateUp);
        if (current instanceof PreferenceScreenTitle) {
            setTitle(((PreferenceScreenTitle) current).getScreenTitle());
        } else {
            setTitle(R.string.app_name);
        }
    }
}
