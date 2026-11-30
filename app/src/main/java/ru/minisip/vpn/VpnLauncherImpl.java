package ru.minisip.vpn;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.VpnService;

final class VpnLauncherImpl implements VpnLauncher {

    private static final int DEFAULT_PING_SEC = 5;
    private static final int MAX_PING_SEC = 9;
    private final Profiles profiles;
    private final Session session;

    VpnLauncherImpl(Profiles profiles, Session session) {
        this.profiles = profiles;
        this.session = session;
    }

    @Override
    public String toggle(Context ctx) {
        if (session.isActive()) {
            if (session.isInCall()) return "VPN: can't be turned off during a call";
            if (session.ownerPage() < 0) return "VPN: nothing to disconnect";
            session.stop(session.ownerPage());
            return null;
        }
        if (session.isInCall()) return "MiniSIP: call in progress";
        int page = session.ownerPage() >= 0 ? session.ownerPage() : profiles.savedPage(ctx);
        if (page < 0 || !profiles.isConfigured(ctx, page)) {
            page = profiles.firstConfigured(ctx);
        }
        if (page < 0) page = 0;
        return connect(ctx, page);
    }

    @Override
    public String connect(Context ctx, int page) {
        if (session.isActive()) return "VPN: already connected";
        if (session.isInCall()) return "MiniSIP: call in progress";
        if (page < 0 || !profiles.isConfigured(ctx, page)) return "VPN: page not configured";
        if (!session.mayUse(page)) return "MiniSIP: busy on another page";
        if (VpnService.prepare(ctx) != null) return "Open MiniSIP once to grant VPN permission";
        SharedPreferences p = profiles.open(ctx, page);
        session.start(page,
                p.getString("vpnServer", "").trim(),
                p.getString("vpnLogin", "").trim(),
                p.getString("vpnPass", ""),
                p.getString("vpnKey", ""),
                p.getString("vpnCa", ""),
                p.getString("vpnApps", ""),
                p.getString("vpnHealthcheck", "").trim(),
                pingInterval(p.getString("vpnPingInterval", "")));
        return null;
    }

    private static int pingInterval(String raw) {
        try {
            int sec = Integer.parseInt(raw.trim());
            return sec < DEFAULT_PING_SEC || sec > MAX_PING_SEC ? DEFAULT_PING_SEC : sec;
        } catch (NumberFormatException e) {
            return DEFAULT_PING_SEC;
        }
    }
}
