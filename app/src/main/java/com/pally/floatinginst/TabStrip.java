package com.pally.floatinginst;

import android.content.Context;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Renders and synchronizes the horizontal tab bar inside a floating window.
 */
public final class TabStrip {

    public interface TabModel {
        String getDisplayLabel();
    }

    public interface Listener {
        void onSelectTab(int index);
        void onCloseTab(int index);
    }

    private final Context context;
    private final HorizontalScrollView scrollView;
    private final LinearLayout container;
    private final Listener listener;
    private final BidiFormatter bidi = BidiFormatter.getInstance(true);

    public TabStrip(Context context, HorizontalScrollView scrollView, LinearLayout container, Listener listener) {
        this.context = context;
        this.scrollView = scrollView;
        this.container = container;
        this.listener = listener;
    }

    public void render(List<? extends TabModel> tabs, int activeIndex) {
        container.removeAllViews();
        float density = context.getResources().getDisplayMetrics().density;
        boolean showClose = tabs.size() > 1;
        View activeView = null;

        for (int i = 0; i < tabs.size(); i++) {
            final int index = i;
            boolean isActive = (i == activeIndex);
            TabModel tab = tabs.get(i);

            LinearLayout pill = new LinearLayout(context);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setBackgroundResource(isActive ? R.drawable.bg_tab_active : R.drawable.bg_tab_inactive);
            pill.setPadding(dp(8, density), dp(2, density), dp(8, density), dp(2, density));

            LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(26, density));
            pillLp.setMarginEnd(dp(5, density));

            TextView label = new TextView(context);
            String text = tab.getDisplayLabel();
            if (text == null || text.trim().isEmpty()) {
                text = context.getString(R.string.new_tab_title);
            }
            label.setText(bidi.unicodeWrap(text));
            label.setSingleLine(true);
            label.setMaxLines(1);
            label.setMaxWidth(dp(120, density));
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            label.setTextColor(context.getColor(isActive ? R.color.text_primary : R.color.text_muted));
            pill.addView(label);

            if (showClose) {
                TextView close = new TextView(context);
                close.setText("✕");
                close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                close.setTextColor(context.getColor(R.color.text_muted));
                close.setGravity(Gravity.CENTER);
                close.setPadding(dp(6, density), 0, dp(2, density), 0);
                close.setOnClickListener(v -> {
                    if (listener != null) listener.onCloseTab(index);
                });
                pill.addView(close);
            }

            pill.setOnClickListener(v -> {
                if (listener != null) listener.onSelectTab(index);
            });

            container.addView(pill, pillLp);
            if (isActive) {
                activeView = pill;
            }
        }

        if (activeView != null) {
            final View target = activeView;
            scrollView.post(() -> {
                int left = target.getLeft();
                int right = target.getRight();
                int scrollX = scrollView.getScrollX();
                int viewW = scrollView.getWidth();
                if (left < scrollX) {
                    scrollView.smoothScrollTo(left, 0);
                } else if (right > scrollX + viewW) {
                    scrollView.smoothScrollTo(Math.max(0, right - viewW), 0);
                }
            });
        }
    }

    private static int dp(int value, float density) {
        return Math.round(value * density);
    }
}
