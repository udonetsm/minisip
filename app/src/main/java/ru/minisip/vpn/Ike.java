package ru.minisip.vpn;

import static ru.minisip.vpn.Crypto.cat;
import static ru.minisip.vpn.Crypto.u16;
import static ru.minisip.vpn.Crypto.u32;

import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * IKEv2 (RFC 7296) as a facade over the native crate.
 *
 * Java owns the sockets, the buffers and the order of the exchanges; the
 * native side owns the cryptography, the Message IDs and the state of the
 * SA. A handle is a pointer owned by one Java object: Java must not close a
 * handle while another call uses it, and must not use it afterwards.
 *
 * The stages are IKE_SA_INIT (RFC 7296, section 1.2), IKE_AUTH (section 1.2)
 * and the IKE SA that follows (section 1.4). One thread drives the handshake,
 * another one opens the incoming messages.
 */
final class Ike {

    // Payload types (RFC 7296, section 3.2).
    static final int SA = 33, KE = 34, IDI = 35, IDR = 36, CERT = 37, AUTH = 39, NONCE = 40,
            NOTIFY = 41, DELETE = 42, TSI = 44, TSR = 45, SK = 46, CP = 47, EAP = 48;

    // Exchange types (RFC 7296, section 3.1).
    static final int INIT = 34, AUTHEX = 35, CHILD = 36, INFO = 37;

    // Error notifications (RFC 7296, section 3.10.1).
    static final int N_NO_PROPOSAL = 14, N_INVALID_KE = 17, N_AUTH_FAILED = 24,
            N_NO_ADDITIONAL_SAS = 35, N_INTERNAL_ADDRESS = 36, N_TS_UNACCEPTABLE = 38,
            N_NAT_SRC = 16388, N_NAT_DST = 16389, N_COOKIE = 16390, N_REKEY_SA = 16393,
            N_SIG_HASHES = 16431;
    static final int N_MOBIKE_SUPPORTED = 16396, N_UPDATE_SA_ADDRESSES = 16400;

    /**
     * The library of the crate: the cdylib of the Rust package. Its name is
     * the name of the package with the dashes replaced by underscores.
     */
    static {
        System.loadLibrary("ike_jni");
    }

    // ---- the offsets and the sizes of the wire format (RFC 7296, section 3.1) ----

    /** The Message ID in the IKE header (RFC 7296, section 3.1). */
    private static final int MESSAGE_ID_OFF = 20;
    /** The length of the IKE header (RFC 7296, section 3.1). */
    private static final int HEADER_LEN = 28;
    /** A buffer for one message of the crate; more than any of them (RFC 7296, section 2.5). */
    private static final int MESSAGE_MAX = 4096;
    /**
     * A buffer for the summary of an IKE_AUTH reply (RFC 7296, sections 3.6,
     * 3.8 and 3.16): EAP + AUTH + the certificates of the server. Cert
     * chains of two or three X.509 certificates exceed MESSAGE_MAX.
     */
    private static final int SUMMARY_MAX = 16384;
    /** A buffer for the messages of EAP-MSCHAPv2 (RFC 2759, section 4). */
    private static final int MSCHAP_MAX = 1024;
    /** The longest output of a PRF: SHA-512 gives 64 octets (RFC 4868, section 2.3). */
    private static final int PRF_MAX = 64;
    /** The slots of the DNS servers of the lease; the MAX_DNS of the crate. */
    private static final int MAX_DNS = 4;

    // ---- the codes of the crate (see `conv::code`) ----

    /** The code of an error notification of the peer (RFC 7296, section 3.10.1). */
    private static final int PEER = 0x20000;
    /** The code of an INVALID_KE_PAYLOAD (RFC 7296, section 3.10.1). */
    private static final int INVALID_KE = 0x10000;
    /** The code of a Failure of MS-CHAPv2 (RFC 2759, section 7). */
    private static final int SERVER_FAILURE = -23;

    /** No new DH exchange in a rekey of the Child SA (RFC 7296, section 2.8.2). */
    private static final int NO_PFS = -1;
    /** MODP3072, group 15 (RFC 3526, section 4): the group of a rekey with PFS. */
    private static final int GROUP_MODP3072 = 15;
    /** The signature hashes SHA-256, SHA-384 and SHA-512 (RFC 7427, sections 4 and 7). */
    private static final byte[] SIG_HASHES = {0, 2, 0, 3, 0, 4};
    /** The SPI of the responder is not known before the answer (RFC 7296, section 2.23). */
    private static final byte[] ZERO_SPI = new byte[8];

    // =====================================================================
    // The native calls
    // =====================================================================

    /** The IKE_SA_INIT of the initiator (RFC 7296, sections 1.2 and 2.6). */
    private static native long nativeInitNew();

    private static native int nativeInitSpi(long handle, byte[] out);

    private static native int nativeInitRequest(long handle, byte[] cookie, byte[] natSource,
            byte[] natDestination, byte[] signatureHashes, byte[] out);

    private static native int nativeInitCookie(long handle, byte[] message, int len, byte[] out);

    private static native long nativeInitResponse(long handle, byte[] message, int len, int[] status);

    private static native void nativeInitClose(long handle);

    /** The IKE_AUTH of the initiator (RFC 7296, sections 1.2, 2.15 and 2.16). */
    private static native int nativeAuthFirstRequest(long handle, byte[] identity, byte[] psk,
            boolean mobike, byte[] realMessage1, int len1, byte[] out);

    private static native int nativeAuthEapRequest(long handle, byte[] message, int len, byte[] out);

    private static native int nativeAuthFinalRequest(long handle, byte[] msk, byte[] realMessage1,
            int len1, byte[] out);

    private static native int nativeAuthReply(long handle, byte[] message, int len, byte[] out);

    private static native int nativeAuthNonceI(long handle, byte[] out);

    private static native int nativeAuthMacedIdr(long handle, byte[] out);

    private static native int nativeAuthFinish(long handle, byte[] message, int len, byte[] secret,
            byte[] realMessage2, int len2, byte[] out);

