package ru.minisip.net;

import android.content.Context;

/** Watches the system default network. */
public interface NetworkWatcher {

    static NetworkWatcher create(Context ctx) {
        return new NetworkWatcherImpl(ctx);
    }

    /** The callback is invoked on a system thread. */
    void watch(Runnable onAvailable);
}
