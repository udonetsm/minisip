package ru.minisip.vpn;

import android.util.Log;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Один сеанс VPN: рукопожатие IKEv2, интерфейс tun и перекачка пакетов tun <-> ESP/UDP 4500.
 * Потоки: "vpn" (рукопожатие, потом таймеры: keepalive, DPD), "vpn-rx" (сокет -> tun),
 * "vpn-tun" (tun -> сокет), "vpn-mobike" (смена пути при смене сети).
 * <p>
 * Два режима (поле strict, меняется на лету):
 * - strict (идёт звонок): watchdog рвёт туннель, если за wdMs после отправки не пришло
 * ни одного ESP. Нужен быстрый отклик для телефонии.
 * - обычный VPN (strict = false, звонка нет): watchdog сначала пробует MOBIKE-refresh, при повторе —
 * реконнект; обрыв по тишине определяется ещё и по deadMs.
 * VpnImpl держит PARTIAL_WAKE_LOCK всегда, пока VPN запущен: поток vpn-keep (NAT-keepalive)
 * должен работать и при выключенном экране.
 * В обоих режимах есть детектор сна: если поток таймеров не работал дольше 5 с (CPU спал),
 * тишина за это время не считается обрывом: таймеры пересчитываются, сразу идут keepalive и DPD.
 * <p>
 * Правила живучести:
 * - сбой отправки UDP (нет сети) — это потеря пакета, а не обрыв (sendQuiet);
 * - пока сети нет (setOnline(false)), счётчики тишины стоят; когда она вернулась — сразу проверка;
 * - при смене сети с MOBIKE (RFC 4555) меняется только сокет, IKE SA, ESP и tun остаются.
 */
final class Tunnel {

    static final int MTU = 1400;
    /**
     * База экспоненциального retransmit IKE (RFC 7296 §2.4), совпадает с strongSwan.
     */
    static final double RTO_BASE = 1.8;
    /**
     * Сколько держим старый Esp для приёма после rekey (пока сервер не обработал наш DELETE).
     */
    static final long ESP_OLD_KEEP_MS = 10_000;
    /**
     * Таймаут ответа на наш CREATE_CHILD_SA.
     */
    static final long CHILD_REKEY_TIMEOUT_MS = 30_000;
    /**
     * Таймаут ответа на наш CREATE_CHILD_SA (IKE SA rekey).
     */
    static final long IKE_REKEY_TIMEOUT_MS = 30_000;
    /** How long a rekeyed IKE SA waits for its Delete to finish (RFC 7296 §2.8). */
    static final long OLD_SA_KEEP_MS = 60_000;
    static final long PROBE_GAP_MS = 10_000;
    /**
     * How long a heal series may run without ESP returning (MOBIKE) before the tunnel is recreated.
     */
    static final long HEAL_GIVE_UP_MS = 120_000;
    /**
     * Same as HEAL_GIVE_UP_MS, but without MOBIKE. Heal cannot switch the path: the server
     * does not accept a new socket for IKE and replies to the old port. The only lever is
     * recreating the tunnel, so the window is shorter to keep the PBX registration alive.
     */
    static final long HEAL_GIVE_UP_PLAIN_MS = 30_000;
    static final long HEAL_MIN_GAP_MS = 5_000;
    /**
     * A heal series with no accepted attempt for this long is stale and starts over.
     */
    static final long HEAL_SERIES_STALE_MS = 180_000;
    /**
     * Minimum age of a heal series before the probe may drop the tunnel.
     */
    static final long PROBE_SERIES_MIN_MS = 10_000;
    private static final int RX_BUF = 65535;
    private static final int PING_ID = 0x4D53;
    private static final String TAG = "MiniSIP-VPN";
    private final Tun tun;
    private final Vpn.Listener ev;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean probing = new AtomicBoolean();
    private final Object migLock = new Object();
    private final Object ikeLock = new Object();
    private final Object ikeActionsLock = new Object();
    private final Queue<Runnable> ikeActions = new ArrayDeque<>();
    /**
     * Отдельный поток NAT-keepalive: не зависит от online, DPD, watchdog и остального в timers().
     */
    private final Object keepLock = new Object();
    // configurable thresholds
    int ikePort = 500, natPort = 4500;
    int rto = 4000, tries = 5;
    int keepMs = 10000, dpdMs = 15000, deadMs = 30000;   // keepMs shorter than carrier UDP-NAT timeout
    /**
     * Child SA lifetime: 1 hr (strongSwan default, RFC 7296 §2.8.2).
     */
    int childLifetimeMs = 3_600_000;
    /**
     * IKE SA lifetime: 3 hr (strongSwan default, RFC 7296 §2.8).
     */
    int ikeLifetimeMs = 3 * 3_600_000;
    /**
     * Healthcheck ICMP/HTTP probe address.
     */
    String pingHost;
    volatile int pingEval;             // evaluated ping attempts count
    int pingMs = 2000, pingLoss = 5;   // consecutive ping losses before recovery/reconnect
    /**
     * Supervised mode flag: notify VpnImpl on reconnect.
     */
    boolean supervised;
    /**
     * Retryable failure flag.
     */
    volatile boolean retryable;
    /**
     * Strict mode: enabled only while a call is active (App.begin / App.finish).
     * In strict mode the watchdog treats any ESP silence as a failure and heals immediately.
     */
    volatile boolean strict;
    volatile Log log;
    volatile PathEvents pathEvents;
    private volatile long txPk, rxEsp, rxIke, txFail;
    private volatile String lastSendErr = "";
    private volatile long rxBad;
    private volatile String lastRxErr = "";
    private volatile boolean up;
    private volatile boolean online = true;
    private volatile boolean kick;
    private volatile long lastRx;
    /**
     * Timestamp of last received ESP packet from server.
     */
    private volatile long lastEspRx;
    /**
     * Timestamp of last received IKE message from server.
     */
    private volatile long lastIkeRx;
    /**
     * Current path recovery series: attempt count, start time and throttle state.
     */
    private final HealSeries healSeries = new HealSeries();
    private volatile long lastProbe;
    private volatile String[] probeArgs;                       // probe arguments
    private volatile int pongs;
    private volatile byte[] dpdReq;
    /**
     * Immediate DPD retransmission flag.
     */
    private volatile boolean dpdNow;
    // DPD state flags
    private volatile long dpdSentAt;
    private volatile int dpdOk, srvDpd;
    private volatile int dpdId = -1;
    private volatile int migId = -1;
    private volatile CountDownLatch migLatch;
    private volatile DatagramSocket sock;
    private volatile String iface;
    private byte[] pingSrc, pingDst;
    private InetAddress srv;
    private volatile Ike ike;
    private volatile Esp esp;
    /**
     * Старый Esp после rekey: принимаем пакеты, пока сервер не удалит старый SPI.
     */
    private volatile Esp espOld;
    private volatile long espOldAt;
    /**
     * Когда триггерить наш Child rekey; 0 — ждём ответа.
     */
    private volatile long childRekeyAt;
    private volatile long childRekeySentAt;
    private volatile int childRekeyFails;
    /**
     * Когда триггерить наш IKE SA rekey; 0 — ждём ответа.
     */
    private volatile long ikeRekeyAt;
    private volatile long ikeRekeySentAt;
    /** Our rekey or Child Delete in flight, resent as it is (RFC 7296 §2.1); guarded by ikeLock. */
    private byte[] ownReq;
    private long ownTxAt, ownWait;
    /** The Message ID of our Delete of the old Child SA, -1 if none (RFC 7296 §1.4.1); guarded by ikeLock. */
    private int childDelId = -1;
    private volatile long childDelAt;
    /** Our Delete of the rekeyed IKE SA, resent until answered (RFC 7296 §2.1); guarded by ikeLock. */
    private byte[] oldDel;
    private int oldDelId;
    private long oldDelTxAt, oldDelWait;
    /** When the IKE SA was rekeyed (RFC 7296 §2.8). */
    private volatile long oldSaAt;
    /** The last request over the rekeyed IKE SA and our response (RFC 7296 §2.1); guarded by ikeLock. */
    private byte[] oldPeerReq, oldPeerResp;
    /** The last request of the server and our response to it (RFC 7296 §2.1); guarded by ikeLock. */
    private byte[] peerReq, peerResp;
    private Thread main, rx, tx, kp;
    private volatile long keepSent, lastKeepAt;
    Tunnel(Tun tun, Vpn.Listener ev) {
        this.tun = tun;
        this.ev = ev;
    }

