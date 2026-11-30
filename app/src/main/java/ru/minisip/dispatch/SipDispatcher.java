package ru.minisip.dispatch;

import ru.minisip.call.CallSession;
import ru.minisip.sip.Sip;
import ru.minisip.sip.SipRegistration;

/** Delivers SIP events to registration and calls on the main thread. */
public interface SipDispatcher extends Sip.Listener {

    /** Notifications for the upper level, delivered on the main thread. */
    interface Events {
        void onLog(String line);

        void onChanged();
    }

    static SipDispatcher create(SipRegistration registration, CallSession calls, Events events) {
        return new SipDispatcherImpl(registration, calls, events);
    }
}
