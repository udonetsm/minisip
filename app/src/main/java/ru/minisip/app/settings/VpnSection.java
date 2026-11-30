package ru.minisip.app.settings;

import android.content.Context;
import android.view.View;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;

/**
 * IKEv2 VPN card: connection fields, app selection and connection buttons.
 */
public interface VpnSection {

    int SERVER = 0;
    int LOGIN = 1;
    int PASSWORD = 2;
    int KEY = 3;
    int CA = 4;
    int HEALTHCHECK = 5;
    int PING_INTERVAL = 6;
    int FIELD_COUNT = 7;

    interface Events {
        void onConnect();

        void onDisconnect();

        void onPickApps();
    }

    /**
     * @param values    initial field values indexed by the field constants
     * @param logToggle control shown in the card heading
     * @param logPanel  view shown at the bottom of the card
     */
    static VpnSection create(Context ctx, int cardTag, String[] values,
                             View logToggle, View logPanel, Events events) {
        return new VpnSectionView(ctx, cardTag, values, logToggle, logPanel, events);
    }

    MaterialCardView view();

    /** @param id one of the field constants */
    TextInputEditText field(int id);

    void setStatus(String text);

    /**
     * @param editable      enables the fields and the app selection button
     * @param extraApps     number of apps selected in addition to this one
     * @param activeDetails second line of the connect button while the VPN is up, otherwise null
     */
    void render(boolean editable, int extraApps, boolean connectEnabled, boolean disconnectEnabled,
                CharSequence status, String activeDetails);
}
