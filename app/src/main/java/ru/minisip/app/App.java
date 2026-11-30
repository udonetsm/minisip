package ru.minisip.app;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.content.Context;
import android.os.Looper;
import android.service.quicksettings.TileService;

import ru.minisip.call.CallSession;
import ru.minisip.dispatch.SipDispatcher;
import ru.minisip.event.Listeners;
import ru.minisip.log.LogBuffer;
import ru.minisip.log.LogStore;
import ru.minisip.media.Media;
import ru.minisip.net.NetworkWatcher;
import ru.minisip.net.Udp;
import ru.minisip.route.Connectivity;
import ru.minisip.screen.Screen;
import ru.minisip.session.PageOwner;
import ru.minisip.sip.Sip;
import ru.minisip.sip.SipRegistration;
import ru.minisip.update.Update;
import ru.minisip.vpn.Vpn;
import ru.minisip.vpn.VpnLauncher;
import ru.minisip.vpn.VpnSession;

/**
 * Composition root: the single place where component implementations are assembled.
 * All packages communicate exclusively via Udp, Media, Sip, Screen, and Vpn interfaces.
 */
public final class App extends Application {

    static final int IDLE = CallSession.IDLE, CALLING = CallSession.CALLING, TALK = CallSession.TALK;

    private final Handler main = new Handler(Looper.getMainLooper());
    // UI state; modify only on the main thread
    Runnable onChange;
    private final Listeners changeListeners = Listeners.create();

    void addChangeListener(Runnable r) {
        changeListeners.add(r);
    }

    void removeChangeListener(Runnable r) {
        changeListeners.remove(r);
    }

    boolean isCallActive() {
        return calls.isActive();
    }
    /**
     * Settings page that last managed the connection. SIP stack and VPN are shared app-wide,
     * so while an operation is active (VPN, registration, call), it is owned by one page while
     * other pages are blocked. The state variables above belong to this active page.
     */
    private final PageOwner pageOwner = PageOwner.create();
    private CallSession calls;
    private VpnSession session;
    private Connectivity connectivity;
    private LogBuffer vpnLog;              // VPN log: single instance per app, held in memory
    private LogBuffer callLog;             // Call log: Sip.Listener events and user actions
    private LogBuffer sipLog;              // SIP log: registration, calls, server responses
    private Update update;                 // Update checker and installer from GitHub Releases
    private LogBuffer updateLog;           // Update log: single instance per app
    private SipRegistration registration;
    private VpnLauncher vpnLauncher;

    /**
     * True if a call, PBX registration, or VPN session is currently active or connecting.
     */
    boolean busy() {
        return isCallActive() || registered() || connecting() || vpnActive();
    }

    /**
     * True if the specified settings page is allowed to control the connection.
     */
    boolean allowed(int page) {
        return pageOwner.allowed(page, busy());
    }

    int lastPage() {
        return pageOwner.page();
    }

    int state() {
        return calls.state();
    }

    boolean registered() {
        return registration.isRegistered();
    }

    boolean connecting() {
        return registration.isConnecting();
    }

    String status() {
        return registration.status();
    }

    boolean vpnUp() {
        return session.isUp();
    }

    boolean vpnConnecting() {
        return session.isConnecting();
    }

    boolean vpnActive() {
        return session.isActive();
    }

    int vpnAttempts() {
        return session.attempts();
    }