    private static native long nativeAuthIntoSa(long handle);

    private static native void nativeAuthClose(long handle);

    /** The EAP messages and EAP-MSCHAPv2 (RFC 7296, section 2.16; RFC 2759). */
    private static native int nativeEapWrite(int code, int identifier, int kind, byte[] data,
            byte[] out);

    private static native long nativeMschapStart(byte[] typeData, int len, byte[] username,
            byte[] password, int[] status);

    private static native int nativeMschapResponse(long handle, byte[] out);

    private static native int nativeMschapVerify(long handle, byte[] typeData, int len, byte[] out);

    private static native int nativeMschapMsk(long handle, byte[] out);

    private static native void nativeMschapClose(long handle);

    /** The IKE SA (RFC 7296, sections 1.4 and 2.14). */
    private static native int nativeSaOpen(long handle, byte[] message, int len, byte[] out);

    private static native int nativeSaAcked(long handle, int messageId);

    private static native void nativeSaClose(long handle);

    private static native int nativeSaSpis(long handle, byte[] out);

    /** The INFORMATIONAL exchanges (RFC 7296, sections 1.4 and 2.4). */
    private static native int nativeInfoRequest(long handle, byte[] items, int[] id, byte[] out);

    private static native int nativeInfoResponse(long handle, int messageId, byte[] items,
            byte[] out);

    /** The rekey of a Child SA (RFC 7296, sections 1.3.3 and 2.8). */
    private static native long nativeChildRekeyNew(byte[] oldSpiIn, int pfsGroup, int[] status);

    private static native int nativeChildRekeyRequest(long handle, long saHandle, byte[] out);

    private static native int nativeChildRekeyResponse(long handle, long saHandle, byte[] message,
            int len, byte[] out);

    private static native void nativeChildRekeyClose(long handle);

    private static native int nativeChildRespond(long saHandle, byte[] message, int len, byte[] out);

    private static native long nativeChildRekeyMessageId(long handle);

    /** The rekey of the IKE SA (RFC 7296, sections 1.3.2 and 2.18). */
    private static native long nativeIkeRekeyNew();

    private static native int nativeIkeRekeyRequest(long handle, long saHandle, byte[] out);

    private static native long nativeIkeRekeyResponse(long handle, long saHandle, byte[] message,
            int len, int[] status);

    private static native void nativeIkeRekeyClose(long handle);

    private static native int nativeIkeRespond(long saHandle, byte[] message, int len, byte[] out,
            long[] created);

    private static native long nativeIkeRekeyMessageId(long handle);

    /** The address update of MOBIKE (RFC 4555, section 3.5). */
    private static native int nativeMobikeUpdate(long handle, byte[] source, byte[] destination,
            int[] id, byte[] out);

    /** The NAT traversal bytes (RFC 7296, section 2.23; RFC 3948, section 2.2). */
    private static native int nativeNatHash(byte[] spiI, byte[] spiR, byte[] address, int port,
            byte[] out);

    // =====================================================================
    // The results of the negotiation
    // =====================================================================

    /** The human readable description of the last error. */
    String error;
    /** The address inside the tunnel (RFC 7296, section 3.15). */
    String ip = "";
    /** The DNS servers, separated by spaces (RFC 7296, section 3.15). */
    String dns = "";
    /** The subnets through the tunnel, separated by spaces (RFC 7296, section 3.13.1). */
    String routes = "";
    /** The Child SA of the tunnel (RFC 7296, section 2.17). */
    Esp esp;
    /** The outbound SPI of the Child SA (RFC 7296, section 2.17). */
    long spiOut;
    /** The peer agreed on MOBIKE (RFC 4555, section 3.1). */
    boolean mobike;
    /** The next request to send; null when there is none. */
    byte[] next;

    // ---- the handles of the crate ----

    /** The IKE_SA_INIT in progress (RFC 7296, section 1.2). */
    private long initHandle;
    /** The IKE_AUTH in progress (RFC 7296, section 1.2). */
    private long hsHandle;
    /** The IKE SA (RFC 7296, section 2.14). */
    private long saHandle;
    /** The rekeyed IKE SA, kept until its Delete is done (RFC 7296, section 2.8). */
    private long oldSaHandle;
    /** The rekey of a Child SA in progress (RFC 7296, section 1.3.3). */
    private long childHandle;
    /** The rekey of the IKE SA in progress (RFC 7296, section 1.3.2). */
    private long ikeHandle;
    /** The EAP-MSCHAPv2 login in progress (RFC 2759, section 8). */
    private long mschapHandle;

    // ---- our own state ----

    private final byte[] identity;
    private final byte[] psk;
    private final String password;
    private final String host;
    private final List<X509Certificate> ownRoots;
    private final String caError;
    /** The pre-shared key is absent: EAP-MSCHAPv2 (RFC 7296, section 2.16). */
    private final boolean eap;
    /** The stage of the IKE_AUTH: 0 the proof of the server, 1 the EAP, 2 the last answer. */
    private int stage;
    /** Our IKE_SA_INIT request; the first part of the signed octets (RFC 7296, section 2.15). */
    private byte[] msg1;
    /** The IKE_SA_INIT response; the first part of the signed octets (RFC 7296, section 2.15). */
    private byte[] msg2;
    /** The COOKIE of the responder (RFC 7296, section 2.6). */
    private byte[] cookie;
    /** The group of the next rekey of the Child SA (RFC 7296, section 2.8.2). */
    private int childRekeyGroup = NO_PFS;
    /** The Type-Data of our last MS-CHAPv2 answer (RFC 2759, section 8.7). */
    private byte[] mschapTypeData;
    /** The Authenticator Response of the server is checked (RFC 2759, section 5). */
    private boolean mschapVerified;

    // ---- the Message IDs of our requests (RFC 7296, section 2.2) ----

