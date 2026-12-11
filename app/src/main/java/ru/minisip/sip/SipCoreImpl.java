package ru.minisip.sip;

import java.security.SecureRandom;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import ru.minisip.log.LogSink;
import ru.minisip.media.Media;
import ru.minisip.net.Udp;

/**
 * Orchestrator of the Rust SIP core. It owns the "sip" thread, the clock and
 * the timer; all protocol logic (RFC 3261 sections 10, 13, 15, 17, 22 and
 * RFC 3515) lives in libsip_jni.so. The core is not thread-safe, so every
 * native call is made from the single "sip" thread; other threads only post.
 */
final class SipCoreImpl implements Sip {

    /** One native command; {@code false} means the core refused it. */
    private interface Command {
        boolean run(long handle, long now);
    }

    private final Udp udp;
    private final Media media;
    private final ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "sip");
        t.setDaemon(true);
        return t;
    });
    /** Origin of the monotonic clock handed to the core (never negative). */
    private final long t0 = System.nanoTime();
    private volatile Listener lis = new Listener() {
    };
    private volatile LogSink sink = s -> {
    };
    /** Forwards core log lines to the current sink; resolved by name from native code. */
    private final LogSink logger = new LogSink() {
        @Override
        public void log(String line) {
            sink.log(line);
        }
    };
    /** Maps core events to {@link Listener}; resolved by name from native code. */
    private final SipEvents events = new SipEvents() {
        @Override
        public void onEvent(int kind, int code) {
            Listener l = lis;
            switch (kind) {
                case SipNative.EV_REGISTER: l.onRegister(code); break;
                case SipNative.EV_INVITE: l.onInvite(code); break;
                case SipNative.EV_BYE: l.onBye(code); break;
                case SipNative.EV_REMOTE_BYE: l.onRemoteBye(code); break;
                case SipNative.EV_CANCEL: l.onCancel(code); break;
                case SipNative.EV_REFER: l.onRefer(code); break;
                case SipNative.EV_NOTIFY: l.onNotify(code); break;
                default: break;
            }
        }
    };
    // The fields below are touched on the "sip" thread only.
    private long handle;
    private ScheduledFuture<?> timer;

    SipCoreImpl(Udp udp, Media media) {
        this.udp = udp;
        this.media = media;
    }

    @Override
    public void setListener(Listener l) {
        lis = l;
    }

    @Override
    public void setLogSink(LogSink s) {
        sink = s == null ? x -> {
        } : s;
    }

    @Override
    public void register(String host, int port, String user, String password) {
        post("register", (h, now) -> SipNative.nativeRegister(h, now, host, port, user, password));
    }

    @Override
    public void unregister() {
        post("unregister", SipNative::nativeUnregister);
    }

    @Override
    public void call(String number) {
        String n = number == null ? "" : number;
        post("call", (h, now) -> SipNative.nativeCall(h, now, n));
    }

    @Override
    public void transfer(String target) {
        String t = target == null ? "" : target;
        post("transfer", (h, now) -> SipNative.nativeTransfer(h, now, t));
    }

    @Override
    public void hangup() {
        post("hangup", SipNative::nativeHangup);
    }

    // ----------------------------------------------------------------- engine

    private long now() {
        return (System.nanoTime() - t0) / 1_000_000L;
    }

    /** Creates the native core on first use, on the "sip" thread. */
    private boolean open() {
        if (handle != 0) return true;
        UdpTransport transport = new UdpTransport(udp, this::onPacket);
        handle = SipNative.nativeCreate(transport, media, new SecureRandom(), logger, events);
        if (handle == 0) sink.log("sip core: create failed");
        return handle != 0;
    }

    /** Called on the Udp receiver thread: hop to the "sip" thread. */
    private void onPacket(byte[] data, String host, int port) {
        post("packet", (h, now) -> SipNative.nativePacket(h, now, data, host, port));
    }

    /** Runs a command on the "sip" thread, then re-arms the timer. */
    private void post(String what, Command c) {
        ex.execute(() -> {
            try {
                if (open() && !c.run(handle, now())) sink.log("sip core refused " + what);
                arm();
            } catch (RuntimeException | LinkageError e) {
                // LinkageError: libsip_jni.so missing or ABI not packaged.
                sink.log("sip " + what + " failed: " + e);
            }
        });
    }

    /**
     * Sleeps until the core's next deadline (retransmission timers, RFC 3261
     * section 17.1.1.2, registration refresh, section 10.2.4). Any command or
     * packet can move the deadline, so it is re-read after each of them.
     */
    private void arm() {
        if (timer != null) timer.cancel(false);
        timer = null;
        long d = SipNative.nativeNextDeadline(handle);
        if (d < 0) return;
        timer = ex.schedule(this::onTimer, Math.max(0, d - now()), TimeUnit.MILLISECONDS);
    }

    private void onTimer() {
        try {
            SipNative.nativePoll(handle, now());
            arm();
        } catch (RuntimeException | LinkageError e) {
            sink.log("sip timer failed: " + e);
        }
    }
}
