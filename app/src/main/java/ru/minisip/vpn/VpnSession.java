package ru.minisip.vpn;

import android.app.Activity;

import ru.minisip.log.LogSink;

/**
 * Owns the VPN session state. Commands and state getters are main-thread only;
 * Vpn.Listener callbacks may arrive on any thread.
 */
public interface VpnSession extends Vpn.Listener {

    /** Session transitions, delivered on the main thread. */
    interface Events {
        void onTunnelUp(String iface);

        void onTunnelReconnecting();

        void onTunnelDown(boolean wasUp);

        /** Another VPN took over: called before the tunnel is stopped. */
        void onTakeoverStarted();

        /** Another VPN took over: called after the tunnel is stopped. */
        void onTakeoverFinished();

        void onChanged();
    }

    static VpnSession create(Vpn vpn, LogSink log, Events events) {
        return new VpnSessionImpl(vpn, log, events);
    }

    boolean isUp();

    boolean isConnecting();

    boolean isActive();

    int attempts();

    String status();

    boolean consent(Activity activity, int requestCode);

    void connect(String host, String login, String password, String psk, String ca,
                 String apps, String healthcheckIp, int pingIntervalSec);

    void disconnect();

    /** Returns a user-facing message on failure, or null on success. */
    String reconnect();

    String dpd();

    boolean mobike();

    int lossCount();

    /** Shows an error status. error is display text without a status icon. */
    void showError(String error);

    void setStrict(boolean on);
}