    /** The Message ID of the last DPD request. */
    private int dpdId = -1;
    /** The Message ID of the last address update of MOBIKE. */
    private int mobikeId = -1;
    /** The Message ID of the rekey of a Child SA in progress. */
    private int childRekeyId = -1;
    /** The Message ID of the rekey of the IKE SA in progress. */
    private int ikeRekeyId = -1;

    /**
     * The pre-shared key is not empty: the login is by a shared key. Otherwise
     * it is EAP-MSCHAPv2: the identity is the login, the password the
     * password, the CA the PEM of our own root (empty: the store of the
     * system) and the host the name that the certificate of the server must
     * have.
     */
    Ike(String identity, String psk, String password, String ca, String host) {
        this.identity = identity.getBytes(StandardCharsets.UTF_8);
        this.psk = psk.getBytes(StandardCharsets.UTF_8);
        this.password = password;
        this.host = host;
        this.eap = psk.isEmpty();
        List<X509Certificate> roots = ca.trim().isEmpty() ? null : Certs.parsePem(ca);
        this.ownRoots = roots;
        this.caError = !ca.trim().isEmpty() && roots == null
                ? "cannot read the CA certificate (PEM expected)" : null;
    }

    // =====================================================================
    // IKE_SA_INIT (RFC 7296, sections 1.2 and 2.6)
    // =====================================================================

    /**
     * Returns the error of the settings before the handshake, or null.
     */
    String check() {
        return caError;
    }

    /**
     * Our IKE_SA_INIT request (RFC 7296, sections 1.2 and 2.6): the SA, the
     * KE, the NONCE and the NAT detection hashes. `srv` is the address of
     * the server and `port` the IKE port.
     */
    byte[] initRequest(byte[] srv, int port) {
        if (initHandle == 0) initHandle = nativeInitNew();
        byte[] spi = new byte[8];
        int rc = nativeInitSpi(initHandle, spi);
        if (rc < 0) {
            fail(rc, "nativeInitSpi");
            return null;
        }
        // The NAT detection hashes (RFC 7296, section 2.23): the source hash
        // is taken over an address that is not ours, so the peer sees a NAT
        // and answers from the port 4500.
        byte[] source = new byte[20];
        byte[] destination = new byte[20];
        int h = nativeNatHash(spi, ZERO_SPI, new byte[4], 0, source);
        if (h < 0) {
            fail(h, "nativeNatHash(source)");
            return null;
        }
        h = nativeNatHash(spi, ZERO_SPI, srv, port, destination);
        if (h < 0) {
            fail(h, "nativeNatHash(destination)");
            return null;
        }
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeInitRequest(initHandle, cookie, source, destination,
                eap ? SIG_HASHES : null, out);
        if (n < 0) {
            fail(n, "nativeInitRequest");
            return null;
        }
        msg1 = Arrays.copyOf(out, n);
        return msg1;
    }

    /**
     * The answer of the server to our IKE_SA_INIT: 0 if the SA is on, 1 if
     * the responder asks for a cookie, -1 on failure (RFC 7296, section 2.6).
     */
    int onInit(byte[] m) {
        if (initHandle == 0) {
            error = "no IKE_SA_INIT in progress";
            return -1;
        }
        int[] status = new int[1];
        long hs = nativeInitResponse(initHandle, m, m.length, status);
        if (hs == 0) {
            int code = status[0];
            if (code == -(PEER + N_COOKIE)) {
                // The responder asks for a cookie (RFC 7296, section 2.6): it
                // comes first in our next request.
                byte[] out = new byte[MESSAGE_MAX];
                int n = nativeInitCookie(initHandle, m, m.length, out);
                if (n < 0) {
                    fail(n, "nativeInitCookie");
                    return -1;
                }
                cookie = n == 0 ? null : Arrays.copyOf(out, n);
                return 1;
            }
            return fail(code, "nativeInitResponse");
        }
        hsHandle = hs;
        msg2 = m;
        return 0;
    }

    // =====================================================================
    // IKE_AUTH (RFC 7296, sections 1.2, 2.15 and 2.16)
    // =====================================================================

    /**
     * Our first IKE_AUTH request (RFC 7296, sections 1.2 and 2.15): the IDi,
     * the AUTH with the shared key, the CP, the SA, the TSi and the TSr.
     */
    byte[] authRequest() {
        if (hsHandle == 0) {
            error = "no IKE_AUTH in progress";
            return null;
        }
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeAuthFirstRequest(hsHandle, identity, eap ? null : psk, true, msg1,
                msg1.length, out);
        if (n < 0) {
            fail(n, "nativeAuthFirstRequest");
            return null;
        }
        return Arrays.copyOf(out, n);
    }

    /**
     * The answer of the server to our IKE_AUTH (RFC 7296, section 2.15): the
     * error of the exchange, or null. The next request to send is in `next`.
     */
    String onAuth(byte[] m) {
        next = null;
        if (m.length >= HEADER_LEN && u32(m, 24) != m.length) {
            return "IKE_AUTH reply is damaged or cut off (" + m.length + " of " + u32(m, 24)
                    + " bytes)";
        }
        if (!eap) {
            // A shared key: one round trip (RFC 7296, section 2.15).
            // A copy: `finish` wipes its secret (RFC 7296, section 2.15).
            return finish(m, psk.clone());
        }
        if (stage == 2) {
            // The last answer of the server (RFC 7296, section 2.16).
            return finish(m, mschapMsk());
        }
        byte[] out = new byte[SUMMARY_MAX];
        int n = nativeAuthReply(hsHandle, m, m.length, out);
        if (n < 0) {
            return authError(n, "nativeAuthReply");
        }
        Summary summary = new Summary(out, n);
        if (stage == 0) {
            return serverProof(summary);
        }
        return eapStep(summary);
    }

