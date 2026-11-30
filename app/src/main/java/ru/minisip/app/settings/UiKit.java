package ru.minisip.app.settings;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * Stateless factory and styling helpers shared by the settings screen.
 */
public final class UiKit {

    private UiKit() {
    }

    public static int dp(Context ctx, int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }

    /** Full-width layout params with the top margin in pixels. */
    public static LinearLayout.LayoutParams row(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = top;
        return p;
    }

    /** Turns {@code content} into a padded vertical column and wraps it in an outlined card. */
    public static MaterialCardView card(LinearLayout content, int tag) {
        Context ctx = content.getContext();
        MaterialCardView card = new MaterialCardView(ctx);
        card.setTag(tag);
        card.setRadius(dp(ctx, 16));
        card.setCardElevation(dp(ctx, 0));
        card.setStrokeWidth(dp(ctx, 1));

        int attrId = ctx.getResources().getIdentifier("colorOutline", "attr", ctx.getPackageName());
        if (attrId == 0)
            attrId = ctx.getResources().getIdentifier("colorOutline", "attr", "com.google.android.material");
        int strokeColor = attrId != 0 ? MaterialColors.getColor(card, attrId, 0x44888888) : 0x44888888;
        card.setStrokeColor(strokeColor);

        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(ctx, 16);
        content.setPadding(pad, pad, pad, pad);

        card.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return card;
    }

    /** Adds a block title with the "Log" label and the supplied log toggle. */
    public static void heading(LinearLayout parent, String text, int top, View logToggle) {
        Context ctx = parent.getContext();

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextAppearance(android.R.style.TextAppearance_Medium);
        head.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView logLabel = new TextView(ctx);
        logLabel.setText("Log");
        logLabel.setTextAppearance(android.R.style.TextAppearance_Small);
        logLabel.setPadding(dp(ctx, 6), 0, dp(ctx, 6), 0);
        head.addView(logLabel);
        head.addView(logToggle);

        parent.addView(head, row(top));
    }

    public static TextView body(LinearLayout parent, int top) {
        TextView t = new TextView(parent.getContext());
        t.setTextAppearance(android.R.style.TextAppearance_Small);
        parent.addView(t, row(top));
        return t;
    }

    public static TextInputEditText field(LinearLayout parent, String hint, String helper, String value,
                                          int inputType, boolean secret) {
        TextInputLayout til = new TextInputLayout(parent.getContext());
        til.setHint(hint);
        if (helper != null) til.setHelperText(helper);
        TextInputEditText e = new TextInputEditText(til.getContext());
        e.setInputType(inputType);
        e.setText(value);
        til.addView(e, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (secret) {
            til.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
            til.setEndIconContentDescription("Show password");
        }
        parent.addView(til, row(dp(parent.getContext(), 8)));
        return e;
    }

    public static MaterialButton button(LinearLayout parent, String text, View.OnClickListener l) {
        Context ctx = parent.getContext();
        MaterialButton b = new MaterialButton(ctx);
        b.setText(text);
        b.setOnClickListener(l);
        parent.addView(b, row(dp(ctx, 8)));
        return b;
    }

    /**
     * Constructs dual-state ColorStateList for enabled and disabled view states.
     */
    public static ColorStateList stateful(int enabled, int disabled) {
        return new ColorStateList(
                new int[][]{{android.R.attr.state_enabled}, {}},
                new int[]{enabled, disabled});
    }

    /** Applies the rounded (active) or outlined pill (inactive) toggle button style. */
    public static void applyToggleLook(MaterialButton b, boolean active, int iconRes) {
        b.setIconResource(iconRes);
        if (active) {
            b.setShapeAppearanceModel(new ShapeAppearanceModel.Builder()
                    .setAllCornerSizes(dp(b.getContext(), 12)).build());
            b.setBackgroundTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(b, com.google.android.material.R.attr.colorPrimaryContainer)));
            b.setIconTint(ColorStateList.valueOf(
                    MaterialColors.getColor(b, com.google.android.material.R.attr.colorOnPrimaryContainer)));
            b.setStrokeWidth(0);
        } else {
            b.setShapeAppearanceModel(new ShapeAppearanceModel.Builder()
                    .setAllCornerSizes(ShapeAppearanceModel.PILL).build());
            b.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            b.setIconTint(ColorStateList.valueOf(
                    MaterialColors.getColor(b, com.google.android.material.R.attr.colorOnSurfaceVariant)));
            b.setStrokeColor(ColorStateList.valueOf(
                    MaterialColors.getColor(b, com.google.android.material.R.attr.colorOutline)));
            b.setStrokeWidth(dp(b.getContext(), 1));
        }
    }
}
