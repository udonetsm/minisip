package ru.minisip.vpn;

final class VpnStatsImpl implements VpnStats {

    private static final int MAX = 32767;
    private int lossCount;
    private int lossTotal;           // Loss denominator: fixed at the time of loss event
    private int reconnectCount;

    @Override
    public void setLoss(int lost, int total) {
        lossCount = Math.min(lost, MAX);
        lossTotal = total;
    }

    @Override
    public int lossCount() {
        return lossCount;
    }

    @Override
    public void countReconnect() {
        reconnectCount = Math.min(reconnectCount + 1, MAX);
    }

    @Override
    public void reset() {
        lossCount = 0;
        lossTotal = 0;
        reconnectCount = 0;
    }

    @Override
    public String connectedStatus(String iface, String extra) {
        return "🟢 VPN: connected (" + iface + ")" + summary(extra);
    }

    @Override
    public String reconnectingStatus(int attempt, String reason, String extra) {
        String att = attempt > 99 ? ">99" : String.valueOf(attempt);
        boolean noNet = "waiting for network".equals(reason);
        return (noNet ? "🔴 VPN: no network, waiting" : "🟡 VPN: reconnecting (attempt " + att + ")")
                + summary(extra);
    }

    /** Loss | Recon and event statistics without reconnection (Mig | Heal | Silence | Kept). */
    private String summary(String extra) {
        int total = Math.max(lossCount, lossTotal);
        String s = " | Loss: " + cap99(lossCount) + "/" + cap99(total) + " | Recon: " + cap99(reconnectCount);
        return extra == null || extra.isEmpty() ? s : s + " | " + extra;
    }

    private static String cap99(int v) {
        return v > 99 ? "99+" : String.valueOf(v);
    }
}
