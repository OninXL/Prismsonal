package com.oninxl.prismsonal.preference;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceFragmentCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.util.PreferenceStore;

/** Preference 页共用布局、系统栏留白和转场。 */
public abstract class BasePreferenceFragment extends PreferenceFragmentCompat {
    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getPreferenceManager().setSharedPreferencesName(PreferenceStore.PREFERENCES_FILE);
        getPreferenceManager().setSharedPreferencesMode(android.content.Context.MODE_PRIVATE);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Toolbar toolbar = view.findViewById(R.id.settings_toolbar);
        toolbar.setTitle(getScreenTitle());
        if (isHomePage()) {
            toolbar.setLogo(R.drawable.ic_module);
            toolbar.setSubtitle(R.string.settings_version);
            toolbar.setTitleTextAppearance(requireContext(), R.style.TextAppearance_Prismsonal_Home);
            int titleMargin = getResources().getDimensionPixelSize(R.dimen.settings_title_gap);
            toolbar.setTitleMarginStart(titleMargin);
        } else {
            toolbar.setNavigationIcon(R.drawable.ic_settings_back);
            toolbar.setNavigationContentDescription(R.string.settings_navigate_up);
            toolbar.setNavigationOnClickListener(button ->
                    requireActivity().getOnBackPressedDispatcher().onBackPressed());
        }

        RecyclerView list = getListView();
        list.setItemAnimator(null);
        list.setClipToPadding(false);
        int margin = getResources().getDimensionPixelSize(R.dimen.settings_page_margin);
        int bottomSpacing = getResources().getDimensionPixelSize(R.dimen.settings_list_bottom);
        ViewCompat.setOnApplyWindowInsetsListener(view, (page, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            page.setPadding(insets.left, insets.top, insets.right, 0);
            list.setPadding(margin, 0, margin, bottomSpacing + Math.max(insets.bottom, ime.bottom));
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(view);
    }

    public abstract int getScreenTitle();

    protected boolean isHomePage() {
        return false;
    }

    protected final void openPage(Fragment page) {
        FragmentManager manager = getParentFragmentManager();
        if (manager.isStateSaved() || !isResumed()
                || manager.findFragmentById(R.id.settings_fragment_container) != this) return;

        manager.beginTransaction()
                .setReorderingAllowed(true)
                .setCustomAnimations(
                        R.animator.settings_enter, R.animator.settings_exit,
                        R.animator.settings_exit, R.animator.settings_pop_exit)
                .replace(R.id.settings_fragment_container, page)
                .addToBackStack(null)
                .commit();
    }
}
