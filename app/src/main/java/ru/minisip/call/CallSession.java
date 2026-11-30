package ru.minisip.call;

import ru.minisip.media.Media;
import ru.minisip.screen.Screen;
import ru.minisip.sip.Sip;

/** Owns the call lifecycle and audio controls. Main thread only. */
public interface CallSession {

    int IDLE = 0, CALLING = 1, TALK = 2;

    /** Call notifications for the upper level. */
    interface Events {
        void onLog(String line);

        void onStatus(String text);

        /** The call is starting: the state is already updated. */
        void onStarted();

        /** The call is ending: the state is already reset. */
        void onStopping();

        /** The call has ended: the proximity sensor is already released. */
        void onStopped();

        void onChanged();
    }

    static CallSession create(Sip sip, Media media, Screen screen, Events events) {
        return new CallSessionImpl(sip, media, screen, events);
    }

    int state();

    boolean isActive();

    /** Returns 0 outside a call. */
    long startMs();

    /** Returns an empty string outside a call. */
    String peer();

    void dial(String number, boolean registered);

    /** Hang up requested by the user. */
    void hangup();

    /** Drops an active call on a system request. */
    void abort();

    void transfer(String target);

    /** Status code of the current outgoing INVITE. */
    void inviteResult(int code, boolean registered);

    /** Final status code of a BYE sent by this client. */
    void byeResult(int code);

    /** The remote party ended the call; code is the response sent to its BYE. */
    void remoteBye(int code, boolean registered);

    /** Final status code of a CANCEL sent by this client. */
    void cancelResult(int code);

    /** Final REFER status code. */
    void referResult(int code);

    /** Transfer status code from NOTIFY; 200 and above ends the call. */
    void notifyResult(int code, boolean registered);

    void setSpeaker(boolean on);

    boolean isSpeakerOn();

    void setMute(boolean mute);

    boolean isMuted();
}