    /**
     * The proof of the server in its first answer: the IDr, the certificates
     * and the signature over the exchange (RFC 7296, sections 2.15 and 3.6).
     */
    private String serverProof(Summary summary) {
        if (summary.auth == null) {
            return "incomplete IKE_AUTH reply";
        }
        List<X509Certificate> chain = new ArrayList<>();
        for (byte[] der : summary.certs) {
            X509Certificate c = Certs.parseDer(der);
            if (c != null) chain.add(c);
        }
        if (chain.isEmpty()) {
            return "server sent no certificate (login and password need a server certificate)";
        }
        String err = Certs.verify(chain, ownRoots, host);
        if (err != null) return err;
        // The signed octets (RFC 7296, section 2.15): RealMessage2 | Ni |
        // prf(SK_pr, the identity of the peer).
        byte[] nonce = new byte[PRF_MAX];
        int n1 = nativeAuthNonceI(hsHandle, nonce);
        if (n1 < 0) {
            fail(n1);
            return error;
        }
        byte[] maced = new byte[PRF_MAX];
        int n2 = nativeAuthMacedIdr(hsHandle, maced);
        if (n2 < 0) {
            fail(n2);
            return error;
        }
        err = Certs.verifySig(chain.get(0), authPayload(summary.auth),
                cat(msg2, Arrays.copyOf(nonce, n1), Arrays.copyOf(maced, n2)));
        if (err != null) return err;
        stage = 1;
        return eapStep(summary);
    }

    /**
     * One EAP exchange (RFC 7296, section 2.16): the request of the server and
     * our answer.
     */
    private String eapStep(Summary summary) {
        byte[] message = summary.eap;
        // Success and Failure are 4 octets long, they have no Type
        // (RFC 3748, section 4.2; RFC 7296, section 3.16).
        if (message == null || message.length < 4) {
            return "EAP message expected";
        }
        int code = message[0] & 0xff;
        int id = message[1] & 0xff;
        int len = ((message[2] & 0xff) << 8) | (message[3] & 0xff);
        if (len < 4 || len > message.length) {
            return "malformed EAP message";
        }
        if (code == 4) {
            // EAP Failure (RFC 3748, section 4.2).
            return "wrong login or password";
        }
        if (code == 3) {
            // EAP Success (RFC 3748, section 4.2): the key is ready, our last
            // request carries the AUTH (RFC 7296, section 2.16).
            // No key without the proof of the server (RFC 2759, section 5).
            byte[] msk = mschapVerified ? mschapMsk() : null;
            if (msk == null) {
                return "server finished EAP before the password was checked";
            }
            stage = 2;
            byte[] out = new byte[MESSAGE_MAX];
            int n = nativeAuthFinalRequest(hsHandle, msk, msg1, msg1.length, out);
            Arrays.fill(msk, (byte) 0);
            if (n < 0) {
                return authError(n, "nativeAuthFinalRequest");
            }
            next = Arrays.copyOf(out, n);
            return null;
        }
        if (code != 1) {
            return "unexpected EAP message";
        }
        // A Request has a Type after the header (RFC 3748, section 4.1).
        if (len < 5) {
            return "malformed EAP message";
        }
        int kind = message[4] & 0xff;
        byte[] data = Arrays.copyOfRange(message, 5, len);
        byte[] typeData;
        if (kind == 1) {
            // Request Identity (RFC 3748, section 5.1).
            typeData = identity;
        } else if (kind == 26) {
            // MS-CHAPv2 (RFC 2759, section 4).
            String err = mschap(data);
            if (err != null) return err;
            typeData = mschapTypeData;
        } else {
            return "server wants an unsupported EAP method (" + kind
                    + "); only MS-CHAPv2 is supported";
        }
        // Our EAP Response (RFC 3748, section 4.1).
        byte[] eap = new byte[MESSAGE_MAX];
        int n = nativeEapWrite(2, id, kind, typeData, eap);
        if (n < 0) {
            fail(n);
            return error;
        }
        byte[] out = new byte[MESSAGE_MAX];
        n = nativeAuthEapRequest(hsHandle, eap, n, out);
        if (n < 0) {
            return authError(n, "nativeAuthEapRequest");
        }
        next = Arrays.copyOf(out, n);
        return null;
    }

    /**
     * One MS-CHAPv2 exchange (RFC 2759, sections 4 to 8): the Challenge of the
     * server and our Response, or the Success and our acknowledgement.
     */
    private String mschap(byte[] data) {
        if (data.length < 4) {
            return "bad MS-CHAPv2 message";
        }
        int op = data[0] & 0xff;
        if (op == 1) {
            // Challenge (RFC 2759, section 4).
            // A new Challenge replaces the old login (RFC 2759, section 4).
            if (mschapHandle != 0) {
                nativeMschapClose(mschapHandle);
                mschapHandle = 0;
            }
            mschapVerified = false;
            int[] status = new int[1];
            long h = nativeMschapStart(data, data.length, identity,
                    password.getBytes(StandardCharsets.UTF_8), status);
            if (h == 0) {
                fail(status[0]);
                return error;
            }
            mschapHandle = h;
            byte[] out = new byte[MSCHAP_MAX];
            int n = nativeMschapResponse(mschapHandle, out);
            if (n < 0) {
                fail(n);
                return error;
            }
            mschapTypeData = Arrays.copyOf(out, n);
            return null;
        }
        if (op == 3) {
            // Success (RFC 2759, section 8.7).
            if (mschapHandle == 0) {
                return "server sent MS-CHAPv2 Success before the Challenge";
            }
            byte[] out = new byte[MSCHAP_MAX];
            int n = nativeMschapVerify(mschapHandle, data, data.length, out);
            if (n < 0) {
                fail(n);
                return n == SERVER_FAILURE ? "wrong login or password" : error;
            }
            mschapVerified = true;
            mschapTypeData = Arrays.copyOf(out, n);
            return null;
        }
        if (op == 4) {
            // Failure (RFC 2759, section 7).
            return "wrong login or password";
        }
        return "bad MS-CHAPv2 message";
    }

    /** The MSK of EAP-MSCHAPv2 (RFC 2759, section 8.7): the secret of our AUTH. */
    private byte[] mschapMsk() {
        if (mschapHandle == 0) {
            return null;
        }
        byte[] out = new byte[MSCHAP_MAX];
        int n = nativeMschapMsk(mschapHandle, out);
        if (n < 0) {
            fail(n);
            return null;
        }
        return Arrays.copyOf(out, n);
    }