    /**
     * Jitter ±10% (RFC 7296 §2.8.1): rekey у двух пиров не должен совпадать.
     */
    private static long jitter(long base) {
        return base + (long) ((Crypto.RND.nextDouble() - 0.5) * 0.2 * base);
    }

    private static InetAddress resolve(String host) {
        try {
            for (InetAddress a : InetAddress.getAllByName(host)) {
                if (a instanceof Inet4Address) return a;
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static int checksum(byte[] b, int off, int len) {
        long s = 0;
        for (int i = 0; i < len; i += 2) {
            s += ((b[off + i] & 0xff) << 8) | (i + 1 < len ? b[off + i + 1] & 0xff : 0);
        }
        while ((s >> 16) != 0) s = (s & 0xffff) + (s >> 16);
        return (int) (~s & 0xffff);
    }

    private static void close(Esp e) {
        if (e != null) e.close();
    }

    private void pathHeal(String why) {
        PathEvents p = pathEvents;
        if (p != null) p.heal(why);
    }

    private void pathSilence(String why) {
        PathEvents p = pathEvents;
        if (p != null) p.silence(why);
    }

    /**
     * Фактический статус DPD для подписи на кнопке:
     * Pending — ещё нет результата (запрос не отправлен или ждём первого ответа);
     * Active — сервер ответил на наш DPD, значит DPD поддерживается;
     * Active|Incoming — плюс сервер сам присылает DPD-запросы;
     * Unavailable — остальные случаи (наш запрос висит без ответа 5 с и больше).
     */
    String dpdState() {
        long now = System.currentTimeMillis();
        if (dpdReq != null && now - dpdSentAt >= 5000) return "Unavailable";
        if (dpdOk > 0 || srvDpd > 0) return srvDpd > 0 ? "Active|Incoming" : "Active";
        return "Pending";
    }

    Vpn.Listener listener() {
        return ev;
    }

    void start(String host, String identity, String psk, String password, String ca, String apps) {
        main = new Thread(() -> run(host, identity, psk, password, ca, apps), "vpn");
        main.setDaemon(true);
        main.start();
    }

    String ip() {
        Ike k = ike;
        return k == null ? null : k.ip;
    }

    String iface() {
        return iface;
    }

    boolean isUp() {
        return up && !closed.get();
    }

    /**
     * Сервер согласовал MOBIKE: смену сети можно пережить без пересоздания туннеля.
     */
    boolean mobike() {
        Ike k = ike;
        return up && !closed.get() && k != null && k.mobike;
    }

    /**
     * Есть ли сеть под VPN. Пока нет — не считаем тишину обрывом. Когда вернулась — проверяем путь.
     */
    void setOnline(boolean on) {
        boolean was = online;
        online = on;
        if (!on && was) {
            healSeries.reset();
        }
        if (on && !was) {
            kick = true;
            wakeKeep();
        }
    }

    /**
     * Проверить путь сейчас: keepalive и DPD вне очереди.
     */
    void nudge() {
        kick = true;
        wakeKeep();
    }

    private void wakeKeep() {
        synchronized (keepLock) {
            keepLock.notifyAll();
        }
    }

    /**
     * NAT-keepalive (RFC 3948: один байт 0xFF на порт 4500) каждые keepMs. Безусловно: не смотрит на
     * online, DPD, watchdog, ping и migLatch. Сбой отправки — потеря пакета, следующий через keepMs.
     * setOnline(true), nudge() и пробуждение из сна будят поток для немедленной отправки.
     */
    private void keepLoop() {
        try {
            while (!closed.get()) {
                sendQuiet(new byte[]{(byte) 0xFF}, natPort);
                keepSent++;
                lastKeepAt = System.currentTimeMillis();
                synchronized (keepLock) {
                    keepLock.wait(Math.max(1000, keepMs));
                }
            }
        } catch (InterruptedException e) {
            // closed from outside
        } catch (RuntimeException e) {
            // keepalive loop error recovery
            if (!closed.get()) {
                kp = daemon(this::keepLoop, "vpn-keep");
            }
        }
    }

    /**
     * Final disconnect requested by user or system.
     */
    void stop(String reason) {
        finish(reason);
    }

    private void alive() throws IOException {
        if (closed.get()) {
            DatagramSocket s = sock;
            if (s != null) s.close();
            throw new IOException("disconnected");
        }
    }

    private void fail(String reason, boolean canRetry) {
        retryable = canRetry;
        finish(reason);
    }

    // ================= Handshake =================

    private void run(String host, String identity, String psk, String password, String ca, String apps) {
        try {
            srv = resolve(host);
            alive();
            if (srv == null) {
                fail("cannot resolve the server (IPv4 address needed)", true);
                return;
            }
            note("resolved " + host + " -> " + srv.getHostAddress());
            sock = new DatagramSocket();
            alive();
            if (!tun.protect(sock)) {
                fail("cannot take the transport socket out of the VPN", false);
                return;
            }
            probeArgs = new String[]{identity, psk, password, ca, host};
            ike = new Ike(identity, psk, password, ca, host);
            String bad = ike.check();
            if (bad != null) {
                fail(bad, false);
                return;
            }

            byte[] r = null;
            int rc = 1;
            for (int round = 0; round < 2 && rc == 1; round++) {
                byte[] request;
                // the handles of the handshake are used and freed under one lock,
                // a disconnect cannot free them in use (RFC 7296 §1.4.1)
                synchronized (ikeLock) {
                    alive();
                    request = ike.initRequest(srv.getAddress(), ikePort);
                }
                if (request == null) {
                    fail(ike.error, false);
                    return;
                }
                r = exchange(request, ikePort, false, 0);
                if (r == null) {
                    fail("server does not respond", true);
                    return;
                }
                synchronized (ikeLock) {
                    alive();
                    rc = ike.onInit(r); // RFC 7296 §1.2
                }
            }
            if (rc != 0) {
                fail(rc < 0 ? ike.error : "server keeps asking for a cookie", false);
                return;
            }
            note("IKE_SA_INIT done");
            byte[] req;
            synchronized (ikeLock) {
                alive();
                req = ike.authRequest(); // RFC 7296 §1.2
            }
            if (req == null) {
                fail(ike.error, false);
                return;
            }
            for (int round = 0; req != null && round < 8; round++) {
                int sentId = Ike.messageId(req);
                r = exchange(req, natPort, true, sentId);
                if (r == null) {
                    fail("server does not answer IKE_AUTH", true);
                    return;
                }
                String err;
                synchronized (ikeLock) {
                    alive();
                    err = ike.onAuth(r); // RFC 7296 §2.15
                    if (err == null) ike.acked(sentId);
                }
                if (err != null) {
                    fail(err, false);
                    return;
                }
                req = ike.next;
            }
            if (ike.esp == null) {
                fail("login did not finish", false);
                return;
            }
            note("IKE_AUTH done, ip=" + ike.ip);
            if (pingHost != null) {
                if (pingHost.isEmpty() || pingHost.equals("0")) {
                    pingHost = host;
                }
                pingSrc = InetAddress.getByName(ike.ip).getAddress();
                pingDst = InetAddress.getByName(pingHost).getAddress();
                if (pingSrc.length != 4 || pingDst.length != 4) pingHost = null;
            }
            alive();
            if (tun instanceof AndroidTun) ((AndroidTun) tun).transientFail = false;
            note("opening tun (mtu=" + MTU + ")");
            String name = tun.open(ike.ip, ike.dns, ike.routes, MTU, apps);
            if (name == null) {
                boolean isTransient = tun instanceof AndroidTun && ((AndroidTun) tun).transientFail;
                fail("cannot create the tun interface", isTransient);
                return;
            }
            note("tun " + name + " up");
            if (closed.get()) {
                tun.close();
                return;
            }
            iface = name;
            esp = ike.esp;
            sock.setSoTimeout(0);
            lastRx = System.currentTimeMillis();
            lastEspRx = lastRx;
            rx = daemon(this::rxLoop, "vpn-rx");
            tx = daemon(this::txLoop, "vpn-tun");
            kp = daemon(this::keepLoop, "vpn-keep");
            up = true;
            ev.onUp(name);
            childRekeyAt = System.currentTimeMillis() + jitter(childLifetimeMs);
            ikeRekeyAt = System.currentTimeMillis() + jitter(ikeLifetimeMs);
            timers();
        } catch (IOException | RuntimeException e) {
            retryable = true;
            lost(closed.get() ? "disconnected" : "network error: " + e.getMessage());
        }
    }

    private void note(String m) {
        Log l = log;
        if (l != null) l.d(m);
    }

    private byte[] exchange(byte[] req, int port, boolean marker, int id) throws IOException {
        byte[] buf = new byte[RX_BUF];
        double timeout = rto;
        for (int i = 0; i < tries; i++) {
            alive();
            send(req, port, marker);
            if (i > 0) {
                Log l = log;
                if (l != null)
                    l.d("retransmit #" + i + " (id=" + id + "): wait " + (long) timeout + "ms");
            }
            long end = System.currentTimeMillis() + (long) timeout;
            for (long left; (left = end - System.currentTimeMillis()) > 0; ) {
                sock.setSoTimeout((int) left);
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    sock.receive(p);
                } catch (SocketTimeoutException e) {
                    break;
                }
                byte[] d = Arrays.copyOf(buf, p.getLength());
                if (marker) {
                    if (d.length < 32 || Crypto.u32(d, 0) != 0) continue;
                    d = Arrays.copyOfRange(d, 4, d.length);
                }
                if (!p.getAddress().equals(srv) || d.length < 28 || (d[19] & 0x20) == 0
                        || Crypto.u32(d, 20) != id) {
                    continue;
                }
                return d;
            }
            timeout *= RTO_BASE;
        }
        return null;
    }

    private void send(byte[] msg, int port, boolean marker) throws IOException {
        byte[] d = marker ? Crypto.cat(new byte[4], msg) : msg;
        sock.send(new DatagramPacket(d, d.length, srv, port));
    }

    /**
     * Отправка, которая не рвёт туннель: нет сети — это обычная потеря UDP-пакета.
     */
    private void sendQuiet(byte[] d, int port) {
        DatagramSocket s = sock;
        if (s == null) return;
        try {
            s.send(new DatagramPacket(d, d.length, srv, port));
        } catch (IOException | RuntimeException e) {
            txFail++;
            lastSendErr = String.valueOf(e);
        }
    }

    private void sendQuietIke(byte[] msg) {
        sendQuiet(Crypto.cat(new byte[4], msg), natPort);
    }

    private void rxLoop() {
        byte[] buf = new byte[RX_BUF];
        long lastLog = System.currentTimeMillis();
        long lastRxEsp = 0;
        try {
            while (!closed.get()) {
                long now = System.currentTimeMillis();
                if (now - lastLog >= 10000) {
                    Log l = log;
                    if (l != null)
                        l.d("rxLoop alive: rxEsp=" + rxEsp + " (delta=" + (rxEsp - lastRxEsp)
                                + "), rxIke=" + rxIke + ", online=" + online);
                    lastLog = now;
                    lastRxEsp = rxEsp;
                }
                DatagramSocket s = sock;
                if (s == null || s.isClosed()) {
                    Thread.sleep(100);
                    continue;
                }
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (IOException e) {
                    if (closed.get()) return;
                    if (s != sock) continue;
                    if (s.isClosed()) {
                        lost("rxLoop: socket closed");
                        return;
                    }
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException ie) {
                        return;
                    }
                    continue;
                }
                try {
                    int n = p.getLength();
                    if (!p.getAddress().equals(srv) || n < 4) continue;
                    if (Crypto.u32(buf, 0) == 0) {
                        onIke(Arrays.copyOfRange(buf, 4, n));
                    } else {
                        byte[] ip = esp.unwrap(buf, n);
                        if (ip == null) {
                            Esp old = espOld;
                            if (old != null) ip = old.unwrap(buf, n);
                        }
                        if (ip != null) {
                            lastRx = System.currentTimeMillis();
                            lastEspRx = lastRx;
                            healSeries.reset();
                            rxEsp++;
                            if (pong(ip)) {
                                pongs++;
                                continue;
                            }
                            tun.write(ip, 0, ip.length);
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    // Malformed packet or tun.write error
                    if (closed.get()) return;
                    rxBad++;
                    lastRxErr = String.valueOf(e);
                }
            }
        } catch (InterruptedException e) {
            // Thread.sleep interrupted
        } catch (RuntimeException e) {
            lost("rxLoop: unexpected RuntimeException: " + e.getMessage());
        }
    }

    private void txLoop() {
        byte[] b = new byte[2048];
        try {
            while (!closed.get()) {
                int n = tun.read(b);
                if (n < 0) {
                    lost("tunnel interface closed");
                    break;
                }
                if (n < 20 || (b[0] >> 4) != 4) continue;
                byte[] pkt = esp.wrap(b, n);
                if (pkt == null) {
                    lost("ESP sequence exhausted");
                    break;
                }
                sendQuiet(pkt, natPort);
                txPk++;
            }
            lost("tunnel interface closed");
        } catch (IOException e) {
            lost(closed.get() ? "disconnected" : "txLoop: " + e.getMessage());
        } catch (RuntimeException e) {
            lost(closed.get() ? "disconnected" : "txLoop: " + e.getMessage());
        }
    }

    // ================= Active Mode =================

    /**
     * IKE message from server: response to our DPD/MOBIKE, server DPD, delete request, rekeying attempt.
     */
    private void onIke(byte[] m) {
        List<Runnable> actions = new ArrayList<>();
        synchronized (ikeLock) {
            onIkeLocked(m, actions);
            ikeActions.addAll(actions);
        }
        drainIkeActions();
    }

    /** True while a rekey or a Child Delete of ours has no response (RFC 7296 §2.3). */
    private boolean requestPending() {
        return ike.childRekeyPending() || ike.ikeRekeyPending() || childDelId >= 0;
    }

    /** Remembers a request for its retransmission (RFC 7296 §2.1). */
    private void keepRequest(byte[] request, long now) {
        ownReq = request;
        ownTxAt = now;
        ownWait = rto;
    }

    /** Forgets the rekeyed IKE SA and our Delete of it (RFC 7296 §2.8). */
    private void dropOldSa() {
        ike.closeOldSa();
        oldDel = null;
    }

    /**
     * A message over the rekeyed IKE SA (RFC 7296 §2.8, §2.18): the response to
     * our Delete, or a Delete or DPD request of the server (§1.4.1).
     */
    private void onOldSa(byte[] m, Ike.Rx x, List<Runnable> actions) {
        if (x.response) {
            if (oldDel != null && x.id == oldDelId && ike.oldAcked(x.id)) dropOldSa();
            return;
        }
        if (x.exch != Ike.INFO) return;
        boolean deleted = false;
        for (Ike.Pl p : x.pl) {
            // protocol 1 is the IKE SA (RFC 7296 §3.11)
            if (p.type == Ike.DELETE && p.body.length >= 4 && p.body[0] == 1) deleted = true;
        }
        byte[] response = ike.oldResponse(x.id);
        if (response == null) return;
        oldPeerReq = m.clone();
        oldPeerResp = response;
        actions.add(() -> sendQuietIke(response));
        if (deleted) dropOldSa();
    }

    /** Sends a response and saves it with its request (RFC 7296 §2.1). */
    private void reply(byte[] request, byte[] response, List<Runnable> actions) {
        peerReq = request.clone();
        peerResp = response;
        actions.add(() -> sendQuietIke(response));
    }

    private void drainIkeActions() {
        synchronized (ikeActionsLock) {
            while (true) {
                Runnable action;
                synchronized (ikeLock) {
                    action = ikeActions.poll();
                }
                if (action == null) return;
                action.run();
            }
        }
    }

    private void onIkeLocked(byte[] m, List<Runnable> actions) {
        // A retransmission has the same octets (RFC 7296 §2.1). It is matched
        // before `open`, which gives nothing for a repeated request.
        boolean current = peerReq != null && Arrays.equals(m, peerReq);
        if (current || (oldPeerReq != null && Arrays.equals(m, oldPeerReq))) {
            byte[] again = current ? peerResp : oldPeerResp;
            lastIkeRx = System.currentTimeMillis();
            actions.add(() -> sendQuietIke(again));
            return;
        }
        Ike.Rx x = ike.open(m);
        if (x == null) return;
        lastIkeRx = System.currentTimeMillis();
        // lastRx reflects only ESP: if server sends DPD but no ESP is moving, path is dead.
        rxIke++;
        Log l = log;
        if (l != null) l.d("IKE from server: exch=" + x.exch + " resp=" + x.response
                + " id=" + x.id + " payloads=" + x.pl.size() + (x.old ? " (old SA)" : ""));
        if (x.old) {
            // its Message IDs are not those of the new SA (RFC 7296 §2.18)
            onOldSa(m, x, actions);
            return;
        }
        if (x.response) {
            boolean childReply = ike.childRekeyPending() && x.id == ike.childRekeyId();
            boolean ikeReply = ike.ikeRekeyPending() && x.id == ike.ikeRekeyId();
            // The rekey calls of the crate mark their own response as answered
            // and reject one that is already marked (RFC 7296 §2.2).
            if (!childReply && !ikeReply && !ike.acked(x.id)) {
                // a stray or a repeated response (RFC 7296 §2.1)
                return;
            }
            if (childReply) {
                int mode0 = ike.childRekeyGroup();
                Esp ne = ike.onRekeyChildResponse(m);
                if (ne != null) {
                    Esp oe = esp;
                    esp = ne;
                    if (oe != null) {
                        close(espOld);
                        espOld = oe;
                        espOldAt = System.currentTimeMillis();
                        // the Delete of the old Child SA (RFC 7296 §1.4.1: the SPI of the inbound channel)
                        byte[] request = ike.infoRequest(Ike.items(false, Ike.spiBytes(oe.spiIn())));
                        if (request != null) {
                            byte[] del = Crypto.cat(new byte[4], request);
                            actions.add(() -> sendQuiet(del, natPort));
                            // it holds the window until answered (RFC 7296 §2.3)
                            childDelId = Ike.messageId(request);
                            childDelAt = System.currentTimeMillis();
                            keepRequest(del, childDelAt);
                        }
                        if (l != null) l.d("rekey Child done: newSpiOut=" + ne.spiOut()
                                + " oldSpiOut=" + oe.spiOut());
                        String event = "Child rekey done: spi " + oe.spiOut() + " -> " + ne.spiOut();
                        actions.add(() -> ev.onRekey(event));
                    }
                    childRekeyAt = System.currentTimeMillis() + jitter(childLifetimeMs);
                    childRekeyFails = 0;
                } else {
                    if (l != null) l.d("rekey Child failed: " + ike.error);
                    String event = "Child rekey failed: " + ike.error;
                    actions.add(() -> ev.onRekey(event));
                    ike.abortChildRekey();
                    // one increment per failure, as before, but the back-off is computed once
                    boolean regroup = ike.childRekeyGroup() != mode0 && childRekeyFails < 4;
                    long wait = regroup ? 100 : 30_000L << Math.min(childRekeyFails, 4);
                    childRekeyFails++;
                    childRekeyAt = System.currentTimeMillis() + wait;
                }
                return;
            }
            if (ikeReply) {
                // the Delete of the old IKE SA (RFC 7296 §2.8): the crate signs it
                // with the old keys, the old SA stays until the response
                byte[] del = ike.onRekeyIkeResponse(m);
                if (del != null) {
                    byte[] message = Crypto.cat(new byte[4], del);
                    actions.add(() -> sendQuiet(message, natPort));
                    // the window of the old SA is its own (RFC 7296 §2.3)
                    oldDel = message;
                    oldDelId = Ike.messageId(del);
                    oldSaAt = System.currentTimeMillis();
                    oldDelTxAt = oldSaAt;
                    oldDelWait = rto;
                    if (l != null) l.d("IKE rekey done: DELETE old SA sent");
                    actions.add(() -> ev.onRekey("IKE rekey done"));
                    ikeRekeyAt = System.currentTimeMillis() + jitter(ikeLifetimeMs);
                } else {
                    if (l != null) l.d("IKE rekey failed: " + ike.error);
                    String event = "IKE rekey failed: " + ike.error;
                    actions.add(() -> ev.onRekey(event));
                    ike.abortIkeRekey();
                    ikeRekeyAt = System.currentTimeMillis() + 30_000;
                }
                return;
            }
            if (x.id == childDelId) {
                // the old Child SA is closed on both sides (RFC 7296 §1.4.1)
                childDelId = -1;
                return;
            }
            if (x.id == dpdId && dpdReq != null) {
                dpdReq = null;
                dpdOk++;
                lastRx = System.currentTimeMillis();
            }
            CountDownLatch latch = migLatch;
            if (x.id == migId && latch != null) latch.countDown();
            return;
        }
        if (x.exch == Ike.CHILD && Ike.peekRekeyProto(x) == 1) {
            // ===== Inbound IKE SA rekey =====
            // A Child rekey or Delete in flight counts too: its response needs
            // this SA (RFC 7296 §2.25.2). So does an address update.
            if (requestPending() || migLatch != null) {
                // Collision: our request is in flight (RFC 7296 §2.8.1). The crate
                // cannot refuse the request yet, so the request is dropped.
                if (l != null) l.d("IKE rekey collision: keeping our IKE, dropping incoming");
                actions.add(() -> ev.onRekey("IKE rekey collision: keeping our IKE"));
                return;
            }
            Ike.IkeReply answer = ike.ikeRespond(m);
            if (answer == null) {
                if (l != null) l.d("incoming IKE rekey failed: " + ike.error);
                String event = "incoming IKE rekey failed: " + ike.error;
                actions.add(() -> ev.onRekey(event));
                return;
            }
            if (!answer.rekeyed) {
                // refused: the SA stays (RFC 7296 §3.10.1)
                reply(m, answer.response, actions);
                return;
            }
            // the request belongs to the old SA now (RFC 7296 §2.18)
            oldPeerReq = m.clone();
            oldPeerResp = answer.response;
            actions.add(() -> sendQuietIke(answer.response));
            // the server deletes the old SA, we wait for it (RFC 7296 §2.8)
            oldDel = null;
            oldSaAt = System.currentTimeMillis();
            // a DPD of the old SA is moot: the server is alive (RFC 7296 §2.4)
            dpdReq = null;
            if (l != null) l.d("incoming IKE rekey done (initiator flag now cleared), nextId=0");
            actions.add(() -> ev.onRekey("IKE rekey done (responder)"));
            ikeRekeyAt = System.currentTimeMillis() + jitter(ikeLifetimeMs);
            return;
        }
        if (x.exch == Ike.CHILD) {

            if (ike.childRekeyPending()) {
                // Collision: our rekey is in flight (RFC 7296 §2.8.1). The crate
                // cannot refuse the request yet, so the request is dropped.
                if (l != null) l.d("rekey collision: keeping our CHILD, dropping incoming");
                actions.add(() -> ev.onRekey("rekey collision: keeping our CHILD"));
                return;
            }
            Ike.Child rr = ike.childRespond(m);
            if (rr == null) {
                if (l != null) l.d("incoming rekey failed: " + ike.error);
                String event = "incoming rekey failed: " + ike.error;
                actions.add(() -> ev.onRekey(event));
                return;
            }
            reply(m, rr.response, actions);
            if (rr.esp == null) {
                // the peer refused the rekey (RFC 7296 §2.8.1)
                if (l != null) l.d("incoming rekey refused: " + ike.error);
                return;
            }
            Esp oe = esp;
            esp = rr.esp;
            if (oe != null) {
                close(espOld);
                espOld = oe;
                espOldAt = System.currentTimeMillis();
                if (l != null) l.d("incoming rekey done: newSpiIn=" + rr.esp.spiIn()
                        + " oldSpiIn=" + oe.spiIn());
                String event = "Child rekey done (responder): spi " + oe.spiIn() + " -> " + rr.esp.spiIn();
                actions.add(() -> ev.onRekey(event));
            }
            return;
        }
        if (x.exch != Ike.INFO) return;
        boolean gone = false;
        Esp curE = esp, oldE = espOld;
        long curOut = curE != null ? curE.spiOut() : ike.spiOut;
        long oldOut = oldE != null ? oldE.spiOut() : -1;
        List<byte[]> del = new ArrayList<>();
        for (Ike.Pl p : x.pl) {
            if (p.type != Ike.DELETE || p.body.length < 4) continue;
            int proto = p.body[0] & 0xff, size = p.body[1] & 0xff, cnt = Crypto.u16(p.body, 2);
            if (proto == 1) gone = true;
            for (int i = 0; proto == 3 && size == 4 && i < cnt && 4 + 4 * i + 4 <= p.body.length; i++) {
                long s = Crypto.u32(p.body, 4 + 4 * i);
                if (oldE != null && s == oldOut) {
                    // server closes old Child SA after rekey: respond Delete for inbound SPI (§1.4.1)
                    del.add(Ike.spiBytes(oldE.spiIn()));
                } else if (s == curOut) {
                    gone = true;
                }
            }
        }
        if (x.pl.isEmpty())
            srvDpd++;                    // empty INFORMATIONAL from server = server DPD
        byte[] response = ike.infoResponse(x.id, Ike.items(false, del.toArray(new byte[0][])));
        if (response != null) reply(m, response, actions);
        if (gone) actions.add(() -> lost("server closed the tunnel"));
    }

    /**
     * VPN worker thread post-connection timers: NAT-keepalive, DPD, optional ping, and watchdog.
     */
    private void timers() {
        long lastDpd = 0, lastPing = 0, lastStat = 0;
        long lastWatchdog = System.currentTimeMillis();
        long prevTick = lastWatchdog;
        long wdRx = rxEsp, wdTx = txPk, wdIke = rxIke, wdPendingSince = 0;
        int totalPingLoss = 0;
        long hangRx = rxEsp, hangTx = txPk, hangSince = 0;   // ping disabled: fallback for "IKE alive, no ESP"
        final long hangMs = 60000;
        final int hangPkts = 5;
        ev.onPingLoss(0);
        final long wdMs = 10000;   // default RFC watchdog
        final long sleepGapMs = 5000;
        final long graceMs = 15000;   // post-sleep grace period before deadMs timeout
        long graceUntil = 0;
        int tick = Math.max(50, Math.min(1000, keepMs / 4));
        if (pingHost != null) tick = Math.min(tick, Math.max(50, pingMs / 4));
        int missed = 0, seen = pongs, seq = 0;
        boolean pinged = false;
        try {
            while (!closed.get()) {
                Thread.sleep(tick);
                long now = System.currentTimeMillis();

                // ===== SLEEP DETECTOR: thread was paused longer than sleepGapMs (CPU slept) =====
                if (now - prevTick > sleepGapMs) {
                    Log l = log;
                    if (l != null)
                        l.d("resume after " + (now - prevTick) / 1000 + "s (strict=" + strict + ")");
                    sendQuiet(new byte[]{(byte) 0xFF}, natPort); // force NAT traversal refresh post-sleep
                    lastRx = Math.min(lastRx, now - dpdMs);   // start DPD immediately
                    healSeries.reset();
                    if (graceUntil <= now) graceUntil = now + graceMs;
                    dpdNow = true;
                    // time asleep is not silence of the server (RFC 7296 §2.4)
                    childRekeySentAt = now;
                    ikeRekeySentAt = now;
                    childDelAt = now;
                    oldSaAt = now;
                    wdRx = rxEsp;
                    wdTx = txPk;
                    wdIke = rxIke;
                    wdPendingSince = 0;
                    hangSince = 0;
                    hangRx = rxEsp;
                    hangTx = txPk;
                    lastWatchdog = now;
                    wakeKeep();                               // send keepalive immediately post-sleep
                    lastPing = now;
                }
                prevTick = now;

                // ===== WATCHDOG: packet sent but no responding ESP within wdMs =====
                if (now - lastWatchdog >= 2000) {
                    lastWatchdog = now;
                    long rxNow = rxEsp, txNow = txPk, ikeNow = rxIke;
                    boolean espOnly = pingHost != null;
                    boolean answered = rxNow != wdRx || (!espOnly && ikeNow != wdIke);
                    wdIke = ikeNow;
                    if (answered) {                   // response received
                        wdRx = rxNow;
                        wdTx = txNow;
                        wdPendingSince = 0;
                    } else if (txNow != wdTx) {       // sent new data, no response
                        wdTx = txNow;
                        if (wdPendingSince == 0) wdPendingSince = now;
                    }
                    if (!up || !online || migLatch != null)
                        wdPendingSince = 0;   // do not count during migration
                    if (!espOnly && up && online) {
                        if (rxNow != hangRx) {
                            hangRx = rxNow;
                            hangTx = txNow;
                            hangSince = 0;
                        } else if (hangSince == 0 && txNow - hangTx >= hangPkts) {
                            hangSince = now;
                        }
                        if (hangSince != 0 && now - hangSince >= hangMs) {
                            hangSince = 0;
                            hangTx = txNow;
                            Log hl = log;
                            if (hl != null)
                                hl.d("no ESP for " + hangMs / 1000 + "s while sending, IKE alive");
                            pathSilence("no ESP while IKE alive");
                            if (heal("no ESP replies while IKE answers") == HealResult.CLOSED) return;
                        }
                    } else {
                        hangSince = 0;
                        hangRx = rxNow;
                        hangTx = txNow;
                    }
                    if (wdPendingSince != 0 && now - wdPendingSince >= wdMs) {
                        Log l = log;
                        long silent = (now - wdPendingSince) / 1000;
                        wdPendingSince = 0;
                        if (strict || espOnly) {
                            if (l != null)
                                l.d("WATCHDOG(" + (strict ? "strict" : "soft") + "): no ESP back for "
                                        + silent + "s after send; " + esp.drops());
                            pathSilence("watchdog");
                            if (heal("no ESP replies while sending") == HealResult.CLOSED) return;
                        } else {
                            if (l != null)
                                l.d("WATCHDOG(soft): silence for " + silent + "s; start DPD");
                            lastRx = Math.min(lastRx, now - dpdMs);
                        }
                    }
                }

                // ================= STATISTICS =================
                if (now - lastStat >= 10000) {
                    lastStat = now;
                    Log l = log;
                    if (l != null) {
                        l.d("stats: txEsp=" + txPk + " rxEsp=" + rxEsp + " rxIke=" + rxIke
                                + " sendFail=" + txFail + (txFail > 0 ? " lastErr=" + lastSendErr : "")
                                + " idleRx=" + (now - lastRx) / 1000 + "s idleEsp=" + (now - lastEspRx) / 1000
                                + "s online=" + online
                                + " strict=" + strict
                                + " keepSent=" + keepSent + " lastKeep=" + (now - lastKeepAt) / 1000 + "s ago"
                                + " dpdPending=" + (dpdReq != null) + " rxBad=" + rxBad + (rxBad > 0 ? " lastRxErr=" + lastRxErr : "")
                                + " " + esp.drops());
                    }
                }

                // ================= NETWORK: if offline, wait =================
                if (!online) {
                    healSeries.reset();
                    lastRx = now;
                    dpdNow = true;
                    pinged = false;
                    // time offline is not silence of the server (RFC 7296 §2.4)
                    childRekeySentAt = now;
                    ikeRekeySentAt = now;
                    childDelAt = now;
                    oldSaAt = now;
                    continue;
                }

                // ================= NETWORK RETURNED: reset timers =================
                if (kick) {
                    kick = false;
                    dpdNow = true;
                    lastRx = Math.min(lastRx, now - dpdMs);
                }

                // KEEPALIVE runs in keepLoop() thread

                // ================= PING: healthcheck =================
                if (pingHost != null && now - lastPing >= pingMs) {
                    if (pinged) {
                        pingEval++;
                        if (pongs != seen || lastEspRx > lastPing) {   // ESP only
                            seen = pongs;
                            missed = 0;
                        } else {
                            missed++;
                            totalPingLoss++;
                            Vpn.Listener l = ev;
                            if (l != null) l.onPingLoss(totalPingLoss);
                        }
                    }
                    if (missed >= pingLoss && migLatch == null) {
                        missed = 0;
                        Log l = log;
                        if (l != null) l.d("ping healthcheck: " + pingLoss + " losses reached");
                        if (heal("ESP path dead (ping loss)") == HealResult.CLOSED) return;
                    }
                    byte[] ip = echo(++seq);
                    byte[] pkt = esp.wrap(ip, ip.length);
                    if (pkt == null) {
                        lost("ESP sequence exhausted");
                        return;
                    }
                    sendQuiet(pkt, natPort);
                    pinged = true;
                    lastPing = now;
                }

                // ================= DPD: Dead Peer Detection =================
                long idle = now - lastRx;

                if (idle >= deadMs && now >= graceUntil && now - lastIkeRx > deadMs) {
                    pathSilence("deadMs");
                    HealResult r = heal("server does not respond");
                    if (r == HealResult.CLOSED) return;
                    if (r != HealResult.THROTTLED) {
                        lastRx = now - dpdMs;
                        idle = dpdMs;
                    }
                }

                List<Runnable> actions = new ArrayList<>();
                synchronized (ikeLock) {
                    // one request of ours at a time (RFC 7296 §2.3)
                    if (dpdReq == null && !requestPending() && idle >= dpdMs && now - dpdSentAt >= dpdMs) {
                        dpdNow = false;
                        byte[] request = ike.dpdRequest();
                        if (request != null) {
                            dpdId = ike.dpdId();
                            dpdReq = Crypto.cat(new byte[4], request);
                        }
                        dpdSentAt = now;
                        lastDpd = 0;
                    }

                    byte[] d = dpdReq;
                    if (d != null && (dpdNow || now - lastDpd >= Math.max(100, dpdMs / 6))) {
                        dpdNow = false;
                        actions.add(() -> sendQuiet(d, natPort));
                        lastDpd = now;
                    }

                    // ===== Child SA rekey (RFC 7296 §2.8.2) =====
                    if (childRekeyAt > 0 && now >= childRekeyAt && up && online
                            && dpdReq == null && migLatch == null && !requestPending()) {
                        Esp cur = esp;
                        byte[] request = cur == null ? null : ike.childRekeyRequest(cur.spiIn());
                        if (request != null) {
                            int rid = ike.childRekeyId();
                            byte[] req = Crypto.cat(new byte[4], request);
                            actions.add(() -> sendQuiet(req, natPort));
                            keepRequest(req, now);
                            childRekeySentAt = now;
                            childRekeyAt = 0;
                            Log l = log;
                            if (l != null) l.d("rekey Child: sent id=" + rid);
                            String event = "Child rekey initiated: id=" + rid;
                            actions.add(() -> ev.onRekey(event));
                        }
                    }
                    if (espOld != null && now - espOldAt > ESP_OLD_KEEP_MS) {
                        close(espOld);
                        espOld = null;
                    }
                    Log l = log;
                    // ===== IKE SA rekey (RFC 7296 §2.8). No overlap with Child rekey =====
                    if (ikeRekeyAt > 0 && now >= ikeRekeyAt && up && online
                            && dpdReq == null && migLatch == null && !requestPending()) {
                        byte[] request = ike.ikeRekeyRequest();
                        if (request != null) {
                            int rid = ike.ikeRekeyId();
                            byte[] req = Crypto.cat(new byte[4], request);
                            actions.add(() -> sendQuiet(req, natPort));
                            keepRequest(req, now);
                            ikeRekeySentAt = now;
                            ikeRekeyAt = 0;
                            if (l != null) l.d("IKE rekey: sent id=" + rid);
                            String event = "IKE rekey initiated: id=" + rid;
                            actions.add(() -> ev.onRekey(event));
                        }
                    }
                    if (requestPending()) {
                        boolean ikeSa = ike.ikeRekeyPending();
                        long since = ikeSa ? ikeRekeySentAt
                                : ike.childRekeyPending() ? childRekeySentAt : childDelAt;
                        if (now - since > (ikeSa ? IKE_REKEY_TIMEOUT_MS : CHILD_REKEY_TIMEOUT_MS)) {
                            // an unanswered request means a dead IKE SA, a new
                            // Message ID must not follow it (RFC 7296 §2.4)
                            actions.add(() -> lost("server does not answer our request"));
                        } else if (online && now - ownTxAt >= ownWait) {
                            // the same octets, with a growing delay (RFC 7296 §2.1)
                            byte[] again = ownReq;
                            actions.add(() -> sendQuiet(again, natPort));
                            ownTxAt = now;
                            ownWait = (long) (ownWait * RTO_BASE);
                            if (l != null) l.d("request: retransmit");
                        }
                    }
                    if (ike.hasOldSa()) {
                        if (now - oldSaAt > OLD_SA_KEEP_MS) {
                            // the Delete never finished, the old SA is given up
                            // (RFC 7296 §2.4)
                            if (l != null) l.d("old IKE SA: timeout, closed");
                            dropOldSa();
                        } else if (oldDel != null && online && now - oldDelTxAt >= oldDelWait) {
                            // our Delete again, the same octets (RFC 7296 §2.1)
                            byte[] again = oldDel;
                            actions.add(() -> sendQuiet(again, natPort));
                            oldDelTxAt = now;
                            oldDelWait = (long) (oldDelWait * RTO_BASE);
                        }
                    }
                    ikeActions.addAll(actions);
                }
                drainIkeActions();
            }
        } catch (InterruptedException e) {
            // closed externally
        } catch (RuntimeException e) {
            lost(closed.get() ? "disconnected" : "internal error: " + e.getMessage());
        }
    }

    /**
     * Path recovery probe when ESP fails to return.
     */
    private void probePath(String why) {
        long now = System.currentTimeMillis();
        String[] a = probeArgs;
        if (a == null || now - lastProbe < PROBE_GAP_MS || !probing.compareAndSet(false, true))
            return;
        lastProbe = now;
        int expectedSeries = healSeries.series();
        daemon(() -> {
            DatagramSocket ps = null;
            Ike k = null;
            try {
                k = new Ike(a[0], a[1], a[2], a[3], a[4]);
                byte[] req = k.initRequest(srv.getAddress(), ikePort);
                if (req == null) return;
                ps = new DatagramSocket();
                if (!tun.protect(ps)) return;
                ps.setSoTimeout(3000);
                ps.send(new DatagramPacket(req, req.length, srv, ikePort));
                byte[] buf = new byte[2048];
                DatagramPacket rp = new DatagramPacket(buf, buf.length);
                ps.receive(rp);
                long t = System.currentTimeMillis();
                if (rp.getLength() >= 28 && srv.equals(rp.getAddress()) && !closed.get()
                        && migLatch == null
                        && healSeries.elapsed(expectedSeries, t) >= PROBE_SERIES_MIN_MS
                        && t - lastEspRx > deadMs) {
                    Log l = log;
                    if (l != null)
                        l.d(why + ": server answers a fresh IKE_SA_INIT, old path/SA is dead: reconnect");
                    lost(why + ": server reachable, old path dead");
                }
            } catch (IOException | RuntimeException ignored) {
                // no response
            } finally {
                if (ps != null) ps.close();
                if (k != null) k.close();
                probing.set(false);
            }
        }, "vpn-probe");
    }

    /**
     * Return status for {@link #heal(String)}.
     */
    private enum HealResult {
        CLOSED,
        THROTTLED,
        BUSY,
        STARTED
    }

    private HealResult heal(String why) {
        long now = System.currentTimeMillis();
        Log l = log;
        long giveUp = (ike != null && ike.mobike) ? HEAL_GIVE_UP_MS : HEAL_GIVE_UP_PLAIN_MS;

        if (migLatch != null) return HealResult.BUSY;

        healSeries.normalize(now, HEAL_SERIES_STALE_MS);
        int cur = healSeries.series();
        if (healSeries.isExpired(cur, now, HEAL_SERIES_STALE_MS, giveUp)) {
            if (l != null)
                l.d(why + ": heal series ran " + healSeries.elapsed(cur, now) / 1000
                        + "s without ESP (idleEsp " + (now - lastEspRx) / 1000 + "s): reconnect");
            lost(why);
            return HealResult.CLOSED;
        }

        int n = healSeries.register(now, HEAL_MIN_GAP_MS, HEAL_SERIES_STALE_MS);
        if (n == 0) {
            if (l != null) l.d(why + ": heal throttled (last attempt "
                    + healSeries.lastAttemptAge(now) + "ms ago)");
            return HealResult.THROTTLED;
        }
        if (n > 1) probePath(why);
        if (ike != null && ike.mobike) {
            if (l != null) l.d(why + ": trying MOBIKE refresh (heal #" + n + ")");
            pathHeal(why);
            int expectedSeries = healSeries.series();
            migrate(ok -> {
                if (l != null) l.d(why + ": MOBIKE refresh result ok=" + ok);
                if (!ok && healSeries.isExpired(expectedSeries,
                        System.currentTimeMillis(),
                        HEAL_SERIES_STALE_MS,
                        HEAL_GIVE_UP_MS)) {
                    lost(why + ": MOBIKE refresh failed");
                }
            });
            return HealResult.STARTED;
        }
        if (l != null)
            l.d(why + ": MOBIKE not negotiated, refreshing NAT on the same socket (heal #" + n + ")");
        pathHeal(why);
        wakeKeep();
        dpdNow = true;
        lastRx = Math.min(lastRx, now - dpdMs);   // start DPD immediately
        return HealResult.STARTED;
    }

    /**
     * Network change without recreating tunnel (RFC 4555).
     */
    void migrate(Done done) {
        Thread t = new Thread(() -> {
            boolean ok = doMigrate();
            if (!closed.get()) done.done(ok);
        }, "vpn-mobike");
        t.setDaemon(true);
        t.start();
    }

    private boolean doMigrate() {
        synchronized (migLock) {
            if (closed.get() || !up || ike == null || !ike.mobike) return false;
            CountDownLatch l = new CountDownLatch(1);
            try {
                DatagramSocket ns = new DatagramSocket();
                if (!tun.protect(ns)) {
                    ns.close();
                    return false;
                }
                DatagramSocket old = sock;
                sock = ns;                                    // subsequent ESP and keepalives use new socket
                if (old != null) old.close();                 // rxLoop picks up new socket
                for (int i = 0; i < 40 && !closed.get(); i++) {
                    byte[] pend = dpdReq;
                    synchronized (ikeLock) {
                        // our pending request goes first (RFC 7296 §2.3)
                        if (pend == null && requestPending()) pend = ownReq;
                    }
                    if (pend == null) break;
                    if (i % 10 == 0) sendQuiet(pend, natPort);
                    Thread.sleep(50);
                }
                byte[] req;
                synchronized (ikeLock) {
                    if (requestPending()) return false;
                    byte[] request = ike.mobikeUpdate(srv.getAddress(), natPort);
                    if (request == null) {
                        return false;
                    }
                    migId = ike.mobikeId();
                    migLatch = l;
                    req = Crypto.cat(new byte[4], request);
                    ikeActions.add(() -> sendQuiet(req, natPort));
                }
                drainIkeActions();
                for (int i = 0; i < 5 && !closed.get(); i++) {
                    if (i > 0) sendQuiet(req, natPort);
                    if (l.await(2000, TimeUnit.MILLISECONDS)) {
                        lastRx = System.currentTimeMillis();
                        dpdReq = null;
                        return true;
                    }
                }
                return false;
            } catch (IOException | RuntimeException e) {
                return false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } finally {
                migLatch = null;
            }
        }
    }

    // ================= MOBIKE =================

    private byte[] echo(int seq) {
        byte[] p = new byte[36];
        p[0] = 0x45;
        Crypto.put16(p, 2, p.length);
        Crypto.put16(p, 4, seq);
        Crypto.put16(p, 6, 0x4000);
        p[8] = 64;
        p[9] = 1;
        System.arraycopy(pingSrc, 0, p, 12, 4);
        System.arraycopy(pingDst, 0, p, 16, 4);
        Crypto.put16(p, 10, checksum(p, 0, 20));
        p[20] = 8;
        Crypto.put16(p, 24, PING_ID);
        Crypto.put16(p, 26, seq & 0xffff);
        Crypto.put32(p, 28, System.nanoTime() >>> 10);
        Crypto.put16(p, 22, checksum(p, 20, 16));
        return p;
    }

    private boolean pong(byte[] ip) {
        byte[] dst = pingDst;
        if (dst == null || ip.length < 28 || (ip[0] >> 4) != 4 || ip[9] != 1) return false;
        int ihl = (ip[0] & 0x0f) * 4;
        if (ihl < 20 || ip.length < ihl + 8 || ip[ihl] != 0 || Crypto.u16(ip, ihl + 4) != PING_ID)
            return false;
        for (int i = 0; i < 4; i++) {
            if (ip[12 + i] != dst[i]) return false;
        }
        return true;
    }

    // ================= ping =================

    private void finish(String reason) {
        end(reason, false);
    }

    /**
     * Connection drop handler.
     */
    private void lost(String reason) {
        if (closed.get()) return;
        if (!supervised || !up) {
            finish(reason);
            return;
        }
        end(reason, true);
    }

    /**
     * Requests server to delete IKE SA.
     */
    private void sendDelete() {
        Ike k = ike;
        if (k == null) return;
        List<byte[]> msgs = new ArrayList<>();
        try {
            synchronized (ikeLock) {
                if (!(up || k.esp != null || k.hasSa())) return;
                // the Delete of the IKE SA (RFC 7296 §1.4.1): the crate signs it
                // with the keys of the SA that it deletes
                byte[] request = k.deleteIkeSa();
                if (request != null) msgs.add(Crypto.cat(new byte[4], request));
            }
        } catch (RuntimeException e) {
            return;
        }
        for (byte[] m : msgs) sendQuiet(m, natPort);
        DatagramSocket ns = null;
        try {
            ns = new DatagramSocket();
            if (tun.protect(ns)) {
                for (byte[] m : msgs) ns.send(new DatagramPacket(m, m.length, srv, natPort));
            }
        } catch (IOException | RuntimeException ignored) {
        } finally {
            if (ns != null) ns.close();
        }
    }

    // ================= shutdown =================

    private void end(String reason, boolean retry) {
        if (!closed.compareAndSet(false, true)) return;
        android.util.Log.w(TAG, "Tunnel.end reason=" + reason + " retry=" + retry
                + " thread=" + Thread.currentThread().getName(), new Throwable());
        try {
            daemon(this::sendDelete, "vpn-delete").join(400);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        up = false;
        DatagramSocket s = sock;
        if (s != null) s.close();
        tun.close();
        // free the Rust SAs; closed is already set, so a null from wrap is harmless
        close(esp);
        close(espOld);
        Ike k = ike;
        if (k != null) {
            // another thread may be inside a call with the IKE SA: its handle is
            // freed only between such calls (RFC 7296 §1.4.1, closing of the SA)
            synchronized (ikeLock) {
                // read under the lock: the handshake sets it there (RFC 7296 §2.17)
                close(k.esp);
                k.close();
            }
        }
        for (Thread t : new Thread[]{main, rx, tx, kp}) {
            if (t != null && t != Thread.currentThread()) t.interrupt();
        }
        if (retry) {
            PathEvents p = pathEvents;
            if (p != null) p.dropped(reason);
        } else {
            ev.onDown(Vpn.DOWN_FAILED, reason);
        }
    }

    /**
     * Migration completion callback.
     */
    interface Done {
        void done(boolean ok);
    }

    /**
     * Diagnostics logger.
     */
    interface Log {
        void d(String s);
    }

    /**
     * Path recovery event callbacks.
     */
    interface PathEvents {
        void heal(String why);

        void silence(String why);

        /** A supervised tunnel that was up is lost; why is for logs only. */
        void dropped(String why);
    }
}

