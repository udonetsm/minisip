package ru.minisip.vpn;

import android.content.Context;
import android.content.SharedPreferences;

/** Starts and toggles the VPN using stored page profiles. */
public interface VpnLauncher {

    /** Access to stored VPN profiles. */
    interface Profiles {
        int savedPage(Context ctx);

        boolean isConfigured(Context ctx, int page);

        int firstConfigured(Context ctx);

        SharedPreferences open(Context ctx, int page);
    }

    /** VPN session state and commands. */
    interface Session {
        boolean isActive();

        boolean isInCall();

        int ownerPage();

        boolean mayUse(int page);

        void start(int page, String host, String login, String password, String psk,
                   String ca, String apps, String healthcheck, int pingIntervalSec);

        void stop(int page);
    }

    static VpnLauncher create(Profiles profiles, Session session) {
        return new VpnLauncherImpl(profiles, session);
    }

    /** Returns a user-facing message on failure, or null on success. */
    String toggle(Context ctx);

    /** Returns a user-facing message on failure, or null on success. */
    String connect(Context ctx, int page);
}
