package ru.minisip.app.settings;

import android.content.Context;
import android.view.View;

/**
 * Dialer panel: phone number field with call, microphone and speaker buttons.
 */
public interface Dialer {

    interface Events {
        void onCallClick();

        void onMuteClick();

        void onSpeakerClick();
    }

    static Dialer create(Context ctx, Events events) {
        return new DialerView(ctx, events);
    }

    View view();

    /** Entered number as is, never null. */
    String number();

    void setNumber(String value);

    /**
     * @param inCall       shows the call button as "end call"
     * @param audioEnabled enables the microphone and speaker buttons
     */
    void render(boolean numberEnabled, boolean callEnabled, boolean inCall,
                boolean audioEnabled, boolean muted, boolean speaker);

    /** Cancels pending delayed actions; call when the view is destroyed. */
    void release();
}