    String vpnStatus() {
        return session.status();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        vpnLauncher = VpnLauncher.create(vpnProfiles(), vpnSession());
        Udp sipUdp = Udp.create(this);
        Udp rtpUdp = Udp.create(this);
        Media media = Media.create(rtpUdp, this);
        Sip sip = Sip.create(sipUdp, media);
        registration = SipRegistration.create(sip);
        calls = CallSession.create(sip, media, Screen.create(this), callEvents());
        sip.setListener(SipDispatcher.create(registration, calls, sipEvents()));
        connectivity = Connectivity.create(registration, calls, sipUdp, rtpUdp, this::changed);
        Vpn vpn = Vpn.create(this);
        vpnLog = LogBuffer.create(500);
        vpn.setLogSink(vpnLog);
        session = VpnSession.create(vpn, vpnLog, connectivity);
        vpn.setListener(session);
        callLog = LogBuffer.create(500);
        LogStore.create(this).attach(callLog, "callLog");
        sipLog = LogBuffer.create(500);
        sip.setLogSink(sipLog);
        updateLog = LogBuffer.create(500);
        update = Update.create(this);
        update.setLogSink(updateLog);
        // system default network changed: reopen SIP socket
        NetworkWatcher.create(this).watch(
                () -> main.post(() -> connectivity.onNetworkAvailable(vpnActive())));
	StatusService.start(this);
    }

    /**
     * Ring buffer log for VPN displayed on the settings page.
     */
    LogBuffer vpnLog() {
        return vpnLog;
    }

    /**
     * Ring buffer log for Call events displayed on the settings page.
     */
    LogBuffer callLog() {
        return callLog;
    }

    /**
     * Ring buffer log for SIP server signaling displayed on the settings page.
     */
    LogBuffer sipLog() {
        return sipLog;
    }

    // ---------- UI commands (main thread) ----------

    /**
     * Ring buffer log for update checks and installations.
     */
    LogBuffer updateLog() {
        return updateLog;
    }

    /**
     * Update manager for GitHub Releases checks and installation.
     */
    Update update() {
        return update;
    }

    // ---------- VPN (main thread) ----------

    void connect(int page, String host, int port, String user, String pass) {
        if (!allowed(page)) return;
        pageOwner.claim(page);
        connectivity.prepareRoute(vpnUp());
        registration.connect(host, port, user, pass, this::changed);
    }

    void disconnect(int page) {
        if (pageOwner.page() != page) return;
        calls.hangup();
        registration.disconnect();
        changed();
    }

    /**
     * Toggles VPN from the Quick Settings tile without opening any activity.
     * Uses App.lastPage() (falls back to page 0 on a fresh install). Requires granted
     * VPN consent and a configured profile on that page. Returns a user-facing message
     * on failure, or null on success (the tile then reflects state via changed()).
     */
    String toggleVpnFromTile(Context ctx) {
        return vpnLauncher.toggle(ctx);
    }

    /**
     * Connects the VPN profile on the specified page. Returns a user-facing
     * message on failure, or null on success.
     */
    String connectVpnPage(Context ctx, int page) {
        return vpnLauncher.connect(ctx, page);
    }

    private VpnLauncher.Profiles vpnProfiles() {
        return new VpnLauncher.Profiles() {
            @Override
            public int savedPage(Context ctx) {
                return PageStore.vpnPage(ctx);
            }

            @Override
            public boolean isConfigured(Context ctx, int page) {
                return PageStore.vpnConfigured(ctx, page);
            }

            @Override
            public int firstConfigured(Context ctx) {
                return PageStore.firstConfiguredVpnPage(ctx);
            }

            @Override
            public SharedPreferences open(Context ctx, int page) {
                return PageStore.prefs(ctx, page);
            }
        };
    }

    private VpnLauncher.Session vpnSession() {
        return new VpnLauncher.Session() {
            @Override
            public boolean isActive() {
                return vpnActive();
            }

            @Override
            public boolean isInCall() {
                return isCallActive();
            }

            @Override
            public int ownerPage() {
                return lastPage();
            }

            @Override
            public boolean mayUse(int page) {
                return allowed(page);
            }

            @Override
            public void start(int page, String host, String login, String password, String psk,
                              String ca, String apps, String healthcheck, int pingIntervalSec) {
                vpnConnect(page, host, login, password, psk, ca, apps, healthcheck, pingIntervalSec);
            }

            @Override
            public void stop(int page) {
                vpnDisconnect(page);
            }
        };
    }

