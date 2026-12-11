package ru.minisip.vpn;

import java.security.SecureRandom;
final class Crypto {

    static final SecureRandom RND = new SecureRandom();

    static int u16(byte[] b, int o) {
        return (b[o] & 0xff) << 8 | (b[o + 1] & 0xff);
    }

    static long u32(byte[] b, int o) {
        return (long) u16(b, o) << 16 | u16(b, o + 2);
    }

    static void put16(byte[] b, int o, int v) {
        b[o] = (byte) (v >> 8);
        b[o + 1] = (byte) v;
    }

    static void put32(byte[] b, int o, long v) {
        put16(b, o, (int) (v >> 16));
        put16(b, o + 2, (int) v);
    }

    static byte[] cat(byte[]... p) {
        int n = 0;
        for (byte[] x : p) n += x.length;
        byte[] r = new byte[n];
        n = 0;
        for (byte[] x : p) {
            System.arraycopy(x, 0, r, n, x.length);
            n += x.length;
        }
        return r;
    }

    /**
     * Выбранный набор: шифр (AES-CBC или AES-GCM-16), длина ключа, целостность и PRF.
     * Номера — из реестра IANA для IKEv2.
     */
    static final class Suite {
        final int encr, bits, integ, prf;

        Suite(int encr, int bits, int integ, int prf) {
            this.encr = encr;
            this.bits = bits;
            this.integ = integ;
            this.prf = prf;
        }


    }
}
