package ru.minisip.sip;

import ru.minisip.log.LogSink;
import ru.minisip.media.Media;
import ru.minisip.net.Udp;

/**
 * SIP client interface over UDP supporting registration, outgoing, and incoming calls.
 */
public interface Sip {

    static Sip create(Udp signalling, Media media) {
        return new SipCoreImpl(signalling, media);
    }

    void setListener(Listener l);

    /**
     * Sets debug log sink interface. Default is no-op.
     */
    default void setLogSink(LogSink sink) {
    }

    /**
     * Opens UDP socket and registers with SIP server, scheduling auto-renewal.
     */
    void register(String host, int port, String user, String password);

    /**
     * Unregisters from server and closes socket.
     */
    void unregister();

    void call(String number);

    /**
     * Initiates blind call transfer (REFER) to specified target.
     */
    void transfer(String target);

    /**
     * Cancels or terminates call according to active state.
     */
    void hangup();

    interface Listener {
        /** Final REGISTER status code. */
        default void onRegister(int code) {
        }

        /** Status code of the current outgoing INVITE. */
        default void onInvite(int code) {
        }

        /** Final status code of a BYE sent by this client. */
        default void onBye(int code) {
        }

        /** The remote party ended the current call; code is the response sent to its BYE. */
        default void onRemoteBye(int code) {
        }

        /** Final status code of a CANCEL sent by this client. */
        default void onCancel(int code) {
        }

        /** Final REFER status code. */
        default void onRefer(int code) {
        }

        /**
         * Transfer status code taken from the NOTIFY sipfrag body.
         * A final code (200 and above) also means that the call has ended.
         */
        default void onNotify(int code) {
        }
    }
}
