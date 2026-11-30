package ru.minisip.dispatch;

import android.os.Handler;
import android.os.Looper;

import ru.minisip.call.CallSession;
import ru.minisip.sip.SipRegistration;

final class SipDispatcherImpl implements SipDispatcher {

    private final Handler main = new Handler(Looper.getMainLooper());
    private final SipRegistration registration;
    private final CallSession calls;
    private final Events events;

    SipDispatcherImpl(SipRegistration registration, CallSession calls, Events events) {
        this.registration = registration;
        this.calls = calls;
        this.events = events;
    }

    @Override
    public void onRegister(int code) {
        main.post(() -> {
            registration.applyResult(code);
            boolean ok = registration.isRegistered();
            events.onLog("registered=" + ok + (ok ? "" : " (" + code + ")"));
            events.onChanged();
        });
    }

    @Override
    public void onInvite(int code) {
        main.post(() -> calls.inviteResult(code, registration.isRegistered()));
    }

    @Override
    public void onBye(int code) {
        main.post(() -> calls.byeResult(code));
    }

    @Override
    public void onRemoteBye(int code) {
        main.post(() -> calls.remoteBye(code, registration.isRegistered()));
    }

    @Override
    public void onCancel(int code) {
        main.post(() -> calls.cancelResult(code));
    }

    @Override
    public void onRefer(int code) {
        main.post(() -> calls.referResult(code));
    }

    @Override
    public void onNotify(int code) {
        main.post(() -> calls.notifyResult(code, registration.isRegistered()));
    }
}
