package com.oninxl.prismsonal;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 不依赖 AndroidX 的最小设置页，便于确认 APK 已安装和查看注入诊断说明。
 * 后续可把这里替换成 PreferenceFragment 或 Compose 设置页。
 */
public final class SettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(this);
        title.setText(getString(R.string.app_name));
        title.setTextSize(26);
        title.setTextColor(Color.BLACK);
        content.addView(title);

        TextView state = new TextView(this);
        // 设置应用不属于模块的静态作用域，不能据此判断系统进程是否实际注入。
        state.setText(R.string.module_status_configuration);
        state.setTextSize(18);
        state.setTextColor(Color.rgb(21, 101, 192));
        state.setPadding(0, padding, 0, padding);
        content.addView(state);

        TextView detail = new TextView(this);
        detail.setText(R.string.module_scope_detail);
        detail.setTextSize(16);
        detail.setLineSpacing(8, 1.0f);
        content.addView(detail);

        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(content);
        scrollView.setForegroundGravity(Gravity.TOP);
        setContentView(scrollView);
    }
}
