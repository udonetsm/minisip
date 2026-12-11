package ru.minisip.sip;

/** UDP signalling socket required by sip-core (RFC 3261 section 18). */
public interface SipTransport {
    /** Opens a socket on an ephemeral port; returns the port or <= 0. */
    int open();

    /** Local address used to reach host:port, or null when unreachable. */
    String localIp(String host, int port);

    String error();

    void send(byte[] data, String host, int port);

    void close();
}
