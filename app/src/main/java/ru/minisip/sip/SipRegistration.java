package ru.minisip.sip;

/** Owns the SIP registration state and the shared status line. Main thread only. */
public interface SipRegistration {

    static SipRegistration create(Sip sip) {
        return new SipRegistrationImpl(sip);
    }

    boolean isRegistered();

    boolean isConnecting();

    boolean hasAccount();

    String status();

    void showStatus(String text);

    /** beforeSend runs after the state is updated and before the request is sent. */
    void connect(String host, int port, String user, String password, Runnable beforeSend);

    /** Forgets the account and unregisters. */
    void disconnect();

    /** Applies the final REGISTER status code. */
    void applyResult(int code);

    /** Registers again if the registration is active or waiting to be resumed. */
    void reregister();

    /** Registers again even if the previous registration has failed. */
    void forceReregister();

    /** Registers again now and once more on the next reregister() call. */
    void reregisterAndResume();
}
