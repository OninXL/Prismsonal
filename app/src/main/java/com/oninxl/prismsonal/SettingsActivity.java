package com.oninxl.prismsonal;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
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
        PreferenceStore.migrateIconDisplayModes(this);
        RemotePreferenceBridge.initialize(getApplicationContext());
        Window window = getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        setContentView(R.layout.activity_settings);

        View root = findViewById(R.id.settings_root);
        View statusBarBackground = findViewById(R.id.settings_status_bar_background);
        View content = findViewById(R.id.settings_content);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            ViewGroup.LayoutParams statusBarLayout = statusBarBackground.getLayoutParams();
            if (statusBarLayout.height != systemBars.top) {
                statusBarLayout.height = systemBars.top;
                statusBarBackground.setLayoutParams(statusBarLayout);
            }
            ViewGroup.MarginLayoutParams contentLayout =
                    (ViewGroup.MarginLayoutParams) content.getLayoutParams();
            if (contentLayout.topMargin != systemBars.top
                    || contentLayout.bottomMargin != systemBars.bottom) {
                contentLayout.topMargin = systemBars.top;
                contentLayout.bottomMargin = systemBars.bottom;
                content.setLayoutParams(contentLayout);
            }
            content.setPadding(systemBars.left, 0, systemBars.right, 0);
            return WindowInsetsCompat.CONSUMED;
        });
        WindowInsetsControllerCompat insetsController = new WindowInsetsControllerCompat(window, root);
        insetsController.setAppearanceLightStatusBars(false);
        insetsController.setAppearanceLightNavigationBars(true);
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
