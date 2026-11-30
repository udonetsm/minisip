package ru.minisip.app.settings;

import static ru.minisip.app.settings.UiKit.applyToggleLook;
import static ru.minisip.app.settings.UiKit.button;
import static ru.minisip.app.settings.UiKit.row;
import static ru.minisip.app.settings.UiKit.stateful;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import ru.minisip.R;

final class DialerView implements Dialer {

    private final Context ctx;
    private final LinearLayout root;
    private final TextInputEditText number;
    private final MaterialButton call;
    private final MaterialButton muteBtn;
    private final MaterialButton spkBtn;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clearNumber = () -> setNumber("");

    DialerView(Context ctx, Events events) {
        this.ctx = ctx;
        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout dialerTitleRow = new LinearLayout(ctx);
        dialerTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        dialerTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(dialerTitleRow, row(0));

        TextView dialerTitle = new TextView(ctx);
        dialerTitle.setText("Dialer");
        dialerTitle.setTextAppearance(android.R.style.TextAppearance_Medium);
        dialerTitleRow.addView(dialerTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        muteBtn = new MaterialButton(ctx);
        muteBtn.setText("");
        muteBtn.setOnClickListener(v -> events.onMuteClick());
        muteBtn.setIconResource(R.drawable.ic_mic_off);
        muteBtn.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        muteBtn.setIconSize(dp(14));
        muteBtn.setIconPadding(0);
        muteBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        muteBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        muteBtn.setMinimumWidth(0);
        muteBtn.setMinimumHeight(0);
        muteBtn.setShapeAppearanceModel(new ShapeAppearanceModel.Builder()
                .setAllCornerSizes(ShapeAppearanceModel.PILL).build());
        LinearLayout.LayoutParams muteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        muteLp.rightMargin = dp(2);
        dialerTitleRow.addView(muteBtn, muteLp);

        spkBtn = new MaterialButton(ctx);
        spkBtn.setText("");
        spkBtn.setOnClickListener(v -> events.onSpeakerClick());
        spkBtn.setIconResource(R.drawable.ic_volume_up);
        spkBtn.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        spkBtn.setIconSize(dp(14));
        spkBtn.setIconPadding(0);
        spkBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        spkBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        spkBtn.setMinimumWidth(0);
        spkBtn.setMinimumHeight(0);
        spkBtn.setShapeAppearanceModel(new ShapeAppearanceModel.Builder()
                .setAllCornerSizes(ShapeAppearanceModel.PILL).build());
        LinearLayout.LayoutParams spkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spkLp.leftMargin = dp(2);
        dialerTitleRow.addView(spkBtn, spkLp);

        LinearLayout dialRow = new LinearLayout(ctx);
        dialRow.setOrientation(LinearLayout.HORIZONTAL);
        dialRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = dp(8);
        root.addView(dialRow, drLp);

        LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(0, dp(72), 1f);
        TextInputLayout numTil = new TextInputLayout(ctx);
        numTil.setHintEnabled(false);
        numTil.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        number = new TextInputEditText(numTil.getContext());
        number.setHint("Number");
        number.setInputType(InputType.TYPE_CLASS_PHONE);
        number.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        number.setPadding(dp(10), dp(10), dp(10), dp(10));
        number.setLongClickable(false);
        number.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                fitNumberText();
            }
        });
        number.addOnLayoutChangeListener((v, l, t, r, bot, ol, ot, or, obot) -> {
            if (r - l != or - ol) fitNumberText();
        });
        number.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    handler.postDelayed(clearNumber, 1000);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(clearNumber);
                    break;
            }
            return false;
        });
        numTil.addView(number, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dialRow.addView(numTil, numLp);

        call = button(dialRow, "", v -> events.onCallClick());
        call.setIconResource(R.drawable.ic_call);
        call.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        call.setIconSize(dp(32));
        call.setIconPadding(0);
        call.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f);
        call.setTypeface(null, Typeface.BOLD);
        call.setGravity(Gravity.CENTER);
        call.setPadding(0, 0, 0, 0);
        call.setBackgroundTintList(stateful(0xFF1976D2, 0x33808080));
        call.setIconTint(stateful(0xFFFFFFFF, 0x99FFFFFF));
        call.setShapeAppearanceModel(new ShapeAppearanceModel.Builder()
                .setAllCornerSizes(ShapeAppearanceModel.PILL).build());
        call.setMinimumWidth(0);
        call.setMinimumHeight(0);
        int callSize = dp(72);
        LinearLayout.LayoutParams callLp = new LinearLayout.LayoutParams(callSize, callSize);
        callLp.leftMargin = dp(8);
        callLp.gravity = Gravity.CENTER_VERTICAL;
        call.setLayoutParams(callLp);
    }

    @Override
    public View view() {
        return root;
    }

    @Override
    public String number() {
        return number.getText() == null ? "" : number.getText().toString();
    }

    @Override
    public void setNumber(String value) {
        number.setText(value);
    }

    @Override
    public void render(boolean numberEnabled, boolean callEnabled, boolean inCall,
                       boolean audioEnabled, boolean muted, boolean speaker) {
        number.setEnabled(numberEnabled);
        number.setFocusable(numberEnabled);
        number.setFocusableInTouchMode(numberEnabled);

        call.setEnabled(callEnabled);

        if (inCall) {
            call.setIconResource(R.drawable.ic_call_end);
            call.setBackgroundTintList(stateful(0xB3D32F2F, 0x33808080));
            call.setStrokeColor(stateful(0xB3D32F2F, 0x33808080));
            call.setStrokeWidth(dp(1));
            call.setIconTint(stateful(0xFFFFFFFF, 0x99FFFFFF));
        } else {
            call.setIconResource(R.drawable.ic_call);
            call.setBackgroundTintList(stateful(0xFF1976D2, 0x33808080));
            call.setStrokeWidth(0);
            call.setIconTint(stateful(0xFFFFFFFF, 0x99FFFFFF));
        }

        muteBtn.setEnabled(audioEnabled);
        applyToggleLook(muteBtn, muted, muted ? R.drawable.ic_mic_off : R.drawable.ic_mic);

        spkBtn.setEnabled(audioEnabled);
        applyToggleLook(spkBtn, speaker, R.drawable.ic_volume_up);
    }

    @Override
    public void release() {
        handler.removeCallbacks(clearNumber);
    }

    private int dp(int v) {
        return UiKit.dp(ctx, v);
    }

    /**
     * Dynamically scales phone number text size between 10sp and 24sp to fit field width.
     */
    private void fitNumberText() {
        int avail = number.getWidth() - number.getPaddingLeft() - number.getPaddingRight();
        if (avail <= 0) return;
        float density = ctx.getResources().getDisplayMetrics().scaledDensity;
        float sp = 24f;
        Paint p = number.getPaint();
        float old = p.getTextSize();
        while (sp > 10f) {
            p.setTextSize(sp * density);
            if (p.measureText(number()) <= avail) break;
            sp -= 1f;
        }
        p.setTextSize(old);
        number.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    }
}
