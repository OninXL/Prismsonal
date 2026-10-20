package com.oninxl.prismsonal.preference;

import android.content.Context;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.util.LogExportUtil;
import com.oninxl.prismsonal.util.LogTaskExecutor;
import com.oninxl.prismsonal.util.RuntimeLogStore;

/** 调试日志入口：文件读写均由日志 I/O 线程处理。 */
public final class DebugLogFragment extends XmlPreferenceFragment {
    @Override
    protected int getPreferenceXml() {
        return R.xml.pref_debug_logs;
    }

    @Override
    public int getScreenTitle() {
        return R.string.debug_log_category_title;
    }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        switch (preference.getKey()) {
            case "view_runtime_logs":
                RuntimeLogViewerDialog.newInstance()
                        .show(getParentFragmentManager(), "runtime-log-viewer");
                return true;
            case "export_runtime_logs":
                exportLogs(preference);
                return true;
            case "clear_runtime_logs":
                confirmClearLogs();
                return true;
            default:
                return super.onPreferenceTreeClick(preference);
        }
    }

    private void exportLogs(Preference preference) {
        preference.setEnabled(false);
        preference.setSummary(R.string.debug_log_exporting);
        LogExportUtil.export(requireContext(), (uri, error) -> {
            if (!isAdded()) {
                return;
            }
            preference.setEnabled(true);
            preference.setSummary(R.string.debug_log_export_summary);
            if (error == null) {
                Toast.makeText(requireContext(), R.string.debug_log_export_success, Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(requireContext(), R.string.debug_log_export_failed, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void confirmClearLogs() {
        Context applicationContext = requireContext().getApplicationContext();
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.debug_log_clear_title)
                .setMessage(R.string.debug_log_clear_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.clear, (dialog, which) -> LogTaskExecutor.IO.execute(() -> {
                    RuntimeLogStore.clear(applicationContext);
                    LogTaskExecutor.MAIN.post(() -> {
                        if (isAdded()) {
                            Toast.makeText(requireContext(), R.string.debug_log_clear_success, Toast.LENGTH_SHORT)
                                    .show();
                        }
                    });
                }))
                .show();
    }
}
