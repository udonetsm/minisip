package ru.minisip.vpn;

/**
 * Tracks path recovery attempts as a single series.
 */
final class HealSeries {
    private int series;
    private int attempts;
    private boolean active;
    private long startedAt;
    private long lastAttemptAt;
    private long lastAcceptedAt;

    synchronized void reset() {
        if (active || attempts != 0) {
            series++;
        }
        active = false;
        attempts = 0;
        startedAt = 0;
        lastAttemptAt = 0;
        lastAcceptedAt = 0;
    }

    synchronized void normalize(long now, long staleMs) {
        if (active && now - lastAcceptedAt > staleMs) {
            reset();
        }
    }

    synchronized int register(long now, long minGapMs, long staleMs) {
        normalize(now, staleMs);
        if (!active) {
            series++;
            active = true;
            attempts = 1;
            startedAt = now;
            lastAttemptAt = now;
            lastAcceptedAt = now;
            return 1;
        }
        if (now - lastAttemptAt < minGapMs) {
            return 0;
        }
        attempts++;
        lastAttemptAt = now;
        lastAcceptedAt = now;
        return attempts;
    }

    synchronized boolean isActive() {
        return active;
    }

    synchronized int series() {
        return series;
    }

    synchronized boolean isCurrent(int expectedSeries) {
        return active && series == expectedSeries;
    }

    synchronized int attempts() {
        return attempts;
    }

    /**
     * Returns the age of the given series, or -1 if it is not the current active one.
     */
    synchronized long elapsed(int expectedSeries, long now) {
        return isCurrent(expectedSeries) ? now - startedAt : -1;
    }

    synchronized long lastAttemptAge(long now) {
        return active ? now - lastAttemptAt : 0;
    }

    synchronized boolean isExpired(int expectedSeries, long now, long staleMs, long giveUpMs) {
        normalize(now, staleMs);
        if (!isCurrent(expectedSeries)) {
            return false;
        }
        return now - startedAt >= giveUpMs;
    }
}
