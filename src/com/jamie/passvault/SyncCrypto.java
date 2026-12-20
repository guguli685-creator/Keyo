package com.jamie.passvault;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** 离线同步配对与加密：二维码一次性密钥 + 临时 ECDH(P-256) 经
 *  HKDF(HMAC-SHA256) 派生双向会话密钥，帧 AES-256-GCM 加密，
 *  序号进 AAD 防重放/乱序。纯 Java，可桌面实测。 */
public final class SyncCrypto {
    private SyncCrypto() {}

    public static final int PROTOCOL_VERSION = 1;
    public static final String QR_PREFIX = "KEYOSYNC1.";
    public static final int MAX_FRAME_BYTES = 1024 * 1024;
    public static final int CHUNK_BYTES = 256 * 1024;

    public static class QrData {
        public int version;
        public long expiresAt;
        public int port;
        public final List<String> ips = new ArrayList<>();
        public byte[] oneTimeKey;
        public byte[] hostPublicKey;
    }

    public static String encodeQr(QrData q) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buf);
        out.writeInt(q.version);
        out.writeLong(q.expiresAt);
        out.writeInt(q.port);
        out.writeInt(q.ips.size());
        for (String ip : q.ips) {
            byte[] b = ip.getBytes(StandardCharsets.UTF_8);
            out.writeInt(b.length); out.write(b);
        }
        out.writeInt(q.oneTimeKey.length); out.write(q.oneTimeKey);
        out.writeInt(q.hostPublicKey.length); out.write(q.hostPublicKey);
        out.flush();
        return QR_PREFIX + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(buf.toByteArray());
    }

    public static QrData parseQr(String text) throws IOException {
        if (text == null) throw new IOException("empty qr");
        String t = text.trim();
        if (!t.startsWith(QR_PREFIX)) throw new IOException("not keyo sync qr");
        byte[] raw;
        try {
            raw = Base64.getUrlDecoder().decode(t.substring(QR_PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new IOException("bad qr encoding");
        }
        if (raw.length > 8192) throw new IOException("qr too large");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
        QrData q = new QrData();
        q.version = in.readInt();
        if (q.version != PROTOCOL_VERSION)
            throw new IOException("unsupported sync version");
        q.expiresAt = in.readLong();
        q.port = in.readInt();
        if (q.port < 1 || q.port > 65535) throw new IOException("bad port");
        int ipCount = in.readInt();
        if (ipCount < 1 || ipCount > 16) throw new IOException("bad ip list");
        for (int i = 0; i < ipCount; i++) {
            int len = in.readInt();
            if (len < 1 || len > 64) throw new IOException("bad ip");
            byte[] b = new byte[len];
            in.readFully(b);
            q.ips.add(new String(b, StandardCharsets.UTF_8));
        }
        q.oneTimeKey = readBytes(in, 64);
        if (q.oneTimeKey.length < 32) throw new IOException("weak pairing key");
        q.hostPublicKey = readBytes(in, 512);
        if (q.hostPublicKey.length < 32) throw new IOException("bad host key");
        return q;
    }

    private static byte[] readBytes(DataInputStream in, int max) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > max) throw new IOException("bytes too large");
        byte[] b = new byte[len];
        in.readFully(b);
        return b;
    }

    /** 只连私网/链路本地：10/8、172.16/12、192.168/16、169.254/16、
     *  IPv6 ULA fc00::/7、链路本地 fe80::/10。公网地址一律拒绝。 */
    public static boolean isPrivateOrLinkLocal(String ip) {
        try {
            InetAddress addr = InetAddress.getByName(ip);
            byte[] b = addr.getAddress();
            if (b.length == 4) {
                int a = b[0] & 0xff, c = b[1] & 0xff;
                if (a == 10) return true;
                if (a == 172 && c >= 16 && c <= 31) return true;
                if (a == 192 && c == 168) return true;
                if (a == 169 && c == 254) return true;
                return false;
            }
            if (b.length == 16) {
                int a = b[0] & 0xff, c = b[1] & 0xff;
                if ((a & 0xfe) == 0xfc) return true; // ULA
                if (a == 0xfe && (c & 0xc0) == 0x80) return true; // link-local
                return false;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isLoopback(String ip) {
        try {
            return InetAddress.getByName(ip).isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- ECDH + HKDF ----------
    public static KeyPair newKeyPair() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
        return gen.generateKeyPair();
    }

    public static byte[] publicKeyBytes(KeyPair pair) {
        return pair.getPublic().getEncoded();
    }

    public static PublicKey parsePublicKey(byte[] encoded) throws Exception {
        return KeyFactory.getInstance("EC")
                .generatePublic(new X509EncodedKeySpec(encoded));
    }

    static byte[] hmacSha256(byte[] key, byte[]... parts) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        for (byte[] part : parts) mac.update(part);
        return mac.doFinal();
    }

    /** HKDF-HMAC-SHA256（RFC 5869）自实现。 */
    public static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length)
            throws Exception {
        if (salt == null || salt.length == 0) salt = new byte[32];
        byte[] prk = hmacSha256(salt, ikm);
        ByteArrayOutputStream okm = new ByteArrayOutputStream();
        byte[] t = new byte[0];
        int counter = 1;
        while (okm.size() < length) {
            ByteArrayOutputStream msg = new ByteArrayOutputStream();
            msg.write(t);
            if (info != null) msg.write(info);
            msg.write(counter++);
            t = hmacSha256(prk, msg.toByteArray());
            okm.write(t);
        }
        return Arrays.copyOf(okm.toByteArray(), length);
    }

    public static class SessionKeys {
        public byte[] hostToGuest;
        public byte[] guestToHost;
    }

    /** ECDH 共享秘密 + 二维码一次性密钥共同派生双向会话密钥。 */
    public static SessionKeys deriveKeys(KeyPair mine, byte[] peerPublic,
                                         byte[] oneTimeKey,
                                         byte[] hostPublic, byte[] guestPublic)
            throws Exception {
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(mine.getPrivate());
        agreement.doPhase(parsePublicKey(peerPublic), true);
        byte[] shared = agreement.generateSecret();
        ByteArrayOutputStream ikm = new ByteArrayOutputStream();
        ikm.write(shared);
        ikm.write(oneTimeKey);
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update(hostPublic);
        sha.update(guestPublic);
        byte[] salt = sha.digest();
        SessionKeys keys = new SessionKeys();
        keys.hostToGuest = hkdf(ikm.toByteArray(), salt,
                "KeyoSync1 host->guest".getBytes(StandardCharsets.UTF_8), 32);
        keys.guestToHost = hkdf(ikm.toByteArray(), salt,
                "KeyoSync1 guest->host".getBytes(StandardCharsets.UTF_8), 32);
        Arrays.fill(shared, (byte) 0);
        return keys;
    }

    /** 6 位确认码：由双方公钥 + 一次性密钥派生，两台一致。 */
    public static String confirmCode(byte[] hostPublic, byte[] guestPublic,
                                     byte[] oneTimeKey) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update("KeyoSyncConfirm1".getBytes(StandardCharsets.UTF_8));
        sha.update(hostPublic);
        sha.update(guestPublic);
        sha.update(oneTimeKey);
        byte[] d = sha.digest();
        long v = ((d[0] & 0xffL) << 24) | ((d[1] & 0xffL) << 16)
                | ((d[2] & 0xffL) << 8) | (d[3] & 0xffL);
        return String.format("%06d", v % 1000000L);
    }

    /** 握手证明：证明对方持有二维码一次性密钥。 */
    public static byte[] helloProof(byte[] oneTimeKey, String role,
                                    byte[] hostPublic, byte[] guestPublic)
            throws Exception {
        return hmacSha256(oneTimeKey,
                ("KeyoSyncHello1 " + role).getBytes(StandardCharsets.UTF_8),
                hostPublic, guestPublic);
    }

    public static boolean constantTimeEquals(byte[] a, byte[] b) {
        return a != null && b != null && MessageDigest.isEqual(a, b);
    }

    // ---------- AES-GCM 帧 ----------
    public static class Frame {
        public int type;
        public byte[] payload;
    }

    /** 单方向帧加解密：序号递增进 nonce 与 AAD，乱序/重放/篡改必失败。 */
    public static class FrameCipher {
        private final byte[] key;
        private final int direction; // 0 host->guest, 1 guest->host
        private long sendSeq = 0;
        private long recvSeq = 0;

        public FrameCipher(byte[] key, int direction) {
            this.key = key.clone();
            this.direction = direction;
        }

        private byte[] nonce(long seq) {
            byte[] nonce = new byte[12];
            for (int i = 0; i < 8; i++)
                nonce[i] = (byte) (seq >>> (56 - i * 8));
            nonce[8] = (byte) direction;
            return nonce;
        }
        private byte[] aad(long seq) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try {
                buf.write("KEYOSYNC1".getBytes(StandardCharsets.UTF_8));
                buf.write(direction);
                DataOutputStream out = new DataOutputStream(buf);
                out.writeLong(seq);
                out.flush();
            } catch (IOException ignored) { }
            return buf.toByteArray();
        }

        public synchronized byte[] encrypt(int type, byte[] payload)
                throws Exception {
            ByteArrayOutputStream plain = new ByteArrayOutputStream();
            plain.write(type);
            if (payload != null) plain.write(payload);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, nonce(sendSeq)));
            cipher.updateAAD(aad(sendSeq));
            byte[] ct = cipher.doFinal(plain.toByteArray());
            sendSeq++;
            if (ct.length > MAX_FRAME_BYTES)
                throw new IOException("frame too large");
            return ct;
        }

        public synchronized Frame decrypt(byte[] ciphertext) throws Exception {
            if (ciphertext == null || ciphertext.length > MAX_FRAME_BYTES)
                throw new IOException("frame too large");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, nonce(recvSeq)));
            cipher.updateAAD(aad(recvSeq));
            byte[] plain = cipher.doFinal(ciphertext); // 篡改/乱序在此抛错
            recvSeq++;
            if (plain.length < 1) throw new IOException("empty frame");
            Frame frame = new Frame();
            frame.type = plain[0] & 0xff;
            frame.payload = Arrays.copyOfRange(plain, 1, plain.length);
            return frame;
        }
    }

    // ---------- gzip 快照 ----------
    public static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        GZIPOutputStream gz = new GZIPOutputStream(buf);
        gz.write(data);
        gz.close();
        byte[] out = buf.toByteArray();
        if (out.length > SyncCore.MAX_SNAPSHOT_BYTES)
            throw new IOException("snapshot too large");
        return out;
    }

    public static byte[] gunzip(byte[] data) throws IOException {
        if (data == null || data.length > SyncCore.MAX_SNAPSHOT_BYTES)
            throw new IOException("snapshot too large");
        GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(data));
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = gz.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
            if (buf.size() > SyncCore.MAX_SNAPSHOT_BYTES)
                throw new IOException("snapshot too large");
        }
        gz.close();
        return buf.toByteArray();
    }
}