    /**
     * The last answer of the server (RFC 7296, section 2.15): the lease and
     * the Child SA. The handshake ends and the IKE SA begins.
     */
    private String finish(byte[] m, byte[] secret) {
        if (secret == null) {
            return "server finished EAP before the password was checked";
        }
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeAuthFinish(hsHandle, m, m.length, secret, msg2, msg2.length, out);
        Arrays.fill(secret, (byte) 0);
        if (n < 0) {
            closeHandshake();
            return authError(n, "nativeAuthFinish");
        }
        Lease lease = new Lease(out, n);
        long sa = nativeAuthIntoSa(hsHandle);
        hsHandle = 0;
        if (sa == 0) {
            error = "cannot create the IKE SA";
            return error;
        }
        saHandle = sa;
        ip = lease.ip;
        dns = lease.dns;
        routes = lease.routes;
        mobike = lease.mobike;
        esp = lease.esp;
        spiOut = lease.spiOut;
        return null;
    }

    /** Frees the handshake of the crate (RFC 7296, section 2.14). */
    private void closeHandshake() {
        if (hsHandle != 0) {
            nativeAuthClose(hsHandle);
            hsHandle = 0;
        }
    }

    // =====================================================================
    // The IKE SA (RFC 7296, section 1.4)
    // =====================================================================

    /**
     * Opens a message of the IKE SA (RFC 7296, section 3.1) and summarizes it:
     * the exchange type, the flags, the Message ID and the payloads. A message
     * of the rekeyed SA is opened with its old keys (section 2.18). Null if
     * the message is for neither SA or is damaged.
     */
    Rx open(byte[] m) {
        if (saHandle == 0) {
            return null;
        }
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeSaOpen(saHandle, m, m.length, out);
        boolean old = n < 0 && oldSaHandle != 0;
        if (old) {
            n = nativeSaOpen(oldSaHandle, m, m.length, out);
        }
        if (n < 0) {
            return null;
        }
        Rx r = new Rx();
        r.old = old;
        r.exch = out[0] & 0xff;
        int flags = out[1] & 0xff;
        r.response = (flags & 1) != 0;
        r.id = (int) u32(out, 2);
        if ((flags & 2) != 0) {
            // A retransmission of a request (RFC 7296, section 2.4).
            return null;
        }
        int off = 6;
        while (off + 3 <= n) {
            int kind = out[off] & 0xff;
            int size = ((out[off + 1] & 0xff) << 8) | (out[off + 2] & 0xff);
            off += 3;
            if (off + size > n) {
                break;
            }
            r.pl.add(new Pl(kind, Arrays.copyOfRange(out, off, off + size)));
            off += size;
        }
        return r;
    }

    /**
     * Marks the response with this Message ID as answered (RFC 7296, section
     * 2.2). False if we were not waiting for it: the response is a stray or a
     * repeat.
     */
    boolean acked(int id) {
        if (saHandle == 0) {
            // The handshake keeps its own window.
            return true;
        }
        return nativeSaAcked(saHandle, id) != 0;
    }

    /** True when the IKE SA is on (RFC 7296, section 2.14). */
    boolean hasSa() {
        return saHandle != 0;
    }

    /**
     * An empty INFORMATIONAL request: a DPD request (RFC 7296, section 1.4.1).
     */
    byte[] dpdRequest() {
        byte[] out = new byte[MESSAGE_MAX];
        int[] id = new int[1];
        int n = nativeInfoRequest(saHandle, items(false), id, out);
        if (n < 0) {
            fail(n);
            return null;
        }
        dpdId = id[0];
        return Arrays.copyOf(out, n);
    }

    /** The Message ID of the last DPD request (RFC 7296, section 2.2). */
    int dpdId() {
        return dpdId;
    }

    /**
     * An INFORMATIONAL request with the given items (RFC 7296, section 1.4).
     */
    byte[] infoRequest(byte[] items) {
        byte[] out = new byte[MESSAGE_MAX];
        int[] id = new int[1];
        int n = nativeInfoRequest(saHandle, items, id, out);
        if (n < 0) {
            fail(n);
            return null;
        }
        return Arrays.copyOf(out, n);
    }

    /**
     * The answer to an INFORMATIONAL request (RFC 7296, section 1.4).
     */
    byte[] infoResponse(int messageId, byte[] items) {
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeInfoResponse(saHandle, messageId, items, out);
        if (n < 0) {
            fail(n);
            return null;
        }
        return Arrays.copyOf(out, n);
    }

    /**
     * The Delete of the IKE SA (RFC 7296, section 1.4.1).
     */
    byte[] deleteIkeSa() {
        return infoRequest(items(true));
    }

    /**
     * The update of the address of MOBIKE (RFC 4555, section 3.5).
     */
    byte[] mobikeUpdate(byte[] srv, int port) {
        byte[] spis = new byte[16];
        int h = nativeSaSpis(saHandle, spis);
        if (h < 0) {
            fail(h);
            return null;
        }
        byte[] source = new byte[20];
        byte[] destination = new byte[20];
        // The NAT detection hashes (RFC 4555, section 3.5): the source hash is
        // taken over an address that is not ours, because the address behind
        // the NAT is not known here (RFC 7296, section 2.23).
        h = nativeNatHash(Arrays.copyOfRange(spis, 0, 8), Arrays.copyOfRange(spis, 8, 16),
                new byte[4], 0, source);
        if (h < 0) {
            fail(h);
            return null;
        }
        h = nativeNatHash(Arrays.copyOfRange(spis, 0, 8), Arrays.copyOfRange(spis, 8, 16),
                srv, port, destination);
        if (h < 0) {
            fail(h);
            return null;
        }
        byte[] out = new byte[MESSAGE_MAX];
        int[] id = new int[1];
        int n = nativeMobikeUpdate(saHandle, source, destination, id, out);
        if (n < 0) {
            fail(n);
            return null;
        }
        mobikeId = id[0];
        return Arrays.copyOf(out, n);
    }

