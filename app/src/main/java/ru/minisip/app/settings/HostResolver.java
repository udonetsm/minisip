package ru.minisip.app.settings;

import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.net.InetAddress;

/**
 * Resolves host names in the background.
 */
public final class HostResolver {

    public interface Callback {
        /** Called on the main thread; {@code ipv4} is null if no IPv4 address was resolved. */
        void onResolved(String ipv4);
    }

    private HostResolver() {
    }

    public static void resolveIpv4(String host, Callback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String resolved = null;
            try {
                for (InetAddress a : InetAddress.getAllByName(host)) {
                    if (a instanceof Inet4Address) {
                        resolved = a.getHostAddress();
                        break;
                    }
                }
            } catch (Exception ignored) {
            }
            final String result = resolved;
            main.post(() -> callback.onResolved(result));
        }).start();
    }
}
