package ru.minisip.route;

import ru.minisip.call.CallSession;
import ru.minisip.net.Udp;
import ru.minisip.sip.SipRegistration;
import ru.minisip.vpn.VpnSession;

/** Keeps SIP, calls and sockets aligned with the current network route. Main thread only. */
public interface Connectivity extends VpnSession.Events {

    static Connectivity create(SipRegistration registration, CallSession calls,
                               Udp sipUdp, Udp rtpUdp, Runnable onChanged) {
        return new ConnectivityImpl(registration, calls, sipUdp, rtpUdp, onChanged);
    }

    /** Binds the sockets before a SIP connection. */
    void prepareRoute(boolean vpnUp);

    /** The system default network has changed. */
    void onNetworkAvailable(boolean vpnActive);
}
