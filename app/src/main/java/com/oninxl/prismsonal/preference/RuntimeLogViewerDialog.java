package com.oninxl.prismsonal.preference;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.oninxl.prismsonal.R;
import com.oninxl.prismsonal.util.LogTaskExecutor;
import com.oninxl.prismsonal.util.RuntimeLogStore;

/** 用可滚动的原生对话框显示后台读取的模块日志。 */
public final class RuntimeLogViewerDialog extends DialogFragment {
    private TextView contentView;

    public static RuntimeLogViewerDialog newInstance() {
        return new RuntimeLogViewerDialog();
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        int padding = (int) (16 * requireContext().getResources().getDisplayMetrics().density);
        contentView = new TextView(requireContext());
        contentView.setPadding(padding, padding, padding, padding);
        contentView.setTextSize(13);
        contentView.setText(R.string.debug_log_loading);
        contentView.setTextIsSelectable(true);

        ScrollView scrollView = new ScrollView(requireContext());
        scrollView.addView(contentView);

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.debug_log_view_title)
                .setView(scrollView)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.refresh, null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(view -> loadLogs());
            loadLogs();
        });
        return dialog;
    }

    private void loadLogs() {
        contentView.setText(R.string.debug_log_loading);
        Context applicationContext = requireContext().getApplicationContext();
        LogTaskExecutor.IO.execute(() -> {
            String content = RuntimeLogStore.readForDisplay(applicationContext);
            LogTaskExecutor.MAIN.post(() -> {
                if (isAdded() && contentView != null) {
                    contentView.setText(content);
                }
            });
        });
    }
}
