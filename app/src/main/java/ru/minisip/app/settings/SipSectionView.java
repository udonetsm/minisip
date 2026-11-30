package ru.minisip.app.settings;

import static ru.minisip.app.settings.UiKit.body;
import static ru.minisip.app.settings.UiKit.button;
import static ru.minisip.app.settings.UiKit.card;
import static ru.minisip.app.settings.UiKit.field;
import static ru.minisip.app.settings.UiKit.heading;
import static ru.minisip.app.settings.UiKit.row;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;

import ru.minisip.R;

final class SipSectionView implements SipSection {

    private final Context ctx;
    private final Events events;
    private final MaterialCardView root;
    private final TextInputEditText server;
    private final TextInputEditText login;
    private final TextInputEditText pass;
    private final MaterialButton connect;
    private final MaterialButton disconnect;
    private final TextView status;
    private MaterialButton advancedBtn;

    SipSectionView(Context ctx, int cardTag, String serverValue, String loginValue, String passwordValue,
                   View logToggle, View logPanel, Events events) {
        this.ctx = ctx;
        this.events = events;
        LinearLayout content = new LinearLayout(ctx);
        root = card(content, cardTag);
        heading(content, "SIP server settings", 0, logToggle);

        LinearLayout spoiler = new LinearLayout(ctx);
        spoiler.setOrientation(LinearLayout.VERTICAL);
        spoiler.setVisibility(View.GONE);

        server = field(spoiler, "Server", "host or host:port", serverValue,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, false);
        login = field(spoiler, "Login", null, loginValue, InputType.TYPE_CLASS_TEXT, false);
        pass = field(spoiler, "Password", null, passwordValue,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, true);

        advancedBtn = button(content, "SIP settings", v -> {
            boolean show = spoiler.getVisibility() == View.GONE;
            spoiler.setVisibility(show ? View.VISIBLE : View.GONE);
            advancedBtn.setIconResource(show ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        });
        advancedBtn.setIconResource(R.drawable.ic_expand_more);
        advancedBtn.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_END);

        content.addView(spoiler);

        connect = button(content, "Connect", v -> connectClicked());
        disconnect = button(content, "Disconnect", v -> events.onDisconnect());
        button(content, "Refers", v -> events.onRefers());
        status = body(content, dp(8));

        content.addView(logPanel, row(dp(8)));
    }

    @Override
    public MaterialCardView view() {
        return root;
    }

    @Override
    public TextInputEditText serverField() {
        return server;
    }

    @Override
    public TextInputEditText loginField() {
        return login;
    }

    @Override
    public TextInputEditText passwordField() {
        return pass;
    }

    @Override
    public void setStatus(String text) {
        status.setText(text);
    }

    @Override
    public void render(boolean fieldsEnabled, boolean connectEnabled, boolean disconnectEnabled,
                       String statusText) {
        setEnabled(server, fieldsEnabled);
        setEnabled(login, fieldsEnabled);
        setEnabled(pass, fieldsEnabled);
        status.setText(statusText);
        connect.setEnabled(connectEnabled);
        disconnect.setEnabled(disconnectEnabled);
    }

    private void connectClicked() {
        String s = text(server).trim();
        int port = 5060;
        int c = s.lastIndexOf(':');
        if (c > 0) {
            try {
                port = Integer.parseInt(s.substring(c + 1));
                s = s.substring(0, c);
            } catch (NumberFormatException e) {
                status.setText("Invalid port");
                return;
            }
        }
        if (s.isEmpty() || text(login).trim().isEmpty()) {
            status.setText("Specify server and login");
            return;
        }
        events.onConnect(s, port, text(login).trim(), text(pass));
    }

    private static void setEnabled(TextInputEditText field, boolean enabled) {
        field.setEnabled(enabled);
        field.setFocusable(enabled);
        field.setFocusableInTouchMode(enabled);
    }

    private static String text(TextInputEditText e) {
        return e.getText() == null ? "" : e.getText().toString();
    }

    private int dp(int v) {
        return UiKit.dp(ctx, v);
    }
}
