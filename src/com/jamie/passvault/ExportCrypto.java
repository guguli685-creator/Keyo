package com.jamie.passvault;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** 导出加密容器 .keyo：用户可控开关开启后，CSV/JSON 导出先封装再落盘。
 *
 *  新导出 v4 二进制打包（Jamie 定版）：magic "KEYO"(4) + ver(1)
 *  + kdfId(1) + iterations(4, BE) + keyBits(2, BE) + flags(1,
 *  bit1=pack) + saltLen(1) + salt + nonceLen(1) + baseNonce
 *  + chunkSize(4, BE)，随后分块帧：frameLen(4, BE) + AES-128-GCM
 *  密文(含 tag)。内层明文是 zip 打包（ExportPack：data 条目文字
 *  引用头像哈希 + 头像独立二进制文件去重），不再 base64 塞 JSON。
 *  分块流式加解密，内存只占一块，条目再多不整包塞内存；每块
 *  nonce 由 baseNonce 异或块序号派生，AAD=头+序号+末块标记+
 *  明文长，防重排/截断/拼接。AES-128（Jamie 定版：随机生成
 *  不可编辑，导出加密用 128；整库加密仍 AES-256 不动）。
 *  v3（gzip 载荷）/v2/v1 旧文件导入按版本分辨兼容解密，
 *  容器头整体作 AAD，篡改任一字节解密失败。
 *
 *  KDF 选 PBKDF2-HMAC-SHA256 600k：Argon2id 需原生库（多 ABI 体积）
 *  或自写 Blake2b 内存硬实现，可靠性不划算；PBKDF2 是平台标准实现，
 *  参数写进容器头，后续可升级迭代数或换 KDF（kdfId 路由）。 */
public final class ExportCrypto {
    static final byte[] MAGIC = {'K', 'E', 'Y', 'O'};
    static final int VERSION = 3; // byte[] encrypt() 仍产 v3（兼容测试/旧路）
    static final int VERSION_PACK = 4;
    static final int FLAG_GZIP = 1;
    static final int FLAG_PACK = 2;
    static final int CHUNK_SIZE = 65536;
    // 解压上限防恶意压缩包弹：载荷再大也远低于此
    static final int MAX_PAYLOAD = 256 * 1024 * 1024;
    static final int KEY_BITS = 128;
    static final int KDF_PBKDF2_SHA256 = 1;
    static final int ITERATIONS = 600000;
    static final int SALT_LEN = 16;
    static final int NONCE_LEN = 12;
    // 导入侧参数上限：防恶意文件用天文数字迭代数卡死导入
    static final int MAX_ITERATIONS = 5000000;
    static final int MIN_ITERATIONS = 100000;

    public static final class Result {
        public final String kind; // "csv" / "json"
        public final byte[] payload;
        Result(String kind, byte[] payload) {
            this.kind = kind;
            this.payload = payload;
        }
    }

    private ExportCrypto() { }

    /** 按内容 magic 判断是否加密容器，不看扩展名。 */
    public static boolean isEncrypted(byte[] data) {
        if (data == null || data.length < MAGIC.length) return false;
        for (int i = 0; i < MAGIC.length; i++)
            if (data[i] != MAGIC[i]) return false;
        return true;
    }

    /** 容器版本（文件头前 5 字节即可判），非容器返回 -1。 */
    public static int versionOf(byte[] head) {
        if (!isEncrypted(head) || head.length < 5) return -1;
        return head[4] & 0xFF;
    }

    // ---------- v4 分块流式加解密 ----------
    // 导出边打包边加密写暂存文件，导入流式解密解包，
    // 内存峰值只占一块（CHUNK_SIZE），不随包大小线性涨。

    /** v4 加密流：close() 写末块帧并 flush，不关底层流
     *  （调用方负责 sync/close 底层文件）。 */
    public static OutputStream encryptingStream(OutputStream out,
            char[] password) throws Exception {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[SALT_LEN];
        byte[] baseNonce = new byte[NONCE_LEN];
        random.nextBytes(salt);
        random.nextBytes(baseNonce);
        byte[] header = headerV4(ITERATIONS, salt, baseNonce);
        byte[] key = derive(password, salt, ITERATIONS, KEY_BITS);
        out.write(header);
        return new ChunkEncryptStream(out, header, key, baseNonce);
    }

