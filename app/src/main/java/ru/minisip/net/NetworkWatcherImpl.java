package ru.minisip.net;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;

final class NetworkWatcherImpl implements NetworkWatcher {

    private final Context ctx;

    NetworkWatcherImpl(Context ctx) {
        this.ctx = ctx;
    }

    @Override
    public void watch(Runnable onAvailable) {
        try {
            ctx.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(
                    new ConnectivityManager.NetworkCallback() {
                        @Override
                        public void onAvailable(Network n) {
                            onAvailable.run();
                        }
                    });
        } catch (RuntimeException ignored) {
        }
    }
}
