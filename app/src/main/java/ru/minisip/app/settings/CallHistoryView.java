package ru.minisip.app.settings;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.widget.NestedScrollView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Set;

import ru.minisip.R;

final class CallHistoryView implements CallHistory {

    private final Context ctx;
    private final Set<String> expandedSessions;
    private final Events events;
    private final NestedScrollView scroll;
    private final LinearLayout list;
    private final LinearLayout root;

    CallHistoryView(Context ctx, Set<String> expandedSessions, Events events) {
        this.ctx = ctx;
        this.expandedSessions = expandedSessions;
        this.events = events;

        scroll = new NestedScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setFillViewport(true);

        list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        int p = dp(8);
        list.setPadding(p, p, p, p);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x14808080);
        bg.setStroke(dp(1), 0x33808080);
        bg.setCornerRadius(dp(8));
        list.setBackground(bg);

        scroll.addView(list, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        int fcp = dp(10);

        TextView callHistUp = new TextView(ctx);
        callHistUp.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_expand_less, 0, 0, 0);
        callHistUp.setContentDescription("Scroll to top");
        callHistUp.setPadding(fcp, dp(2), fcp, dp(2));
        callHistUp.setClickable(true);
        callHistUp.setFocusable(true);
        callHistUp.setOnClickListener(v -> scrollToTop());
        footer.addView(callHistUp);

