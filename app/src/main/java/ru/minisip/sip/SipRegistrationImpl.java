package ru.minisip.sip;

final class SipRegistrationImpl implements SipRegistration {

    private static final String CONNECTING_STATUS = "🟡 Connecting...";
    private final Sip sip;
    private String host, user, password;
    private int port;
    private boolean registered;
    private boolean connecting;
    private String status = "🔴 Disconnected";
    /** SIP was active when VPN dropped: reopen upon return (or final disconnect). */
    private boolean resume;

    SipRegistrationImpl(Sip sip) {
        this.sip = sip;
    }

    @Override
    public boolean isRegistered() {
        return registered;
    }

    @Override
    public boolean isConnecting() {
        return connecting;
    }

    @Override
    public boolean hasAccount() {
        return host != null;
    }

    @Override
    public String status() {
        return status;
    }

    @Override
    public void showStatus(String text) {
        status = text;
    }

    @Override
    public void connect(String host, int port, String user, String password, Runnable beforeSend) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.password = password;
        markConnecting();
        beforeSend.run();
        sip.register(host, port, user, password);
    }

    @Override
    public void disconnect() {
        host = null;
        resume = false;
        registered = false;
        connecting = false;
        status = "🔴 Disconnected";
        sip.unregister();
    }

    @Override
    public void applyResult(int code) {
        registered = code >= 200 && code < 300;
        connecting = false;
        status = registered ? "🟢 Connected" : "🔴 Error: " + code;
    }

    @Override
    public void reregister() {
        if (host == null || !(registered || connecting || resume)) return;
        resume = false;
        markConnecting();
        sip.register(host, port, user, password);
    }

    @Override
    public void forceReregister() {
        resume = true;
        reregister();
    }

    @Override
    public void reregisterAndResume() {
        if (host == null || !(registered || connecting)) return;
        reregister();
        resume = true;
    }

    private void markConnecting() {
        registered = false;
        connecting = true;
        status = CONNECTING_STATUS;
    }
}
