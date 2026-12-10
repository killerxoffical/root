package com.vsrootspace.otg;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import android.util.Base64;

/**
 * Generates and persists a 2048-bit RSA keypair and produces AOSP mincrypt RSAPublicKey payloads
 * plus SHA-1 DigestInfo signatures required by Android adbd AUTH_SIGNATURE.
 */
public final class AdbCrypto {
    private static final int KEY_BYTES = 256; // 2048 bits
    private static final int WORDS = KEY_BYTES / 4; // 64 uint32 words
    private static final byte[] SHA1_DIGEST_INFO_PREFIX = new byte[] {
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
        0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private final KeyPair keyPair;

    private AdbCrypto(KeyPair keyPair) {
        this.keyPair = keyPair;
    }

    public static AdbCrypto loadOrGenerate(File storageDir) throws Exception {
        if (!storageDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            storageDir.mkdirs();
        }
        File privFile = new File(storageDir, "adbkey.priv");
        File pubFile = new File(storageDir, "adbkey.pub");

        if (privFile.exists() && pubFile.exists()) {
            try {
                byte[] privBytes = readAll(privFile);
                byte[] pubBytes = readAll(pubFile);
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
                PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(pubBytes));
                return new AdbCrypto(new KeyPair(pub, priv));
            } catch (Exception ignored) {
                // Regenerate below if corrupt
            }
        }

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        writeAll(privFile, kp.getPrivate().getEncoded());
        writeAll(pubFile, kp.getPublic().getEncoded());
        return new AdbCrypto(kp);
    }

    public byte[] signAdbToken(byte[] token) throws Exception {
        ByteArrayOutputStream digestInfo = new ByteArrayOutputStream();
        digestInfo.write(SHA1_DIGEST_INFO_PREFIX);
        digestInfo.write(token);

        Signature sig = Signature.getInstance("NONEwithRSA");
        sig.initSign(keyPair.getPrivate());
        sig.update(digestInfo.toByteArray());
        return sig.sign();
    }

    public byte[] getAdbPublicKeyPayload() {
        RSAPublicKey rsaPub = (RSAPublicKey) keyPair.getPublic();
        byte[] struct = encodeAndroidRsaPublicKey(rsaPub);
        String b64 = Base64.encodeToString(struct, Base64.NO_WRAP);
        String formatted = b64 + " vsrootspace@otg\0";
        return formatted.getBytes(StandardCharsets.UTF_8);
    }

    static byte[] encodeAndroidRsaPublicKey(RSAPublicKey pub) {
        BigInteger n = pub.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger r = BigInteger.ONE.shiftLeft(2048);
        BigInteger rr = r.multiply(r).mod(n);

        // n0inv = -n^(-1) mod 2^32
        BigInteger n0inv = n.mod(r32).modInverse(r32).negate().mod(r32);

        int[] nWords = new int[WORDS];
        int[] rrWords = new int[WORDS];
        BigInteger nRem = n;
        BigInteger rrRem = rr;
        for (int i = 0; i < WORDS; i++) {
            nWords[i] = nRem.mod(r32).intValue();
            nRem = nRem.shiftRight(32);
            rrWords[i] = rrRem.mod(r32).intValue();
            rrRem = rrRem.shiftRight(32);
        }

        ByteBuffer buf = ByteBuffer.allocate(4 + 4 + KEY_BYTES + KEY_BYTES + 4).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(WORDS);
        buf.putInt(n0inv.intValue());
        for (int w : nWords) buf.putInt(w);
        for (int w : rrWords) buf.putInt(w);
        buf.putInt(pub.getPublicExponent().intValue());
        return buf.array();
    }

    private static byte[] readAll(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int off = 0;
            while (off < data.length) {
                int r = fis.read(data, off, data.length - off);
                if (r < 0) break;
                off += r;
            }
            return data;
        }
    }

    private static void writeAll(File f, byte[] data) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        }
    }
}
