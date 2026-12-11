package ru.minisip.sip;

import ru.minisip.net.Udp;

/**
 * Adapts {@link Udp} to the {@link SipTransport} contract of the Rust core.
 * Datagrams are handed to the owner through {@code in}; the owner decides on
 * which thread they are processed (RFC 3261 section 18.1.2).
 */
final class UdpTransport implements SipTransport {

    /** One received datagram. */
    interface Inbox {
        void onPacket(byte[] data, String host, int port);
    }

    private final Udp udp;
    private final Inbox in;

    UdpTransport(Udp udp, Inbox in) {
        this.udp = udp;
        this.in = in;
    }

    @Override
    public int open() {
        return udp.open(0, in::onPacket);
    }

    @Override
    public String localIp(String host, int port) {
        return udp.localIp(host, port);
    }

    @Override
    public String error() {
        return udp.error();
    }

    @Override
    public void send(byte[] data, String host, int port) {
        udp.send(data, host, port);
    }

    @Override
    public void close() {
        udp.close();
    }
}
