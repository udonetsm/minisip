package ru.minisip.call;

import ru.minisip.media.Media;
import ru.minisip.screen.Screen;
import ru.minisip.sip.Sip;

final class CallSessionImpl implements CallSession {

    private final Sip sip;
    private final Media media;
    private final Screen screen;
    private final Events events;
    private int state = IDLE;
    private boolean speakerOn;          // source of truth for the call notification
    private long startMs;               // 0 outside a call; positive "when" for the chip timer
    private String peer = "";           // callee number shown on the call chip
    private boolean sipRegistered;      // last known registration state, used on local hang up

    CallSessionImpl(Sip sip, Media media, Screen screen, Events events) {
        this.sip = sip;
        this.media = media;
        this.screen = screen;
        this.events = events;
    }

    @Override
    public int state() {
        return state;
    }

    @Override
    public boolean isActive() {
        return state != IDLE;
    }

    @Override
    public long startMs() {
        return startMs;
    }

    @Override
    public String peer() {
        return peer;
    }

    @Override
    public void dial(String number, boolean registered) {
        if (isActive()) return;
        sipRegistered = registered;
        events.onLog("INVITE to=" + number);
        if (!registered) {
            events.onLog("INVITE code=503");
            events.onStatus("🔴 Error: no network");
            events.onChanged();
            return;
        }
        peer = number == null ? "" : number.trim();
        begin();
        sip.call(number);
    }

    @Override
    public void hangup() {
        if (isActive()) drop();
    }

    @Override
    public void abort() {
        if (isActive()) drop();
    }

    @Override
    public void transfer(String target) {
        if (state != TALK) return;
        String t = target == null ? "" : target.trim();
        if (t.isEmpty()) return;
        events.onLog("REFER to=" + t);
        sip.transfer(t);
    }

    @Override
    public void inviteResult(int code, boolean registered) {
        if (!isActive()) return;
        sipRegistered = registered;
        events.onLog("INVITE code=" + code);
        if (code >= 300) {
            finish("Ended: " + code, registered);
        } else if (state != CALLING) {
            return;
        } else if (code >= 200) {
            state = TALK;
            startMs = System.currentTimeMillis();
            events.onStatus("🟢 Connected | 🟢 Call in progress");
            events.onChanged();
        } else if (code == 180 || code == 183) {
            events.onStatus(registered ? "🟢 Connected | 🟡 Calling..." : "🟡 Calling...");
            events.onChanged();
        }
    }

    @Override
    public void byeResult(int code) {
        // a late response must not get into the history of a newer call
        if (!isActive()) events.onLog("BYE code=" + code);
    }

    @Override
    public void remoteBye(int code, boolean registered) {
        if (!isActive()) return;
        events.onLog("BYE received code=" + code);
        finish("Ended: remote party ended call", registered);
    }

    @Override
    public void cancelResult(int code) {
        // a late response must not get into the history of a newer call
        if (!isActive()) events.onLog("CANCEL code=" + code);
    }

    @Override
    public void referResult(int code) {
        if (isActive()) events.onLog("REFER code=" + code);
    }

    @Override
    public void notifyResult(int code, boolean registered) {
        if (!isActive()) return;
        events.onLog("NOTIFY code=" + code);
        if (code >= 300) {
            finish("Ended: transfer failed: " + code, registered);
        } else if (code >= 200) {
            finish("Ended: transferred", registered);
        }
    }

    @Override
    public void setSpeaker(boolean on) {
        speakerOn = on;
        media.setSpeaker(on);
        events.onChanged();
    }

    @Override
    public boolean isSpeakerOn() {
        return speakerOn;
    }

    @Override
    public void setMute(boolean mute) {
        media.setMute(mute);
        events.onChanged();
    }

    @Override
    public boolean isMuted() {
        return media.isMuted();
    }

    private void drop() {
        events.onLog(state == TALK ? "BYE sent" : "CANCEL sent");
        sip.hangup();
        finish("Ended", sipRegistered);
    }

    private void begin() {
        state = CALLING;
        events.onStatus("🟢 Connected | 🟡 Calling...");
        startMs = System.currentTimeMillis();
        events.onStarted();
        screen.start();
        events.onChanged();
    }

    private void finish(String text, boolean registered) {
        state = IDLE;
        startMs = 0L;
        peer = "";
        events.onStopping();
        events.onStatus(registered ? "🟢 Connected | 🔴 " + text : "🔴 " + text);
        screen.stop();
        events.onStopped();
        events.onChanged();
    }
}