        TextView callHistDown = new TextView(ctx);
        callHistDown.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_expand_more, 0, 0, 0);
        callHistDown.setContentDescription("Scroll to bottom");
        callHistDown.setPadding(fcp, dp(2), fcp, dp(2));
        callHistDown.setClickable(true);
        callHistDown.setFocusable(true);
        callHistDown.setOnClickListener(v -> scrollToBottom());
        footer.addView(callHistDown);

        View footerSpacer = new View(ctx);
        footer.addView(footerSpacer, new LinearLayout.LayoutParams(0, 0, 1f));
        TextView saveHistoryBtn = new TextView(ctx);
        saveHistoryBtn.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_save, 0, 0, 0);
        saveHistoryBtn.setContentDescription("Save call history");
        saveHistoryBtn.setPadding(fcp, dp(2), fcp, dp(2));
        saveHistoryBtn.setClickable(true);
        saveHistoryBtn.setFocusable(true);
        saveHistoryBtn.setOnClickListener(v -> {
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle("Save call history")
                    .setItems(new String[]{"Copy to clipboard", "Save to file"}, (d, which) -> {
                        if (which == 0) {
                            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("call log", events.logText()));
                        } else {
                            events.onSaveToFile();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });
        footer.addView(saveHistoryBtn);

        TextView clearHistoryBtn = new TextView(ctx);
        clearHistoryBtn.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_delete, 0, 0, 0);
        clearHistoryBtn.setContentDescription("Clear call history");
        clearHistoryBtn.setPadding(fcp, dp(2), fcp, dp(2));
        clearHistoryBtn.setClickable(true);
        clearHistoryBtn.setFocusable(true);
        clearHistoryBtn.setOnClickListener(v -> events.onClearRequested());
        footer.addView(clearHistoryBtn);

        LinearLayout wrapper = new LinearLayout(ctx);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        wrapper.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout band = new LinearLayout(ctx);
        band.setOrientation(LinearLayout.HORIZONTAL);
        band.addView(wrapper, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root = band;
    }

    @Override
    public View view() {
        return root;
    }

    private int dp(int v) {
        return UiKit.dp(ctx, v);
    }

    private boolean nearBottom() {
        View child = scroll.getChildAt(0);
        if (child == null) return true;
        int view = scroll.getHeight() - scroll.getPaddingTop()
                - scroll.getPaddingBottom();
        if (view <= 0) return true;
        int content = child.getHeight();
        return scroll.getScrollY() + view >= content - dp(8);
    }

    private int maxScroll() {
        View child = scroll.getChildAt(0);
        if (child == null) return 0;
        int view = scroll.getHeight() - scroll.getPaddingTop()
                - scroll.getPaddingBottom();
        return Math.max(0, child.getHeight() - view);
    }

    private void scrollToBottom() {
        int max = maxScroll();
        if (max > 0) scroll.smoothScrollTo(0, max);
    }

    private void scrollToTop() {
        scroll.smoothScrollTo(0, 0);
    }

    private void resize() {
        scroll.post(() -> {
            int w = scroll.getWidth();
            list.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int h = list.getMeasuredHeight();
            int min = dp(44);
            int max = dp(300);
            int target = Math.max(min, Math.min(max, h));
            ViewGroup.LayoutParams lp = scroll.getLayoutParams();
            if (lp.height != target) {
                lp.height = target;
                scroll.setLayoutParams(lp);
            }
        });
    }

    @Override
    public void show(String logText) {
        boolean wasNear = nearBottom();
        list.removeAllViews();
        String[][] sessions = CallLogParser.sessions(logText);
        if (sessions.length == 0) {
            resize();
            return;
        }

        for (String[] session : sessions) {
            String phoneNumber = CallLogParser.phoneNumber(session);

            String sessionKey = phoneNumber + "_" + session[0];
            boolean isExpanded = expandedSessions.contains(sessionKey);

            LinearLayout rowWrapper = new LinearLayout(ctx);
            rowWrapper.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams rwLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rwLp.bottomMargin = dp(8);
            rowWrapper.setLayoutParams(rwLp);

            LinearLayout headerLayout = new LinearLayout(ctx);
            headerLayout.setOrientation(LinearLayout.HORIZONTAL);
            headerLayout.setGravity(Gravity.CENTER_VERTICAL);
            headerLayout.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView copyBtn = new TextView(ctx);
            copyBtn.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_copy, 0, 0, 0);
            copyBtn.setContentDescription("Copy call session");
            int pad = dp(6);
            copyBtn.setPadding(pad, pad, pad, pad);
            copyBtn.setClickable(true);
            copyBtn.setFocusable(true);
            final String num = phoneNumber;
            copyBtn.setOnClickListener(v -> {
                StringBuilder sb = new StringBuilder();
                sb.append("Number: ").append(num).append("\n");
                for (String sl : session) {
                    sb.append(sl).append("\n");
                }
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Call Session", sb.toString()));
                    Toast.makeText(ctx, "Call session copied", Toast.LENGTH_SHORT).show();
                }
            });
            headerLayout.addView(copyBtn);

            TextView phoneTv = new TextView(ctx);
            phoneTv.setText(phoneNumber);
            phoneTv.setTextAppearance(android.R.style.TextAppearance_Small);
            phoneTv.setTypeface(null, Typeface.BOLD);
            phoneTv.setPadding(dp(8), dp(4), dp(8), dp(4));
            headerLayout.addView(phoneTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout stackContainer = new LinearLayout(ctx);
            stackContainer.setOrientation(LinearLayout.HORIZONTAL);
            stackContainer.setGravity(Gravity.CENTER_VERTICAL);
            int[] stackColors = {0xFFF44336, 0xFFFFD54F, 0xFF4CAF50};
            for (int j = 0; j < stackColors.length; j++) {
                View sDot = new View(ctx);
                int sSize = dp(10);
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(sSize, sSize);
                if (j > 0) {
                    sLp.leftMargin = -dp(4);
                }
                sDot.setLayoutParams(sLp);

                GradientDrawable sd = new GradientDrawable();
                sd.setShape(GradientDrawable.OVAL);
                sd.setColor(stackColors[j]);
                sd.setStroke(dp(1), 0xFFFFFFFF);
                sDot.setBackground(sd);

                stackContainer.addView(sDot);
            }
            headerLayout.addView(stackContainer);

            TextView expandIndicator = new TextView(ctx);
            expandIndicator.setCompoundDrawablesWithIntrinsicBounds(
                    isExpanded ? R.drawable.ic_expand_less : R.drawable.ic_expand_more, 0, 0, 0);
            expandIndicator.setContentDescription("Toggle call details");
            expandIndicator.setPadding(dp(8), dp(4), dp(8), dp(4));
            headerLayout.addView(expandIndicator);

            rowWrapper.addView(headerLayout);

            HorizontalScrollView hScroll = new HorizontalScrollView(ctx);
            hScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hsLp.leftMargin = dp(24);
            hsLp.topMargin = dp(2);
            hScroll.setLayoutParams(hsLp);
            hScroll.setVisibility(isExpanded ? View.VISIBLE : View.GONE);

            LinearLayout dotContainer = new LinearLayout(ctx);
            dotContainer.setOrientation(LinearLayout.HORIZONTAL);
            dotContainer.setGravity(Gravity.CENTER_VERTICAL);
            dotContainer.setPadding(dp(4), 0, dp(4), 0);
            hScroll.addView(dotContainer, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            for (int i = 0; i < session.length; i++) {
                final String line = session[i];

                if (i > 0) {
                    View lineView = new View(ctx);
                    int lw = dp(18);
                    int lh = dp(2);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(lw, lh);
                    lp.gravity = Gravity.CENTER_VERTICAL;
                    lineView.setLayoutParams(lp);
                    lineView.setBackgroundColor(0x80FFFFFF);
                    dotContainer.addView(lineView);
                }

                View dot = new View(ctx);
                int size = dp(14);
                LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(size, size);
                dotLp.gravity = Gravity.CENTER_VERTICAL;
                dot.setLayoutParams(dotLp);

                int color = statusColor(line);
                GradientDrawable drawable = new GradientDrawable();
                drawable.setShape(GradientDrawable.OVAL);
                drawable.setColor(color);
                drawable.setStroke(dp(1), 0xFFFFFFFF);
                dot.setBackground(drawable);

                dot.setOnClickListener(v -> {
                    new MaterialAlertDialogBuilder(ctx)
                            .setTitle(eventTitle(line))
                            .setMessage(line)
                            .setPositiveButton("Copy", (dialog, which) -> {
                                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("call event", line));
                                Toast.makeText(ctx, "Copied to clipboard", Toast.LENGTH_SHORT).show();
                            })
                            .setNegativeButton("Close", null)
                            .show();
                });

                dotContainer.addView(dot);
            }

            headerLayout.setClickable(true);
            headerLayout.setFocusable(true);
            headerLayout.setOnClickListener(v -> {
                boolean expanded = hScroll.getVisibility() == View.VISIBLE;
                if (expanded) {
                    hScroll.setVisibility(View.GONE);
                    expandIndicator.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_expand_more, 0, 0, 0);
                    expandedSessions.remove(sessionKey);
                } else {
                    hScroll.setVisibility(View.VISIBLE);
                    expandIndicator.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_expand_less, 0, 0, 0);
                    expandedSessions.add(sessionKey);
                }
            });

            final String dialNumber = phoneNumber;
            headerLayout.setOnLongClickListener(v -> {
                events.onNumberSelected(dialNumber);
                Toast.makeText(ctx, "Number inserted", Toast.LENGTH_SHORT).show();
                return true;
            });

            rowWrapper.addView(hScroll);
            list.addView(rowWrapper);
        }

        if (wasNear) scroll.post(this::scrollToBottom);
        resize();
    }

    private String eventTitle(String line) {
        switch (CallLogParser.eventType(line)) {
            case CallLogParser.EVENT_DIAL:
                return "Dialing (Дозвон)";
            case CallLogParser.EVENT_RINGING:
                return "Ringing (Гудки)";
            case CallLogParser.EVENT_IN_PROGRESS:
                return "Call in progress (Разговор)";
            case CallLogParser.EVENT_TRANSFER:
                return "Transfer (Перевод)";
            case CallLogParser.EVENT_ENDED:
                return "Call ended (Завершён)";
            default:
                return "Call Event";
        }
    }

    private int statusColor(String line) {
        switch (CallLogParser.eventType(line)) {
            case CallLogParser.EVENT_DIAL:
                return 0xFFFF9800; // Orange for dial
            case CallLogParser.EVENT_RINGING:
                return 0xFFFFD54F; // Yellow/Gold for ringing
            case CallLogParser.EVENT_IN_PROGRESS:
                return 0xFF4CAF50; // Green for call connected
            case CallLogParser.EVENT_TRANSFER:
                return 0xFF9C27B0; // Purple for transfer
            case CallLogParser.EVENT_ENDED:
                return 0xFFF44336; // Red for ended
            default:
                return 0xFF9E9E9E; // gray
        }
    }
}