    /** The Message ID of the last address update of MOBIKE (RFC 7296, section 2.2). */
    int mobikeId() {
        return mobikeId;
    }

    // ---- the rekey of a Child SA (RFC 7296, sections 1.3.3 and 2.8) ----

    /** True while the rekey of a Child SA is in flight (RFC 7296, section 1.3.3). */
    boolean childRekeyPending() {
        return childHandle != 0;
    }

    /** The Message ID of the rekey of a Child SA in flight (RFC 7296, section 2.2). */
    int childRekeyId() {
        return childRekeyId;
    }

    /**
     * The group of the next rekey of a Child SA (RFC 7296, section 2.8.2): no
     * new DH exchange until the peer asks for it.
     */
    int childRekeyGroup() {
        return childRekeyGroup;
    }

    /**
     * Starts the rekey of a Child SA and writes the request (RFC 7296,
     * section 1.3.3). `oldSpiIn` is the inbound SPI of the SA to replace.
     */
    byte[] childRekeyRequest(long oldSpiIn) {
        if (childHandle != 0) {
            return null;
        }
        int[] status = new int[1];
        long h = nativeChildRekeyNew(spiBytes(oldSpiIn), childRekeyGroup, status);
        if (h == 0) {
            fail(status[0]);
            return null;
        }
        childHandle = h;
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeChildRekeyRequest(childHandle, saHandle, out);
        if (n < 0) {
            nativeChildRekeyClose(childHandle);
            childHandle = 0;
            fail(n);
            return null;
        }
        childRekeyId = (int) nativeChildRekeyMessageId(childHandle);
        return Arrays.copyOf(out, n);
    }

    /**
     * The answer of the server to our rekey of a Child SA (RFC 7296, section
     * 1.3.3): the new Child SA, or null on failure.
     */
    Esp onRekeyChildResponse(byte[] m) {
        if (childHandle == 0) {
            return null;
        }
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeChildRekeyResponse(childHandle, saHandle, m, m.length, out);
        nativeChildRekeyClose(childHandle);
        childHandle = 0;
        if (n < 0) {
            if (n <= -INVALID_KE && n > -PEER) {
                // The peer wants another group (RFC 7296, section 3.10.1).
                childRekeyGroup = -n - INVALID_KE;
            } else if (n == -(PEER + N_NO_PROPOSAL)) {
                // The peer refused our proposal: the next rekey goes with PFS
                // (RFC 7296, section 2.8.2).
                childRekeyGroup = GROUP_MODP3072;
            }
            fail(n);
            return null;
        }
        return child(out, 0);
    }

    /** Forgets the rekey of a Child SA in flight (RFC 7296, section 1.3.3). */
    void abortChildRekey() {
        if (childHandle != 0) {
            nativeChildRekeyClose(childHandle);
            childHandle = 0;
        }
    }

    /**
     * The answer to an incoming CREATE_CHILD_SA that rekeys a Child SA (RFC
     * 7296, section 1.3.3): the response to send and the new Child SA.
     */
    Child childRespond(byte[] m) {
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeChildRespond(saHandle, m, m.length, out);
        if (n < 0) {
            fail(n);
            return null;
        }
        Child c = new Child();
        int size = ((out[1] & 0xff) << 8) | (out[2] & 0xff);
        c.response = Arrays.copyOfRange(out, 3, 3 + size);
        if (out[0] != 0) {
            int off = 3 + size;
            c.replaced = u32(out, off);
            c.esp = child(out, off + 4);
        }
        return c;
    }

    // ---- the rekey of the IKE SA (RFC 7296, sections 1.3.2 and 2.18) ----

    /** True while the rekey of the IKE SA is in flight (RFC 7296, section 1.3.2). */
    boolean ikeRekeyPending() {
        return ikeHandle != 0;
    }

    /** The Message ID of the rekey of the IKE SA in flight (RFC 7296, section 2.2). */
    int ikeRekeyId() {
        return ikeRekeyId;
    }

    /**
     * Starts the rekey of the IKE SA and writes the request (RFC 7296, section
     * 1.3.2).
     */
    byte[] ikeRekeyRequest() {
        if (ikeHandle != 0) {
            return null;
        }
        ikeHandle = nativeIkeRekeyNew();
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeIkeRekeyRequest(ikeHandle, saHandle, out);
        if (n < 0) {
            nativeIkeRekeyClose(ikeHandle);
            ikeHandle = 0;
            fail(n);
            return null;
        }
        ikeRekeyId = (int) nativeIkeRekeyMessageId(ikeHandle);
        return Arrays.copyOf(out, n);
    }

    /**
     * The answer of the server to our rekey of the IKE SA (RFC 7296, section
     * 1.3.2): the Delete of the old IKE SA, which must be signed with the old
     * keys, or null on failure. The new IKE SA replaces the old one, which is
     * kept for the response to the Delete.
     */
    byte[] onRekeyIkeResponse(byte[] m) {
        if (ikeHandle == 0) {
            return null;
        }
        int[] status = new int[1];
        long sa = nativeIkeRekeyResponse(ikeHandle, saHandle, m, m.length, status);
        nativeIkeRekeyClose(ikeHandle);
        ikeHandle = 0;
        if (sa == 0) {
            fail(status[0]);
            return null;
        }
        // The Delete of the old IKE SA (RFC 7296, section 1.4.1): it is signed
        // with the old keys, so it is written before the new SA takes over.
        byte[] del = deleteIkeSa();
        retire(sa);
        return del;
    }

    /** Forgets the rekey of the IKE SA in flight (RFC 7296, section 1.3.2). */
    void abortIkeRekey() {
        if (ikeHandle != 0) {
            nativeIkeRekeyClose(ikeHandle);
            ikeHandle = 0;
        }
    }

