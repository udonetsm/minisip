package ru.minisip.sip;

/**
 * Native contract of libsip_jni.so. Every method must be called from one
 * thread (the "sip" thread); {@code now} is a monotonic clock in ms
 * (SystemClock.elapsedRealtime()). Commands return false when refused.
 * Transport must be a SipTransport; media must offer open()I,
 * start(String,int,int)Z, stop()V (ru.minisip.media.Media); rng must be a
 * java.security.SecureRandom; sink offers log(String) (ru.minisip.log.LogSink);
 * events is a SipEvents or null.
 */
public final class SipNative {
    static {
        System.loadLibrary("sip_jni");
    }

    private SipNative() {
    }

    /** Event kinds of SipEvents.onEvent, same values as the Rust side. */
    public static final int EV_REGISTER = 0, EV_INVITE = 1, EV_BYE = 2, EV_REMOTE_BYE = 3,
            EV_CANCEL = 4, EV_REFER = 5, EV_NOTIFY = 6;
    /** nativeReregister modes. */
    public static final int RE_NORMAL = 0, RE_FORCE = 1, RE_RESUME = 2;

    /** Returns a handle, or 0 when an argument lacks a required method. */
    public static native long nativeCreate(Object transport, Object media, Object rng, Object sink, Object events);
    public static native boolean nativeDestroy(long h);

    public static native boolean nativeRegister(long h, long now, String host, int port, String user, String pass);
    public static native boolean nativeUnregister(long h, long now);
    public static native boolean nativeReregister(long h, long now, int mode);
    public static native boolean nativeCall(long h, long now, String number);
    public static native boolean nativeTransfer(long h, long now, String target);
    public static native boolean nativeHangup(long h, long now);

    public static native boolean nativePacket(long h, long now, byte[] data, String host, int port);
    public static native boolean nativePoll(long h, long now);
    /** Absolute ms for the next nativePoll, or -1 when nothing is pending. */
    public static native long nativeNextDeadline(long h);
    public static native String nativeStatus(long h);
}