    /**
     * True if VPN permission is already granted; false if system dialog is shown.
     */
    boolean vpnConsent(Activity a, int requestCode) {
        return session.consent(a, requestCode);
    }

    void vpnConnect(int page, String host, String login, String password, String psk, String ca, String apps, String healthcheckIp, int pingIntervalSec) {
        if (isCallActive() || vpnActive() || !allowed(page)) return;
        pageOwner.claim(page);
        PageStore.setVpnPage(this, page);
        session.connect(host, login, password, psk, ca, apps, healthcheckIp, pingIntervalSec);
    }

    void vpnConnect(int page, String host, String login, String password, String psk, String ca, String apps, String healthcheckIp) {
        vpnConnect(page, host, login, password, psk, ca, apps, healthcheckIp, 5);
    }

    void vpnConnect(int page, String host, String login, String password, String psk, String ca, String apps) {
        vpnConnect(page, host, login, password, psk, ca, apps, null, 5);
    }

    void vpnDisconnect(int page) {
        if (pageOwner.page() != page) return;
        session.disconnect();
    }

    /**
     * Restarts the running VPN tunnel from scratch. Allowed during a call.
     * Returns a user-facing message on failure, or null on success.
     */
    String reconnectVpn() {
        return session.reconnect();
    }

    String vpnDpd() {
        return session.dpd();
    }

    boolean vpnMobike() {
        return session.mobike();
    }

    int getVpnLossCount() {
        return session.lossCount();
    }

    void vpnDenied(int page) {
        if (!allowed(page)) return;
        pageOwner.claim(page);
        session.showError("🔴 VPN: permission denied");
    }

    void vpnError(int page, String error) {
        if (!allowed(page)) return;
        pageOwner.claim(page);
        session.showError(error);
    }

    void dial(int page, String number) {
        if (isCallActive() || !allowed(page)) return;
        pageOwner.claim(page);
        calls.dial(number, registered());
    }

    /**
     * Sets audio output route: true for speakerphone, false for earpiece.
     */
    void setSpeaker(boolean on) {
        calls.setSpeaker(on);
    }

    boolean isSpeakerOn() {
        return calls.isSpeakerOn();
    }

    long callStartMs() {
        return calls.startMs();
    }

    String callPeer() {
        return calls.peer();
    }

    /**
     * Sets microphone mute state: true to mute, false to unmute.
     */
    void setMute(boolean mute) {
        calls.setMute(mute);
    }

    boolean isMuted() {
        return calls.isMuted();
    }

    void hangup(int page) {
        if (pageOwner.page() != page) return;
        calls.hangup();
    }

    /**
     * Blind transfers active call to target (username or SIP URI).
     */
    void transfer(int page, String target) {
        if (pageOwner.page() != page) return;
        calls.transfer(target);
    }

    /**
     * Connects call notifications to the foreground service, VPN, status line and log.
     */
    private CallSession.Events callEvents() {
        return new CallSession.Events() {
            @Override
            public void onLog(String line) {
                callLog.log(line);
            }

            @Override
            public void onStatus(String text) {
                registration.showStatus(text);
            }

            @Override
            public void onStarted() {
                session.setStrict(true);
                startForegroundService(new Intent(App.this, CallService.class));
            }

            @Override
            public void onStopping() {
                session.setStrict(false);
            }

            @Override
            public void onStopped() {
                stopService(new Intent(App.this, CallService.class));
            }

            @Override
            public void onChanged() {
                changed();
            }
        };
    }

    private void changed() {
        if (onChange != null) onChange.run();
        changeListeners.fire();
        TileService.requestListeningState(this, new ComponentName(this, VpnTileService.class));
        StatusService.refresh(this);
    }

    private SipDispatcher.Events sipEvents() {
        return new SipDispatcher.Events() {
            @Override
            public void onLog(String line) {
                callLog.log(line);
            }

            @Override
            public void onChanged() {
                changed();
            }
        };
    }
}