    /**
     * The answer to an incoming CREATE_CHILD_SA that rekeys the IKE SA (RFC
     * 7296, section 1.3.2): the response to send, or null on failure. If the
     * rekey is accepted, the old SA is kept for the Delete of the peer.
     */
    IkeReply ikeRespond(byte[] m) {
        byte[] out = new byte[MESSAGE_MAX];
        long[] created = new long[1];
        int n = nativeIkeRespond(saHandle, m, m.length, out, created);
        if (n < 0) {
            fail(n);
            return null;
        }
        IkeReply r = new IkeReply();
        r.response = Arrays.copyOf(out, n);
        r.rekeyed = created[0] != 0;
        if (r.rekeyed) {
            retire(created[0]);
        }
        return r;
    }

    // ---- the rekeyed IKE SA (RFC 7296, sections 2.8 and 2.18) ----

    /** Makes `created` the IKE SA and keeps the old one (RFC 7296, section 2.8). */
    private void retire(long created) {
        closeOldSa();
        oldSaHandle = saHandle;
        saHandle = created;
    }

    /** True while the rekeyed IKE SA is kept (RFC 7296, section 2.8). */
    boolean hasOldSa() {
        return oldSaHandle != 0;
    }

    /** As `acked`, for a request over the rekeyed IKE SA (RFC 7296, section 2.2). */
    boolean oldAcked(int id) {
        return oldSaHandle != 0 && nativeSaAcked(oldSaHandle, id) != 0;
    }

    /**
     * The empty answer to an INFORMATIONAL request over the rekeyed IKE SA: to
     * its Delete or to a DPD request (RFC 7296, section 1.4.1).
     */
    byte[] oldResponse(int messageId) {
        byte[] out = new byte[MESSAGE_MAX];
        int n = nativeInfoResponse(oldSaHandle, messageId, items(false), out);
        if (n < 0) {
            fail(n);
            return null;
        }
        return Arrays.copyOf(out, n);
    }

    /** Frees the rekeyed IKE SA (RFC 7296, section 1.4.1). */
    void closeOldSa() {
        if (oldSaHandle != 0) {
            nativeSaClose(oldSaHandle);
            oldSaHandle = 0;
        }
    }

    // =====================================================================
    // The helpers
    // =====================================================================

    /**
     * The Message ID of a message (RFC 7296, section 3.1).
     */
    static int messageId(byte[] message) {
        return (int) u32(message, MESSAGE_ID_OFF);
    }

    /**
     * The protocol of the SA payload of an opened message: 1 for IKE, 3 for
     * ESP (RFC 7296, section 3.3).
     */
    static int peekRekeyProto(Rx r) {
        for (Pl p : r.pl) {
            if (p.type == SA && p.body.length >= 6) {
                return p.body[5] & 0xff;
            }
        }
        return 0;
    }

    /**
     * The items of an INFORMATIONAL message (RFC 7296, section 1.4.1): the
     * flag that deletes the IKE SA, the number of the Child SAs to delete and
     * their inbound SPIs.
     */
    static byte[] items(boolean deleteIke, byte[]... childSpis) {
        byte[] out = new byte[2 + 4 * childSpis.length];
        out[0] = (byte) (deleteIke ? 1 : 0);
        out[1] = (byte) childSpis.length;
        for (int i = 0; i < childSpis.length; i++) {
            System.arraycopy(childSpis[i], 0, out, 2 + 4 * i, 4);
        }
        return out;
    }

    /** The SPI of a Child SA as four octets (RFC 7296, section 2.17). */
    static byte[] spiBytes(long spi) {
        return new byte[]{(byte) (spi >> 24), (byte) (spi >> 16), (byte) (spi >> 8), (byte) spi};
    }

    /**
     * The AUTH payload as it is on the wire (RFC 7296, section 3.8): the Auth
     * Method, the reserved octets and the Authentication Data. The crate drops
     * the reserved octets.
     */
    private static byte[] authPayload(byte[] auth) {
        byte[] body = new byte[4 + auth.length - 1];
        body[0] = auth[0];
        System.arraycopy(auth, 1, body, 4, auth.length - 1);
        return body;
    }

    /**
     * The Child SA of the crate (RFC 7296, section 2.17): the encryption id,
     * the key bits, the integrity id, the outbound and the inbound SPI, the
     * length of one direction and the keys of the two directions.
     */
    private static Esp child(byte[] buf, int off) {
        int encr = u16(buf, off);
        int bits = u16(buf, off + 2);
        int integ = u16(buf, off + 4);
        long spiOut = u32(buf, off + 6);
        long spiIn = u32(buf, off + 10);
        int half = buf[off + 14] & 0xff;
        byte[] out = Arrays.copyOfRange(buf, off + 15, off + 15 + half);
        byte[] in = Arrays.copyOfRange(buf, off + 15 + half, off + 15 + 2 * half);
        return new Esp(new Crypto.Suite(encr, bits, integ, 0), out, in, spiOut, spiIn);
    }

    /** The address in the dotted form (RFC 7296, section 3.15). */
    private static String dotted(byte[] b, int o) {
        return (b[o] & 0xff) + "." + (b[o + 1] & 0xff) + "." + (b[o + 2] & 0xff) + "."
                + (b[o + 3] & 0xff);
    }

    /**
     * The text of an error notification of the peer (RFC 7296, section 3.10.1).
     */
    private static String notifyText(int t) {
        switch (t) {
            case N_NO_PROPOSAL:
                return "server rejected our algorithms (NO_PROPOSAL_CHOSEN)";
            case N_INVALID_KE:
                return "server wants another DH group (INVALID_KE_PAYLOAD)";
            case N_AUTH_FAILED:
                return "authentication failed";
            case N_TS_UNACCEPTABLE:
                return "server rejected the traffic selectors";
            case N_INTERNAL_ADDRESS:
                return "server could not assign an address";
            default:
                return "server error " + t;
        }
    }

