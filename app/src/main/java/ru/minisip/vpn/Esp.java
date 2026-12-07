package ru.minisip.vpn;

import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * ESP in tunnel mode for IPv4 (RFC 4303): a thin owner of the Rust SA pair (crate esp-jni).
 */
final class Esp {

    static {
        System.loadLibrary("esp_jni");
    }

    private final long spiOut, spiIn;
    // wrap/unwrap share the lock, close is exclusive: the handle is never used after free
    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private long handle;                      // 0 after close
    private String lastDrops = "";

    /**
     * Keying material of one direction is the encryption key, then the integrity key
     * (RFC 7296 section 2.17).
     */
    Esp(Crypto.Suite s, byte[] keymatOut, byte[] keymatIn, long spiOut, long spiIn) {
        this.spiOut = spiOut;
        this.spiIn = spiIn;
        this.handle = nativeNew(s.encr, s.bits, s.integ, keymatOut, keymatIn, spiOut, spiIn);
        if (handle == 0) throw new IllegalStateException("cannot create ESP SA");
    }

    private static native long nativeNew(int encr, int bits, int integ, byte[] keymatOut,
                                         byte[] keymatIn, long spiOut, long spiIn);

    private static native byte[] nativeWrap(long handle, byte[] ip, int n);

    private static native byte[] nativeUnwrap(long handle, byte[] packet, int n);

    private static native String nativeDrops(long handle);

    private static native void nativeClose(long handle);

    String drops() {
        lock.readLock().lock();
        try {
            return handle == 0 ? lastDrops : nativeDrops(handle);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Our outbound SPI (same as SPI_R of old SA, needed for INFORMATIONAL DELETE).
     */
    long spiOut() {
        return spiOut;
    }

    /**
     * Our inbound SPI (for logs and DELETE).
     */
    long spiIn() {
        return spiIn;
    }

    /**
     * Wraps IP packet b[0..n) into ESP packet. Returns null when sequence numbers are exhausted
     * or the SA is closed.
     */
    byte[] wrap(byte[] b, int n) {
        lock.readLock().lock();
        try {
            return handle == 0 ? null : nativeWrap(handle, b, n);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Unwraps ESP packet into IP packet. Returns null if invalid SPI, replay, authentication
     * error or the SA is closed.
     */
    byte[] unwrap(byte[] p, int n) {
        lock.readLock().lock();
        try {
            return handle == 0 ? null : nativeUnwrap(handle, p, n);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Frees the Rust memory; safe to call more than once.
     */
    void close() {
        lock.writeLock().lock();
        try {
            if (handle == 0) return;
            lastDrops = nativeDrops(handle);
            nativeClose(handle);
            handle = 0;
        } finally {
            lock.writeLock().unlock();
        }
    }
}