    /** v4 解密流：构造时读头校验参数，帧逐块解密；
     *  密码错/篡改/重排/截断在读到该块时抛 IOException，
     *  调用方解包完成前不落任何数据。 */
    public static InputStream decryptingStream(InputStream in,
            char[] password) throws Exception {
        byte[] fixed = readFully(in, 13);
        if (!isEncrypted(fixed)) throw new Exception("not keyo container");
        int version = fixed[4] & 0xFF;
        int kdfId = fixed[5] & 0xFF;
        if (version != VERSION_PACK)
            throw new Exception("not v4 pack container");
        if (kdfId != KDF_PBKDF2_SHA256)
            throw new Exception("unsupported kdf");
        int iterations = be32(fixed, 6);
        if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS)
            throw new Exception("bad kdf params");
        int keyBits = ((fixed[10] & 0xFF) << 8) | (fixed[11] & 0xFF);
        if (keyBits != 128 && keyBits != 256)
            throw new Exception("bad key bits");
        if ((fixed[12] & 0xFF) != FLAG_PACK)
            throw new Exception("bad flags");
        int saltLen = readFully(in, 1)[0] & 0xFF;
        if (saltLen < 16 || saltLen > 32)
            throw new Exception("bad salt");
        byte[] salt = readFully(in, saltLen);
        int nonceLen = readFully(in, 1)[0] & 0xFF;
        if (nonceLen != NONCE_LEN) throw new Exception("bad nonce");
        byte[] baseNonce = readFully(in, nonceLen);
        byte[] chunkBytes = readFully(in, 4);
        int chunkSize = be32(chunkBytes, 0);
        if (chunkSize < 1024 || chunkSize > 1024 * 1024)
            throw new Exception("bad chunk size");
        java.io.ByteArrayOutputStream h =
                new java.io.ByteArrayOutputStream();
        h.write(fixed); h.write(saltLen); h.write(salt);
        h.write(nonceLen); h.write(baseNonce); h.write(chunkBytes);
        byte[] key = derive(password, salt, iterations, keyBits);
        return new ChunkDecryptStream(in, h.toByteArray(), key,
                baseNonce, chunkSize);
    }

    private static byte[] headerV4(int iterations, byte[] salt,
            byte[] baseNonce) {
        byte[] h = new byte[MAGIC.length + 2 + 4 + 2 + 1 + 1
                + salt.length + 1 + baseNonce.length + 4];
        int p = 0;
        System.arraycopy(MAGIC, 0, h, p, MAGIC.length);
        p += MAGIC.length;
        h[p++] = (byte) VERSION_PACK;
        h[p++] = (byte) KDF_PBKDF2_SHA256;
        put32(h, p, iterations); p += 4;
        h[p++] = (byte) (KEY_BITS >>> 8);
        h[p++] = (byte) KEY_BITS;
        h[p++] = (byte) FLAG_PACK;
        h[p++] = (byte) salt.length;
        System.arraycopy(salt, 0, h, p, salt.length);
        p += salt.length;
        h[p++] = (byte) baseNonce.length;
        System.arraycopy(baseNonce, 0, h, p, baseNonce.length);
        p += baseNonce.length;
        put32(h, p, CHUNK_SIZE);
        return h;
    }

    private static void put32(byte[] b, int p, int v) {
        b[p] = (byte) (v >>> 24);
        b[p + 1] = (byte) (v >>> 16);
        b[p + 2] = (byte) (v >>> 8);
        b[p + 3] = (byte) v;
    }

    private static int be32(byte[] b, int p) {
        return ((b[p] & 0xFF) << 24) | ((b[p + 1] & 0xFF) << 16)
                | ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
    }

    private static byte[] readFully(InputStream in, int n)
            throws IOException {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            int r = in.read(b, got, n - got);
            if (r < 0) throw new IOException("truncated container");
            got += r;
        }
        return b;
    }

    /** 块 nonce：baseNonce 末 8 字节异或块序号，每块唯一。 */
    private static byte[] chunkNonce(byte[] base, long index) {
        byte[] nonce = base.clone();
        for (int i = 0; i < 8; i++)
            nonce[nonce.length - 1 - i] ^=
                    (byte) (index >>> (8 * i));
        return nonce;
    }

    /** 块 AAD：容器头 + 序号 + 末块标记 + 明文长，
     *  重排/截断/拼接任一帧 tag 必失败。 */
    private static byte[] chunkAad(byte[] header, long index,
            boolean isFinal, int plainLen) {
        byte[] aad = new byte[header.length + 8 + 1 + 4];
        System.arraycopy(header, 0, aad, 0, header.length);
        int p = header.length;
        for (int i = 7; i >= 0; i--) aad[p++] = (byte) (index >>> (8 * i));
        aad[p++] = (byte) (isFinal ? 1 : 0);
        put32(aad, p, plainLen);
        return aad;
    }

    private static final class ChunkEncryptStream extends OutputStream {
        private final OutputStream out;
        private final byte[] header;
        private final byte[] key;
        private final byte[] baseNonce;
        private final byte[] pending = new byte[CHUNK_SIZE];
        private int pendingLen = 0;
        private long index = 0;
        private boolean closed = false;

        ChunkEncryptStream(OutputStream out, byte[] header,
                byte[] key, byte[] baseNonce) {
            this.out = out;
            this.header = header;
            this.key = key;
            this.baseNonce = baseNonce;
        }

        @Override public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override public void write(byte[] b, int off, int len)
                throws IOException {
            if (closed) throw new IOException("stream closed");
            while (len > 0) {
                if (pendingLen == CHUNK_SIZE) flushChunk(false);
                int take = Math.min(len, CHUNK_SIZE - pendingLen);
                System.arraycopy(b, off, pending, pendingLen, take);
                pendingLen += take;
                off += take;
                len -= take;
            }
        }

        private void flushChunk(boolean isFinal) throws IOException {
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE,
                        new SecretKeySpec(key, "AES"),
                        new GCMParameterSpec(128,
                                chunkNonce(baseNonce, index)));
                cipher.updateAAD(chunkAad(header, index, isFinal,
                        pendingLen));
                byte[] ct = cipher.doFinal(pending, 0, pendingLen);
                byte[] lenBytes = new byte[4];
                put32(lenBytes, 0, ct.length);
                out.write(lenBytes);
                out.write(ct);
                index++;
                pendingLen = 0;
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException("encrypt chunk failed", e);
            }
        }

        @Override public void flush() throws IOException {
            out.flush();
        }

        @Override public void close() throws IOException {
            if (closed) return;
            closed = true;
            try {
                flushChunk(true);
                out.flush();
            } finally {
                Arrays.fill(key, (byte) 0);
                Arrays.fill(pending, (byte) 0);
            }
        }
    }

    private static final class ChunkDecryptStream extends InputStream {
        private final InputStream in;
        private final byte[] header;
        private final byte[] key;
        private final byte[] baseNonce;
        private final int chunkSize;
        private byte[] plain = new byte[0];
        private int plainPos = 0;
        private long index = 0;
        private boolean sawFinal = false;
        private boolean eof = false;

        ChunkDecryptStream(InputStream in, byte[] header, byte[] key,
                byte[] baseNonce, int chunkSize) {
            this.in = in;
            this.header = header;
            this.key = key;
            this.baseNonce = baseNonce;
            this.chunkSize = chunkSize;
        }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n < 0 ? -1 : one[0] & 0xFF;
        }

        @Override public int read(byte[] b, int off, int len)
                throws IOException {
            if (len == 0) return 0;
            while (plainPos >= plain.length) {
                if (eof) return -1;
                nextChunk();
            }
            int take = Math.min(len, plain.length - plainPos);
            System.arraycopy(plain, plainPos, b, off, take);
            plainPos += take;
            return take;
        }

        private void nextChunk() throws IOException {
            if (sawFinal) { eof = true; return; }
            byte[] lenBytes = new byte[4];
            int got = 0;
            while (got < 4) {
                int r = in.read(lenBytes, got, 4 - got);
                if (r < 0)
                    throw new IOException(
                            "truncated container: missing final chunk");
                got += r;
            }
            int frameLen = be32(lenBytes, 0);
            int plainLen = frameLen - 16;
            if (plainLen < 0 || plainLen > chunkSize)
                throw new IOException("bad chunk frame length");
            byte[] ct = readFully(in, frameLen);
            // 明文不满一块必是末块；满块两种都试，AAD 标记定真伪
            boolean[] tries = plainLen < chunkSize
                    ? new boolean[]{true}
                    : new boolean[]{false, true};
            Exception last = null;
            for (boolean isFinal : tries) {
                try {
                    Cipher cipher =
                            Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE,
                            new SecretKeySpec(key, "AES"),
                            new GCMParameterSpec(128,
                                    chunkNonce(baseNonce, index)));
                    cipher.updateAAD(chunkAad(header, index, isFinal,
                            plainLen));
                    plain = cipher.doFinal(ct);
                    plainPos = 0;
                    index++;
                    if (isFinal) {
                        sawFinal = true;
                        if (in.read() >= 0)
                            throw new IOException(
                                    "trailing data after final chunk");
                    }
                    return;
                } catch (IOException e) {
                    throw e;
                } catch (Exception e) {
                    last = e;
                }
            }
            throw new IOException(
                    "decrypt failed: wrong password or corrupted file",
                    last);
        }

        @Override public void close() throws IOException {
            Arrays.fill(key, (byte) 0);
            in.close();
        }
    }

    public static byte[] encrypt(String kind, byte[] payload, char[] password)
            throws Exception {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[SALT_LEN];
        byte[] nonce = new byte[NONCE_LEN];
        random.nextBytes(salt);
        random.nextBytes(nonce);
        byte[] header = header(ITERATIONS, salt, nonce);
        byte[] zipped = gzip(payload);
        byte[] inner = new byte[1 + zipped.length];
        inner[0] = (byte) ("json".equals(kind) ? 2 : 1);
        System.arraycopy(zipped, 0, inner, 1, zipped.length);
        byte[] key = derive(password, salt, ITERATIONS, KEY_BITS);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, nonce));
            cipher.updateAAD(header);
            byte[] ct = cipher.doFinal(inner);
            byte[] out = new byte[header.length + ct.length];
            System.arraycopy(header, 0, out, 0, header.length);
            System.arraycopy(ct, 0, out, header.length, ct.length);
            return out;
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(inner, (byte) 0);
        }
    }

    /** 解密并验完整性；密码错/篡改/截断/参数异常一律抛异常，
     *  调用方不改现有数据。 */
    public static Result decrypt(byte[] data, char[] password) throws Exception {
        if (!isEncrypted(data)) throw new Exception("not keyo container");
        int p = MAGIC.length;
        if (data.length < p + 2 + 4 + 1 + 1) throw new Exception("truncated");
        int version = data[p++] & 0xFF;
        int kdfId = data[p++] & 0xFF;
        if (version == VERSION_PACK)
            throw new Exception("v4 pack: use decryptingStream");
        if (version != 1 && version != 2 && version != VERSION)
            throw new Exception("unsupported version");
        if (kdfId != KDF_PBKDF2_SHA256) throw new Exception("unsupported kdf");
        int iterations = ((data[p] & 0xFF) << 24) | ((data[p + 1] & 0xFF) << 16)
                | ((data[p + 2] & 0xFF) << 8) | (data[p + 3] & 0xFF);
        p += 4;
        if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS)
            throw new Exception("bad kdf params");
        // v1 无 keyBits 字段，固定 AES-256；v2 按头内 keyBits 分辨
        int keyBits = 256;
        int flags = 0;
        if (version >= 2) {
            if (data.length < p + 2) throw new Exception("truncated");
            keyBits = ((data[p] & 0xFF) << 8) | (data[p + 1] & 0xFF);
            p += 2;
            if (keyBits != 128 && keyBits != 256)
                throw new Exception("bad key bits");
        }
        if (version == VERSION) {
            if (data.length < p + 1) throw new Exception("truncated");
            flags = data[p++] & 0xFF;
            if ((flags & ~FLAG_GZIP) != 0)
                throw new Exception("bad flags");
        }
        int saltLen = data[p++] & 0xFF;
        if (saltLen < 16 || saltLen > 32 || data.length < p + saltLen + 1)
            throw new Exception("truncated");
        byte[] salt = Arrays.copyOfRange(data, p, p + saltLen);
        p += saltLen;
        int nonceLen = data[p++] & 0xFF;
        if (nonceLen != NONCE_LEN || data.length < p + nonceLen + 16 + 1)
            throw new Exception("truncated");
        byte[] nonce = Arrays.copyOfRange(data, p, p + nonceLen);
        p += nonceLen;
        byte[] header = Arrays.copyOfRange(data, 0, p);
        byte[] key = derive(password, salt, iterations, keyBits);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, nonce));
            cipher.updateAAD(header);
            byte[] inner = cipher.doFinal(data, p, data.length - p);
            if (inner.length < 1) throw new Exception("empty payload");
            String kind;
            if (inner[0] == 1) kind = "csv";
            else if (inner[0] == 2) kind = "json";
            else throw new Exception("bad payload format");
            byte[] payload = Arrays.copyOfRange(inner, 1, inner.length);
            if ((flags & FLAG_GZIP) != 0) payload = gunzip(payload);
            return new Result(kind, payload);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private static byte[] header(int iterations, byte[] salt, byte[] nonce) {
        byte[] h = new byte[MAGIC.length + 2 + 4 + 2 + 1 + 1
                + salt.length + 1 + nonce.length];
        int p = 0;
        System.arraycopy(MAGIC, 0, h, p, MAGIC.length);
        p += MAGIC.length;
        h[p++] = (byte) VERSION;
        h[p++] = (byte) KDF_PBKDF2_SHA256;
        h[p++] = (byte) (iterations >>> 24);
        h[p++] = (byte) (iterations >>> 16);
        h[p++] = (byte) (iterations >>> 8);
        h[p++] = (byte) iterations;
        h[p++] = (byte) (KEY_BITS >>> 8);
        h[p++] = (byte) KEY_BITS;
        h[p++] = (byte) FLAG_GZIP;
        h[p++] = (byte) salt.length;
        System.arraycopy(salt, 0, h, p, salt.length);
        p += salt.length;
        h[p++] = (byte) nonce.length;
        System.arraycopy(nonce, 0, h, p, nonce.length);
        return h;
    }

    private static byte[] derive(char[] password, byte[] salt,
            int iterations, int keyBits) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyBits);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    static byte[] gzip(byte[] data) throws Exception {
        java.io.ByteArrayOutputStream buf =
                new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream gz =
                new java.util.zip.GZIPOutputStream(buf)) {
            gz.write(data);
        }
        return buf.toByteArray();
    }

    static byte[] gunzip(byte[] data) throws Exception {
        java.io.ByteArrayOutputStream buf =
                new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPInputStream gz =
                new java.util.zip.GZIPInputStream(
                        new java.io.ByteArrayInputStream(data))) {
            byte[] chunk = new byte[65536];
            int n;
            while ((n = gz.read(chunk)) > 0) {
                if (buf.size() + n > MAX_PAYLOAD)
                    throw new Exception("payload too large");
                buf.write(chunk, 0, n);
            }
        }
        return buf.toByteArray();
    }

    /** 载荷文本便捷入口（导出内容本就是 UTF-8 文本）。 */
    public static byte[] encryptText(String kind, String text, char[] password)
            throws Exception {
        return encrypt(kind, text.getBytes(StandardCharsets.UTF_8), password);
    }
}
