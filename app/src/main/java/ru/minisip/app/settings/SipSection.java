package ru.minisip.app.settings;

import android.content.Context;
import android.view.View;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;

/**
 * SIP account card: server fields, connection buttons and status line.
 */
public interface SipSection {

    interface Events {
        /** Called with a validated address; {@code login} is trimmed. */
        void onConnect(String host, int port, String login, String password);

        void onDisconnect();

        void onRefers();
    }

    /**
     * @param logToggle control shown in the card heading
     * @param logPanel  view shown at the bottom of the card
     */
    static SipSection create(Context ctx, int cardTag, String server, String login, String password,
                             View logToggle, View logPanel, Events events) {
        return new SipSectionView(ctx, cardTag, server, login, password, logToggle, logPanel, events);
    }

    MaterialCardView view();

    TextInputEditText serverField();

    TextInputEditText loginField();

    TextInputEditText passwordField();

    void setStatus(String text);

    void render(boolean fieldsEnabled, boolean connectEnabled, boolean disconnectEnabled, String status);
}
