package ru.minisip.app.settings;

/**
 * Parses and normalizes optional VPN connection settings.
 */
public final class VpnOptions {

    public static final int PING_OUT_OF_RANGE = -1;
    public static final int PING_NOT_A_NUMBER = -2;

    private static final int PING_DEFAULT_SEC = 5;
    private static final int PING_MIN_SEC = 5;
    private static final int PING_MAX_SEC = 9;

    private VpnOptions() {
    }

    /**
     * @param text trimmed ping interval; empty or 0 selects the default
     * @return interval in seconds, {@link #PING_OUT_OF_RANGE} or {@link #PING_NOT_A_NUMBER}
     */
    public static int pingSeconds(String text) {
        if (text.isEmpty()) return PING_DEFAULT_SEC;
        try {
            int parsed = Integer.parseInt(text);
            if (parsed >= PING_MIN_SEC && parsed <= PING_MAX_SEC) return parsed;
            return parsed == 0 ? PING_DEFAULT_SEC : PING_OUT_OF_RANGE;
        } catch (NumberFormatException e) {
            return PING_NOT_A_NUMBER;
        }
    }

    /** The healthcheck address, or the VPN server if it is empty or "0". Inputs are trimmed. */
    public static String healthcheckHost(String healthcheck, String server) {
        return healthcheck.isEmpty() || healthcheck.equals("0") ? server : healthcheck;
    }

    /** Checks the dotted-quad shape only; octet ranges are not validated. */
    public static boolean isIpv4(String s) {
        return s != null && s.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$");
    }
}
