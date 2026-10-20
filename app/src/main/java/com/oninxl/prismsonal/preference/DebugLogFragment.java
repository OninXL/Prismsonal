package com.oninxl.prismsonal.preference;

import com.oninxl.prismsonal.R;

/** 调试日志入口；查看、导出和清理由日志基础设施阶段接入。 */
public final class DebugLogFragment extends XmlPreferenceFragment {
    @Override
    protected int getPreferenceXml() {
        return R.xml.pref_debug_logs;
    }

    @Override
    public int getScreenTitle() {
        return R.string.debug_log_category_title;
    }
}
