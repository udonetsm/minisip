package ru.minisip.app.settings;

import static ru.minisip.app.settings.UiKit.row;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

final class UpdateFooterView implements UpdateFooter {

    private final Context ctx;
    private final Events events;
    private final LinearLayout root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Runnable posted on long press to trigger update channel dialog. */
    private final Runnable showDialog = this::showChannelDialog;

    UpdateFooterView(Context ctx, View logToggle, View logPanel, Events events) {
        this.ctx = ctx;
        this.events = events;
        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        FrameLayout verRow = new FrameLayout(ctx);
        TextView versionLabel = new TextView(ctx);
        versionLabel.setText("v" + appVersion());
        versionLabel.setTextAppearance(android.R.style.TextAppearance_Small);
        versionLabel.setGravity(Gravity.CENTER);
        versionLabel.setMinHeight(dp(32));
        int vp = dp(8);
        versionLabel.setPadding(vp, vp, vp, vp);
        versionLabel.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    handler.postDelayed(showDialog, 1000);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(ev.getY() - v.getHeight() / 2f) > dp(20)) {
                        handler.removeCallbacks(showDialog);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(showDialog);
                    return true;
            }
            return false;
        });
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.gravity = Gravity.CENTER;
        verRow.addView(versionLabel, vlp);

        LinearLayout logGroup = new LinearLayout(ctx);
        logGroup.setOrientation(LinearLayout.HORIZONTAL);
        logGroup.setGravity(Gravity.CENTER_VERTICAL);
        TextView logLabel = new TextView(ctx);
        logLabel.setText("Log");
        logLabel.setTextAppearance(android.R.style.TextAppearance_Small);
        logLabel.setPadding(dp(6), 0, dp(6), 0);
        logGroup.addView(logLabel);
        logGroup.addView(logToggle);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        verRow.addView(logGroup, llp);

        root.addView(verRow, row(0));
        root.addView(logPanel, row(dp(8)));
    }

    @Override
    public View view() {
        return root;
    }

    @Override
    public void release() {
        handler.removeCallbacks(showDialog);
    }

    private int dp(int v) {
        return UiKit.dp(ctx, v);
    }

    /**
     * Returns app versionName for display below blocks.
     */
    private String appVersion() {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /**
     * Dialog for update channels. Single-choice Stable / Pre-release.
     */
    private void showChannelDialog() {
        String[] names = {"Stable", "Pre-release"};
        int checked = events.isPrerelease() ? 1 : 0;
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("Update channel")
                .setSingleChoiceItems(names, checked, (d, which) ->
                        events.onChannelSelected(which == 1))
                .setPositiveButton("Check", (d, w) -> events.onCheckRequested())
                .setNegativeButton("Cancel", null)
                .show();
    }
}
