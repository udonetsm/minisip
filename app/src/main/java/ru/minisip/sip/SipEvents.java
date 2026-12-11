package ru.minisip.sip;

/** Events of the SIP core; kind is one of SipNative.EV_*. Runs on the sip thread. */
public interface SipEvents {
    void onEvent(int kind, int code);
}
