package com.pally.floatinginst;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** Device-local saved links shown in an openable/removable list. */
public final class BookmarksDialog {
    public interface Opener { void open(String url); }
    private BookmarksDialog() { }

    public static void show(Context context, Opener opener) {
        List<BookmarkStore.Entry> entries = new BookmarkStore(context).list();
        LinearLayout list = new LinearLayout(context); list.setOrientation(LinearLayout.VERTICAL); list.setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 8));
        if (entries.isEmpty()) {
            TextView empty = new TextView(context); empty.setText(R.string.bookmark_empty); empty.setTextColor(context.getColor(R.color.text_muted)); empty.setGravity(Gravity.CENTER); empty.setPadding(0, dp(context, 24), 0, dp(context, 24)); list.addView(empty);
        }
        for (BookmarkStore.Entry item : entries) {
            LinearLayout card = new LinearLayout(context); card.setOrientation(LinearLayout.VERTICAL); card.setBackgroundResource(R.drawable.bg_field); card.setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8));
            TextView title = new TextView(context); title.setText(item.title); title.setTextColor(context.getColor(R.color.text_primary)); title.setTextSize(14); title.setMaxLines(1); card.addView(title);
            TextView url = new TextView(context); url.setText(item.url); url.setTextColor(context.getColor(R.color.text_muted)); url.setTextSize(11); url.setMaxLines(1); card.addView(url);
            LinearLayout actions = new LinearLayout(context); actions.setGravity(Gravity.END); LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(-1, -2); actionsLp.topMargin = dp(context, 5); card.addView(actions, actionsLp);
            Button open = button(context, R.string.open); Button remove = button(context, R.string.remove);
            open.setOnClickListener(v -> { if (opener != null) opener.open(item.url); });
            remove.setOnClickListener(v -> { new BookmarkStore(context).remove(item.url); Toast.makeText(context, R.string.bookmark_removed, Toast.LENGTH_SHORT).show(); show(context, opener); });
            actions.addView(open); actions.addView(remove);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(context, 7); list.addView(card, lp);
        }
        ScrollView scroll = new ScrollView(context); scroll.addView(list);
        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme).setTitle(R.string.menu_bookmarks).setView(scroll).setNegativeButton(R.string.btn_close, null).create();
        try {
            Window w = dialog.getWindow(); if (w != null && android.provider.Settings.canDrawOverlays(context)) w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
            dialog.show();
        } catch (Exception ignored) { }
    }
    private static Button button(Context c, int text) { Button b = new Button(c); b.setText(text); b.setAllCaps(false); b.setTextColor(c.getColor(R.color.text_primary)); b.setBackgroundResource(R.drawable.bg_btn_secondary); b.setTextSize(12); b.setMinWidth(0); b.setMinimumWidth(0); return b; }
    private static int dp(Context c, int n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }
}
