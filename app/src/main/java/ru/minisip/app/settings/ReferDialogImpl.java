package ru.minisip.app.settings;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import ru.minisip.R;

final class ReferDialogImpl implements ReferDialog {

    private static final int LOGIN = 0;
    private static final int NAME = 1;

    private final Context ctx;
    private final Events events;
    private final List<String[]> working = new ArrayList<>();
    private LinearLayout box;
    private AlertDialog dialog;

    ReferDialogImpl(Context ctx, Events events) {
        this.ctx = ctx;
        this.events = events;
    }

    @Override
    public void show() {
        working.clear();
        working.addAll(Arrays.asList(events.load()));

        box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, 0);

        final NestedScrollView scroll = new NestedScrollView(ctx);
        scroll.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        int tp = dp(16);
        titleRow.setPadding(tp, tp, tp, 0);

        TextView titleText = new TextView(ctx);
        titleText.setText("Refers");
        titleText.setTextAppearance(android.R.style.TextAppearance_Large);
        titleRow.addView(titleText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        MaterialButton addBtn = new MaterialButton(ctx);
        addBtn.setText("Add");
        addBtn.setOnClickListener(v -> {
            String[] last = working.isEmpty() ? null : working.get(working.size() - 1);
            if (last != null && last[LOGIN].isEmpty() && last[NAME].isEmpty()) return;
            working.add(new String[]{"", ""});
            save();
            rebuild();
        });
        titleRow.addView(addBtn);

        AlertDialog d = new MaterialAlertDialogBuilder(ctx)
                .setCustomTitle(titleRow)
                .setView(scroll)
                .setPositiveButton("OK", null)
                .create();
        dialog = d;
        d.setOnShowListener(x -> {
            Window w = d.getWindow();
            if (w != null) {
                w.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        });
        rebuild();
        d.show();
    }

    private void rebuild() {
        if (working.isEmpty()) working.add(new String[]{"", ""});
        box.removeAllViews();
        for (int i = 0; i < working.size(); i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            EditText login = new EditText(ctx);
            login.setHint("Login");
            login.setInputType(InputType.TYPE_CLASS_TEXT);
            login.setText(working.get(i)[LOGIN]);
            login.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            login.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    String[] old = working.get(idx);
                    working.set(idx, new String[]{s.toString(), old[NAME]});
                    save();
                }
            });
            row.addView(login);

            EditText name = new EditText(ctx);
            name.setHint("Name");
            name.setInputType(InputType.TYPE_CLASS_TEXT);
            name.setText(working.get(i)[NAME]);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            name.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    String[] old = working.get(idx);
                    working.set(idx, new String[]{old[LOGIN], s.toString()});
                    save();
                }
            });
            row.addView(name);

            TextView use = new TextView(ctx);
            use.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_transfer, 0, 0, 0);
            use.setContentDescription("Transfer call");
            use.setIncludeFontPadding(false);
            use.setGravity(Gravity.CENTER);
            use.setPadding(dp(8), dp(8), dp(8), dp(8));
            use.setClickable(true);
            use.setFocusable(true);
            TypedValue outValue = new TypedValue();
            ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true);
            use.setBackgroundResource(outValue.resourceId);
            use.setOnClickListener(v -> events.onTransferRequested(working.get(idx)[LOGIN], () -> {
                if (dialog != null) dialog.dismiss();
            }));
            LinearLayout.LayoutParams useLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            useLp.gravity = Gravity.CENTER_VERTICAL;
            use.setLayoutParams(useLp);
            row.addView(use);

            TextView del = new TextView(ctx);
            del.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_close, 0, 0, 0);
            del.setContentDescription("Delete refer");
            del.setIncludeFontPadding(false);
            del.setGravity(Gravity.CENTER);
            del.setPadding(dp(8), dp(8), dp(8), dp(8));
            del.setClickable(true);
            del.setFocusable(true);
            TypedValue outValueDel = new TypedValue();
            ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValueDel, true);
            del.setBackgroundResource(outValueDel.resourceId);
            del.setOnClickListener(v -> {
                working.remove(idx);
                save();
                rebuild();
            });
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            delLp.gravity = Gravity.CENTER_VERTICAL;
            delLp.leftMargin = dp(6);
            del.setLayoutParams(delLp);
            row.addView(del);

            box.addView(row);
        }
    }

    private void save() {
        events.save(working.toArray(new String[0][]));
    }

    private int dp(int v) {
        return UiKit.dp(ctx, v);
    }
}