    /**
     * The text of an error of the crate: the code of a notification of the
     * peer, of an INVALID_KE_PAYLOAD or a plain number.
     */
    private String codeText(int code) {
        if (code <= -PEER) {
            return notifyText(-code - PEER);
        }
        if (code <= -INVALID_KE) {
            return notifyText(N_INVALID_KE) + " (group " + (-code - INVALID_KE) + ")";
        }
        if (code == -16) {
            return "native BufferTooSmall (ike::Error::BufferTooSmall):"
                    + " if this comes from nativeAuthReply, the server"
                    + " cert chain exceeded SUMMARY_MAX=" + SUMMARY_MAX
                    + " (was MESSAGE_MAX=" + MESSAGE_MAX + ");"
                    + " anything else points to IkeKeys::doit /"
                    + " ChildKeys::doit / Builder::finish";
        }
        return "IKE error " + code;
    }

    /**
     * The text of an error of the IKE_AUTH: a wrong login or password after
     * an EAP request (RFC 7296, section 3.10.1).
     */
    private String authError(int code, String where) {
        if (code == -(PEER + N_AUTH_FAILED)) {
            return where + ": wrong login or password";
        }
        return where + ": " + codeText(code);
    }

    private String authError(int code) {
        return authError(code, "");
    }

    /** Puts the description of an error into `error` and returns -1. */
    private int fail(int code, String where) {
        error = where + ": " + codeText(code);
        return -1;
    }

    private int fail(int code) {
        return fail(code, "");
    }

    /**
     * Frees the handles of the crate (RFC 7296, section 1.4.1): the IKE SA,
     * the handshake, the rekeys and the login.
     */
    void close() {
        if (saHandle != 0) {
            nativeSaClose(saHandle);
            saHandle = 0;
        }
        closeOldSa();
        closeHandshake();
        if (initHandle != 0) {
            nativeInitClose(initHandle);
            initHandle = 0;
        }
        abortChildRekey();
        abortIkeRekey();
        if (mschapHandle != 0) {
            nativeMschapClose(mschapHandle);
            mschapHandle = 0;
        }
    }

    // =====================================================================
    // The small types
    // =====================================================================

    /**
     * Single payload: type and body without the common header (RFC 7296,
     * section 3.2).
     */
    static final class Pl {
        final int type;
        final byte[] body;

        Pl(int type, byte[] body) {
            this.type = type;
            this.body = body;
        }
    }

    /**
     * Parsed message of the IKE SA.
     */
    static final class Rx {
        int exch, id;
        boolean response;
        /** The message belongs to the rekeyed IKE SA (RFC 7296, section 2.18). */
        boolean old;
        final List<Pl> pl = new ArrayList<>();
    }

    /**
     * The answer of the crate to an IKE_AUTH response (RFC 7296, sections
     * 3.6, 3.8 and 3.16): the EAP message, the AUTH payload and the
     * certificates.
     */
    private static final class Summary {
        /** The EAP message (RFC 7296, section 3.16). */
        byte[] eap;
        /** The AUTH payload: the Auth Method and the Authentication Data (RFC 7296, section 3.8). */
        byte[] auth;
        /** The certificates of the server (RFC 7296, section 3.6). */
        final List<byte[]> certs = new ArrayList<>();

        Summary(byte[] buf, int len) {
            int off = 0;
            while (off + 3 <= len) {
                int tag = buf[off] & 0xff;
                int size = ((buf[off + 1] & 0xff) << 8) | (buf[off + 2] & 0xff);
                off += 3;
                if (off + size > len) {
                    break;
                }
                byte[] value = Arrays.copyOfRange(buf, off, off + size);
                switch (tag) {
                    case 1:
                        eap = value;
                        break;
                    case 2:
                        auth = value;
                        break;
                    case 3:
                        certs.add(value);
                        break;
                    default:
                        break;
                }
                off += size;
            }
        }
    }

    /**
     * The lease and the Child SA of a finished login (RFC 7296, sections 2.9
     * and 2.17).
     */
    private static final class Lease {
        String ip = "";
        String dns = "";
        String routes = "";
        boolean mobike;
        Esp esp;
        long spiOut;

        Lease(byte[] buf, int len) {
            int off = 0;
            mobike = buf[off++] != 0;
            ip = dotted(buf, off);
            off += 4;
            int servers = buf[off++] & 0xff;
            StringBuilder names = new StringBuilder();
            // The crate writes all MAX_DNS slots and only the first `servers`
            // are filled (RFC 7296, section 3.15.1): every slot is consumed.
            for (int i = 0; i < MAX_DNS; i++) {
                if (i < servers) {
                    if (names.length() > 0) {
                        names.append(' ');
                    }
                    names.append(dotted(buf, off));
                }
                off += 4;
            }
            dns = names.toString();
            // The Child SA (RFC 7296, section 2.17).
            int half = buf[off + 14] & 0xff;
            esp = child(buf, off);
            spiOut = u32(buf, off + 6);
            off += 15 + 2 * half;
            // The routes of the lease (RFC 7296, section 3.13.1): the address
            // and the prefix of each.
            int nets = buf[off++] & 0xff;
            StringBuilder subnets = new StringBuilder();
            for (int i = 0; i < nets; i++) {
                if (subnets.length() > 0) {
                    subnets.append(' ');
                }
                subnets.append(dotted(buf, off)).append('/').append(buf[off + 4] & 0xff);
                off += 5;
            }
            routes = subnets.toString();
        }
    }

    /** The answer to an incoming rekey of the IKE SA (RFC 7296, section 1.3.2). */
    static final class IkeReply {
        /** The response to send, protected with the old keys (section 2.18). */
        byte[] response;
        /** False when we refused the proposal (section 3.10.1). */
        boolean rekeyed;
    }

    /**
     * The answer to an incoming CREATE_CHILD_SA that rekeys a Child SA (RFC
     * 7296, section 1.3.3).
     */
    static final class Child {
        /** The response to send. */
        byte[] response;
        /** The new Child SA; null when the peer refused. */
        Esp esp;
        /** The outbound SPI of the SA that stops. */
        long replaced;
    }
}
