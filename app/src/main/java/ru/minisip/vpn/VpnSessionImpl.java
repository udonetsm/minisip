package ru.minisip.vpn;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import ru.minisip.log.LogSink;

final class VpnSessionImpl implements VpnSession {

    private static final int TICK_MS = 2000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final VpnStats stats = VpnStats.create();
    private final Vpn vpn;
    private final LogSink log;
    private final Events events;
    // modify only on the main thread
    private boolean up;
    private boolean connecting;
    private int attempts;
    private String iface = "tun0";
    private String status = "🔴 VPN: disconnected";
    private volatile String reason = "";

    /** While VPN is connected, periodically updates the status string every 2 seconds. */
    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            if (!up) return;
            // up remains true during reconnection to reflect connection state
            status = attempts == 0 ? connectedStatus() : reconStatus();
            events.onChanged();
            main.postDelayed(this, TICK_MS);
        }
    };

    VpnSessionImpl(Vpn vpn, LogSink log, Events events) {
        this.vpn = vpn;
        this.log = log;
        this.events = events;
    }

    @Override
    public boolean isUp() {
        return up;
    }

    @Override
    public boolean isConnecting() {
        return connecting;
    }

    @Override
    public boolean isActive() {
        return up || connecting;
    }

    @Override
    public int attempts() {
        return attempts;
    }

    @Override
    public String status() {
        return status;
    }

    @Override
    public boolean consent(Activity activity, int requestCode) {
        return vpn.consent(activity, requestCode);
    }

    @Override
    public void connect(String host, String login, String password, String psk, String ca,
                        String apps, String healthcheckIp, int pingIntervalSec) {
        connecting = true;
        status = "🟡 VPN: connecting...";
        events.onChanged();
        vpn.connect(host, login, password, psk, ca, apps, healthcheckIp, pingIntervalSec);
    }

    @Override
    public void disconnect() {
        attempts = 0;
        vpn.disconnect();
    }

    @Override
    public String reconnect() {
        if (!isActive()) return "VPN: not connected";
        vpn.reconnect();
        return null;
    }

    @Override
    public String dpd() {
        String s = vpn.dpdState();
        return s == null || s.isEmpty() ? "unknown" : s;
    }

    @Override
    public boolean mobike() {
        return vpn.mobike();
    }

    @Override
    public int lossCount() {
        return stats.lossCount();
    }

    @Override
    public void showError(String error) {
        attempts = 0;
        status = error.startsWith("🔴") || error.startsWith("🟡") || error.startsWith("🟢") ? error : "🔴 " + error;
        events.onChanged();
    }

    @Override
    public void setStrict(boolean on) {
        vpn.setStrict(on);
    }

    @Override
    public void onUp(String name) {
        main.post(() -> {
            iface = name;
            connecting = false;
            up = true;
            attempts = 0;                    // reset attempt counter to 0 on successful reconnect
            status = connectedStatus();
            main.removeCallbacks(statusTick);
            main.postDelayed(statusTick, TICK_MS);
            events.onTunnelUp(name);
            events.onChanged();
        });
    }

    @Override
    public void onReconnecting(String cause, int attempt) {
        main.post(() -> {
            if (!up) return;
            boolean newCycle = attempts == 0;             // new reconnection cycle
            attempts = attempt;
            if (newCycle) {
                stats.countReconnect();
            }
            reason = cause == null ? "" : cause;
            status = reconStatus();
            events.onTunnelReconnecting();
            events.onChanged();
        });
    }

    @Override
    public void onDown(String cause) {
        main.post(() -> {
            attempts = 0;                    // reset counter to 0 on VPN disconnect
            boolean isManual = cause != null && (cause.toLowerCase().contains("disconnected") || cause.toLowerCase().contains("user"));
            if (isManual) {
                stats.reset();
            }
            boolean isTakeover = cause != null &&
                    (cause.toLowerCase().contains("taken over") || cause.toLowerCase().contains("another vpn"));

            if (isTakeover) {
                events.onTakeoverStarted();
                markDown(cause);
                vpn.disconnect();
                events.onTakeoverFinished();
            } else {
                boolean wasUp = up;
                markDown(cause);
                events.onTunnelDown(wasUp);
            }
            events.onChanged();
        });
    }

    @Override
    public void onRekey(String info) {
        main.post(() -> {
            log.log(info);
            events.onChanged();
        });
    }

    @Override
    public void onPingLoss(int lostCount) {
        main.post(() -> {
            // update denominator together with numerator; reset (0) clears both
            stats.setLoss(lostCount, lostCount == 0 ? 0 : vpn.pingEvaluated());
            if (attempts > 0) {
                status = reconStatus();
                events.onChanged();
            } else if (up) {
                status = connectedStatus();
                events.onChanged();
            }
        });
    }

    private void markDown(String cause) {
        up = false;
        connecting = false;
        status = "🔴 VPN: disconnected (" + cause + ")";
    }

    private String connectedStatus() {
        return stats.connectedStatus(iface, vpn.extraStats());
    }

    private String reconStatus() {
        return stats.reconnectingStatus(attempts, reason, vpn.extraStats());
    }
}
