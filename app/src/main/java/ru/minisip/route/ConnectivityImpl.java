package ru.minisip.route;

import ru.minisip.call.CallSession;
import ru.minisip.net.Udp;
import ru.minisip.sip.SipRegistration;

final class ConnectivityImpl implements Connectivity {

    private final SipRegistration registration;
    private final CallSession calls;
    private final Udp sipUdp, rtpUdp;      // SIP and RTP sockets: bound to VPN interface
    private final Runnable onChanged;

    ConnectivityImpl(SipRegistration registration, CallSession calls,
                     Udp sipUdp, Udp rtpUdp, Runnable onChanged) {
        this.registration = registration;
        this.calls = calls;
        this.sipUdp = sipUdp;
        this.rtpUdp = rtpUdp;
        this.onChanged = onChanged;
    }

    @Override
    public void prepareRoute(boolean vpnUp) {
        if (!vpnUp) bind(null);              // no local VPN: strictly system network stack
    }

    @Override
    public void onNetworkAvailable(boolean vpnActive) {
        if (!registration.hasAccount() || vpnActive) return;
        calls.abort();
        registration.forceReregister();      // even if registration failed independently
        onChanged.run();
    }

    @Override
    public void onTunnelUp(String iface) {
        bind(iface);                         // SIP and RTP routed strictly through tunnel
        registration.reregister();
    }

    @Override
    public void onTunnelReconnecting() {
        bind(null);                          // local VPN is down: route SIP and RTP via system stack
        registration.reregisterAndResume();  // reopen via tunnel when VPN recovers
    }

    @Override
    public void onTunnelDown(boolean wasUp) {
        bind(null);                          // back to primary system stack
        if (wasUp) {
            calls.abort();                   // call over dropped tunnel cannot be preserved
            registration.reregister();
        }
    }

    @Override
    public void onTakeoverStarted() {
        calls.abort();
        registration.disconnect();
    }

    @Override
    public void onTakeoverFinished() {
        bind(null);
        sipUdp.close();
        rtpUdp.close();
    }

    @Override
    public void onChanged() {
        onChanged.run();
    }

    private void bind(String iface) {
        sipUdp.bind(iface);
        rtpUdp.bind(iface);
    }
}
