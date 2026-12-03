package ru.minisip.vpn;

/** VPN loss and reconnection counters with status text formatting. */
public interface VpnStats {

    static VpnStats create() {
        return new VpnStatsImpl();
    }

    void setLoss(int lost, int total);

    int lossCount();

    void countReconnect();

    void reset();

    /** extra may be null or empty. */
    String connectedStatus(String iface, String extra);

    /** code is one of Vpn.RECON_*; extra may be null or empty. */
    String reconnectingStatus(int attempt, int code, String extra);
}
