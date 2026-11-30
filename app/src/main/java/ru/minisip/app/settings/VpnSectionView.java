package ru.minisip.app.settings;

import static ru.minisip.app.settings.UiKit.body;
import static ru.minisip.app.settings.UiKit.button;
import static ru.minisip.app.settings.UiKit.card;
import static ru.minisip.app.settings.UiKit.heading;
import static ru.minisip.app.settings.UiKit.row;

import android.content.Context;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;

import ru.minisip.R;

final class VpnSectionView implements VpnSection {

    private final Context ctx;
    private final MaterialCardView root;
    private final TextInputEditText[] fields = new TextInputEditText[FIELD_COUNT];
    private final MaterialButton appsBtn;
    private final MaterialButton connect;
    private final MaterialButton disconnect;
    private final TextView status;
    private MaterialButton mainBtn;
    private MaterialButton advancedBtn;

    VpnSectionView(Context ctx, int cardTag, String[] values,
                   View logToggle, View logPanel, Events events) {
        this.ctx = ctx;
        LinearLayout content = new LinearLayout(ctx);
        root = card(content, cardTag);
        heading(content, "VPN settings (IKEv2)", 0, logToggle);

        LinearLayout mainSpoiler = new LinearLayout(ctx);
        mainSpoiler.setOrientation(LinearLayout.VERTICAL);
        mainSpoiler.setVisibility(View.GONE);

        fields[SERVER] = UiKit.field(mainSpoiler, "VPN server",
                "host or IPv4", values[SERVER],
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, false);
        fields[LOGIN] = UiKit.field(mainSpoiler, "VPN login",
                "e.g. user@example.org", values[LOGIN],
                InputType.TYPE_CLASS_TEXT, false);
        fields[PASSWORD] = UiKit.field(mainSpoiler, "VPN password",
                null, values[PASSWORD],
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, true);

        // Nested spoiler container inside VPN settings
        LinearLayout advancedSpoiler = new LinearLayout(ctx);
        advancedSpoiler.setOrientation(LinearLayout.VERTICAL);
        advancedSpoiler.setVisibility(View.GONE);

        fields[KEY] = UiKit.field(advancedSpoiler, "VPN pre-shared key",
                "empty — login and password authentication", values[KEY],
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, true);
        TextInputEditText ca = fields[CA] = UiKit.field(advancedSpoiler, "VPN CA certificate (PEM)",
                "empty — system trust store", values[CA],
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, false);
        ca.setSingleLine(false);
        ca.setMaxLines(4);
        fields[HEALTHCHECK] = UiKit.field(advancedSpoiler, "Healthcheck address",
                "empty or 0 — VPN server itself", values[HEALTHCHECK],
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, false);
        fields[PING_INTERVAL] = UiKit.field(advancedSpoiler, "Ping interval (sec)",
                "empty or 0 — default 5 sec (5..9)", values[PING_INTERVAL],
                InputType.TYPE_CLASS_NUMBER, false);

        appsBtn = button(mainSpoiler, "Apps using VPN", v -> events.onPickApps());

        advancedBtn = button(mainSpoiler, "Advanced VPN settings", v -> {
            boolean show = advancedSpoiler.getVisibility() == View.GONE;
            advancedSpoiler.setVisibility(show ? View.VISIBLE : View.GONE);
            advancedBtn.setIconResource(show ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        });
        advancedBtn.setIconResource(R.drawable.ic_expand_more);
        advancedBtn.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_END);

        mainSpoiler.addView(advancedSpoiler);

        mainBtn = button(content, "VPN settings", v -> {
            boolean show = mainSpoiler.getVisibility() == View.GONE;
            mainSpoiler.setVisibility(show ? View.VISIBLE : View.GONE);
            mainBtn.setIconResource(show ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        });
        mainBtn.setIconResource(R.drawable.ic_expand_more);
        mainBtn.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_END);

        content.addView(mainSpoiler);

        connect = button(content, "VPN connect", v -> events.onConnect());
        disconnect = button(content, "VPN disconnect", v -> events.onDisconnect());
        status = body(content, dp(8));

        content.addView(logPanel, row(dp(8)));
    }

    @Override
    public MaterialCardView view() {
        return root;
    }

    @Override
    public TextInputEditText field(int id) {
        return fields[id];
    }

    @Override
    public void setStatus(String text) {
        status.setText(text);
    }

    @Override
    public void render(boolean editable, int extraApps, boolean connectEnabled, boolean disconnectEnabled,
                       CharSequence statusText, String activeDetails) {
        for (TextInputEditText f : fields) {
            f.setEnabled(editable);
            f.setFocusable(editable);
            f.setFocusableInTouchMode(editable);
        }
        status.setText(statusText);
        appsBtn.setText("Apps using VPN (MiniSIP" + (extraApps > 0 ? " + " + extraApps : "") + ")");
        appsBtn.setEnabled(editable);   // split tunneling applied on connection start
        connect.setEnabled(connectEnabled);
        if (activeDetails != null) {
            String sub = "\n" + activeDetails;
            SpannableString span = new SpannableString("VPN connect" + sub);
            span.setSpan(new RelativeSizeSpan(0.7f), 11, span.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            connect.setText(span);
            connect.setPadding(0, dp(12), 0, dp(12));
        } else {
            connect.setText("VPN connect");
            connect.setPadding(0, dp(14), 0, dp(14));
        }
        disconnect.setEnabled(disconnectEnabled);
    }

    private int dp(int v) {
        return UiKit.dp(ctx, v);
    }
}
