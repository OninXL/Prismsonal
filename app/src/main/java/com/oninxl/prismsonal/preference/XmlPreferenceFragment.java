package com.oninxl.prismsonal.preference;

import android.os.Bundle;

import androidx.annotation.Nullable;

/** 每个独立子功能页只声明自己的 XML 资源，避免重复样板代码。 */
public abstract class XmlPreferenceFragment extends BasePreferenceFragment {
    @Override
    public final void onCreatePreferences(@Nullable Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(getPreferenceXml(), rootKey);
    }

    protected abstract int getPreferenceXml();
}
