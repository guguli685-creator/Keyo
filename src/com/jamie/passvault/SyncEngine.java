package com.jamie.passvault;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;

/** 离线同步传输引擎：同一 Wi-Fi 局域网直连，不经任何服务器。
 *  主机显示配对码等待连接，客机扫码连接；握手验一次性密钥，
 *  两台显示同一 6 位确认码、都确认后才交换加密快照、各自合并落库。
 *  纯 Java（socket/加密），可在桌面 loopback 实跑完整一轮。 */
public class SyncEngine {
    public static final String STATE_WAITING = "waiting";
    public static final String STATE_CONNECTING = "connecting";
    public static final String STATE_CONFIRM = "confirm";
    public static final String STATE_SYNCING = "syncing";
    public static final String STATE_DONE = "done";
    public static final String STATE_FAILED = "failed";

    public static final String ERR_EXPIRED = "expired";
    public static final String ERR_BAD_QR = "bad_qr";
    public static final String ERR_NOT_PRIVATE = "not_private";
    public static final String ERR_CONNECT = "connect_failed";
    public static final String ERR_PEER_CANCEL = "peer_cancel";
    public static final String ERR_CANCELLED = "cancelled";
    public static final String ERR_TIMEOUT = "timeout";
    public static final String ERR_PROTOCOL = "protocol";
    public static final String ERR_TOO_LARGE = "too_large";
    public static final String ERR_APPLY = "apply_failed";

    private static final int MSG_HELLO = 1;
    private static final int MSG_HELLO_ACK = 2;
    private static final int MSG_CONFIRM = 3;
    private static final int MSG_CHUNK = 4;
    private static final int MSG_SNAPSHOT_END = 5;
    private static final int MSG_MERGED_HASH = 6;
    private static final int MSG_DONE = 7;
    private static final int MSG_CANCEL = 8;
    private static final int MSG_ERROR = 9;

    public static class SyncException extends Exception {
        public final String code;
        public SyncException(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    public interface Listener {
        void onQrReady(String payload, long expiresAt);
        void onState(String state);
        /** 阻塞等待用户确认（引擎线程调用），返回 true 才继续传输。 */
        boolean awaitConfirm(String code);
        void onComplete(SyncCore.MergeResult result);
        void onError(String code, String detail);
    }

    public interface LocalData {
        SyncCore.Snapshot snapshot() throws Exception;
        /** 合并结果落库（备份/保存/失败恢复由实现方负责）。 */
        void apply(SyncCore.MergeResult merged, SyncCore.Snapshot localUsed,
                   SyncCore.Snapshot remote) throws Exception;
    }

    private final Listener listener;
    private final LocalData localData;
    volatile boolean cancelled = false;
    private volatile ServerSocket serverSocket;
    private volatile Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private final Object writeLock = new Object();
    private SyncCrypto.FrameCipher sendCipher;
    private SyncCrypto.FrameCipher recvCipher;

    // 超时（毫秒），测试可调小
    int acceptTimeoutMs = 120000;
    int connectTimeoutMs = 4000;
    int handshakeTimeoutMs = 30000;
    int confirmReadTimeoutMs = 90000;
    int dataTimeoutMs = 60000;
    boolean allowLoopbackForTest = false;

    public SyncEngine(Listener listener, LocalData localData) {
        this.listener = listener;
        this.localData = localData;
    }

    public void cancel() {
        cancelled = true;
        closeQuietly(serverSocket);
        closeQuietly(socket);
    }

    private static void closeQuietly(java.io.Closeable c) {
        try { if (c != null) c.close(); } catch (Exception ignored) { }
    }

    /** 本机局域网候选 IP：只取私网/链路本地 IPv4 与 IPv6 ULA，
     *  wlan/eth 接口优先。无候选返回空表（不在 Wi-Fi）。 */
    public static List<String> localCandidateIps() {
        List<String[]> found = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> ifaces =
                    NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName() == null ? "" : ni.getName();
                int rank = name.startsWith("wlan") ? 0
                        : name.startsWith("eth") ? 1 : 2;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    String host = addr.getHostAddress();
                    if (host == null) continue;
                    int zone = host.indexOf('%');
                    if (zone >= 0) host = host.substring(0, zone);
                    if (SyncCrypto.isPrivateOrLinkLocal(host)
                            && addr.getAddress().length == 4)
                        found.add(new String[]{String.valueOf(rank), host});
                    else if (SyncCrypto.isPrivateOrLinkLocal(host)
                            && addr.getAddress().length == 16
                            && (addr.getAddress()[0] & 0xfe) == 0xfc)
                        found.add(new String[]{String.valueOf(rank + 3), host});
                }
            }
        } catch (Exception ignored) { }
        Collections.sort(found, new Comparator<String[]>() {
            public int compare(String[] a, String[] b) {
                int byRank = a[0].compareTo(b[0]);
                return byRank != 0 ? byRank : a[1].compareTo(b[1]);
            }
        });
        List<String> out = new ArrayList<>();
        for (String[] pair : found)
            if (!out.contains(pair[1])) out.add(pair[1]);
        return out;
    }

    // ---------- 主机：显示配对码 ----------
    public void runHost() {
        try {
            List<String> ips = localCandidateIps();
            if (allowLoopbackForTest) ips.add(0, "127.0.0.1");
            if (ips.isEmpty())
                throw new SyncException(ERR_CONNECT, "no lan address");
            KeyPair pair = SyncCrypto.newKeyPair();
            byte[] hostPublic = SyncCrypto.publicKeyBytes(pair);
            byte[] oneTime = new byte[32];
            new SecureRandom().nextBytes(oneTime);
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(
                    InetAddress.getByName("0.0.0.0"), 0), 1);
            long expiresAt = System.currentTimeMillis() + acceptTimeoutMs;
            SyncCrypto.QrData qr = new SyncCrypto.QrData();
            qr.version = SyncCrypto.PROTOCOL_VERSION;
            qr.expiresAt = expiresAt;
            qr.port = serverSocket.getLocalPort();
            qr.ips.addAll(ips);
            qr.oneTimeKey = oneTime;
            qr.hostPublicKey = hostPublic;
            listener.onQrReady(SyncCrypto.encodeQr(qr), expiresAt);
            listener.onState(STATE_WAITING);
            serverSocket.setSoTimeout(acceptTimeoutMs);
            Socket accepted;
            try {
                accepted = serverSocket.accept();
            } catch (SocketTimeoutException e) {
                throw new SyncException(ERR_EXPIRED, "pairing code expired");
            }
            socket = accepted;
            closeQuietly(serverSocket);
            serverSocket = null;
            String remoteIp = accepted.getInetAddress() == null ? ""
                    : accepted.getInetAddress().getHostAddress();
            if (!SyncCrypto.isPrivateOrLinkLocal(remoteIp)
                    && !(allowLoopbackForTest && SyncCrypto.isLoopback(remoteIp)))
                throw new SyncException(ERR_NOT_PRIVATE, "peer not on lan");
            checkCancelled();
            listener.onState(STATE_CONNECTING);
            openStreams();
            socket.setSoTimeout(handshakeTimeoutMs);
            // 客机 HELLO：版本 + 客机公钥 + 一次性密钥证明
            byte[] hello = readPlainFrame(MSG_HELLO);
            DataInputStream helloIn = new DataInputStream(
                    new java.io.ByteArrayInputStream(hello));
            int version = helloIn.readInt();
            if (version != SyncCrypto.PROTOCOL_VERSION)
                throw new SyncException(ERR_PROTOCOL, "version mismatch");
            byte[] guestPublic = readLenBytes(helloIn, 512);
            byte[] proof = readLenBytes(helloIn, 64);
            byte[] expected = SyncCrypto.helloProof(oneTime, "guest",
                    hostPublic, guestPublic);
            if (!SyncCrypto.constantTimeEquals(proof, expected))
                throw new SyncException(ERR_PROTOCOL, "bad pairing proof");
            ByteArrayOutputStream ackBuf = new ByteArrayOutputStream();
            DataOutputStream ackOut = new DataOutputStream(ackBuf);
            ackOut.writeInt(SyncCrypto.PROTOCOL_VERSION);
            byte[] ackProof = SyncCrypto.helloProof(oneTime, "host",
                    hostPublic, guestPublic);
            ackOut.writeInt(ackProof.length); ackOut.write(ackProof);
            ackOut.flush();
            writePlainFrame(MSG_HELLO_ACK, ackBuf.toByteArray());
            SyncCrypto.SessionKeys keys = SyncCrypto.deriveKeys(pair,
                    guestPublic, oneTime, hostPublic, guestPublic);
            sendCipher = new SyncCrypto.FrameCipher(keys.hostToGuest, 0);
            recvCipher = new SyncCrypto.FrameCipher(keys.guestToHost, 1);
            String code = SyncCrypto.confirmCode(hostPublic, guestPublic, oneTime);
            runSession(true, code);
        } catch (SyncException e) {
            reportError(e);
        } catch (Exception e) {
            reportError(wrap(e));
        } finally {
            closeQuietly(serverSocket);
            closeQuietly(socket);
        }
    }

    // ---------- 客机：扫码连接 ----------
    public void runGuest(String qrText) {
        try {
            SyncCrypto.QrData qr;
            try {
                qr = SyncCrypto.parseQr(qrText);
            } catch (IOException e) {
                throw new SyncException(ERR_BAD_QR, e.getMessage());
            }
            if (System.currentTimeMillis() > qr.expiresAt)
                throw new SyncException(ERR_EXPIRED, "pairing code expired");
            for (String ip : qr.ips) {
                if (!SyncCrypto.isPrivateOrLinkLocal(ip)
                        && !(allowLoopbackForTest && SyncCrypto.isLoopback(ip)))
                    throw new SyncException(ERR_NOT_PRIVATE, "not a lan address");
            }
            listener.onState(STATE_CONNECTING);
            KeyPair pair = SyncCrypto.newKeyPair();
            byte[] guestPublic = SyncCrypto.publicKeyBytes(pair);
            Exception lastError = null;
            boolean connected = false;
            for (String ip : qr.ips) {
                checkCancelled();
                Socket candidate = new Socket();
                try {
                    candidate.connect(new InetSocketAddress(
                            InetAddress.getByName(ip), qr.port),
                            connectTimeoutMs);
                    socket = candidate;
                    openStreams();
                    socket.setSoTimeout(handshakeTimeoutMs);
                    ByteArrayOutputStream helloBuf = new ByteArrayOutputStream();
                    DataOutputStream helloOut = new DataOutputStream(helloBuf);
                    helloOut.writeInt(SyncCrypto.PROTOCOL_VERSION);
                    helloOut.writeInt(guestPublic.length);
                    helloOut.write(guestPublic);
                    byte[] proof = SyncCrypto.helloProof(qr.oneTimeKey,
                            "guest", qr.hostPublicKey, guestPublic);
                    helloOut.writeInt(proof.length); helloOut.write(proof);
                    helloOut.flush();
                    writePlainFrame(MSG_HELLO, helloBuf.toByteArray());
                    byte[] ack = readPlainFrame(MSG_HELLO_ACK);
                    DataInputStream ackIn = new DataInputStream(
                            new java.io.ByteArrayInputStream(ack));
                    int version = ackIn.readInt();
                    if (version != SyncCrypto.PROTOCOL_VERSION)
                        throw new SyncException(ERR_PROTOCOL, "version mismatch");
                    byte[] ackProof = readLenBytes(ackIn, 64);
                    byte[] expected = SyncCrypto.helloProof(qr.oneTimeKey,
                            "host", qr.hostPublicKey, guestPublic);
                    if (!SyncCrypto.constantTimeEquals(ackProof, expected))
                        throw new SyncException(ERR_PROTOCOL, "bad host proof");
                    connected = true;
                    break;
                } catch (SyncException e) {
                    lastError = e;
                    closeQuietly(candidate);
                    socket = null;
                    if (ERR_PROTOCOL.equals(e.code)) throw e;
                } catch (Exception e) {
                    lastError = e;
                    closeQuietly(candidate);
                    socket = null;
                }
            }
            if (!connected)
                throw new SyncException(ERR_CONNECT,
                        lastError == null ? "connect failed"
                                : String.valueOf(lastError.getMessage()));
            SyncCrypto.SessionKeys keys = SyncCrypto.deriveKeys(pair,
                    qr.hostPublicKey, qr.oneTimeKey,
                    qr.hostPublicKey, guestPublic);
            sendCipher = new SyncCrypto.FrameCipher(keys.guestToHost, 1);
            recvCipher = new SyncCrypto.FrameCipher(keys.hostToGuest, 0);
            String code = SyncCrypto.confirmCode(qr.hostPublicKey,
                    guestPublic, qr.oneTimeKey);
            runSession(false, code);
        } catch (SyncException e) {
            reportError(e);
        } catch (Exception e) {
            reportError(wrap(e));
        } finally {
            closeQuietly(socket);
        }
    }

    /** 确认 + 快照交换 + 合并落库。客机先发快照，主机后发，避免双写死锁。 */
    private void runSession(boolean host, String code) throws Exception {
        listener.onState(STATE_CONFIRM);
        boolean mine = listener.awaitConfirm(code);
        checkCancelled();
        writeEncrypted(MSG_CONFIRM, new byte[]{(byte) (mine ? 1 : 0)});
        if (!mine) {
            throw new SyncException(ERR_CANCELLED, "cancelled by user");
        }
        socket.setSoTimeout(confirmReadTimeoutMs);
        SyncCrypto.Frame confirm = readEncrypted();
        if (confirm.type == MSG_CANCEL)
            throw new SyncException(ERR_PEER_CANCEL, "peer cancelled");
        if (confirm.type != MSG_CONFIRM || confirm.payload.length < 1
                || confirm.payload[0] == 0)
            throw new SyncException(ERR_PEER_CANCEL, "peer did not confirm");
        checkCancelled();
        listener.onState(STATE_SYNCING);
        socket.setSoTimeout(dataTimeoutMs);
        SyncCore.Snapshot local = localData.snapshot();
        byte[] localGzip = SyncCrypto.gzip(SyncCore.encodeSnapshot(local));
        SyncCore.Snapshot remote;
        if (host) {
            remote = receiveSnapshot();
            checkCancelled();
            sendSnapshot(localGzip);
        } else {
            sendSnapshot(localGzip);
            checkCancelled();
            remote = receiveSnapshot();
        }
        SyncCore.MergeResult merged = SyncCore.merge(local, remote);
        writeEncrypted(MSG_MERGED_HASH,
                merged.mergedHash.getBytes(StandardCharsets.UTF_8));
        SyncCrypto.Frame hashFrame = readEncrypted();
        if (hashFrame.type == MSG_CANCEL)
            throw new SyncException(ERR_PEER_CANCEL, "peer cancelled");
        if (hashFrame.type == MSG_ERROR)
            throw new SyncException(ERR_PEER_CANCEL, "peer failed");
        if (hashFrame.type != MSG_MERGED_HASH)
            throw new SyncException(ERR_PROTOCOL, "expected merged hash");
        String peerHash = new String(hashFrame.payload, StandardCharsets.UTF_8);
        if (!peerHash.equals(merged.mergedHash)) {
            try { writeEncrypted(MSG_ERROR, new byte[0]); }
            catch (Exception ignored) { }
            throw new SyncException(ERR_PROTOCOL, "merged result mismatch");
        }
        checkCancelled();
        try {
            localData.apply(merged, local, remote);
        } catch (Exception e) {
            try { writeEncrypted(MSG_ERROR, new byte[0]); }
            catch (Exception ignored) { }
            throw new SyncException(ERR_APPLY,
                    e.getMessage() == null ? "apply failed" : e.getMessage());
        }
        writeEncrypted(MSG_DONE, new byte[0]);
        SyncCrypto.Frame done = readEncrypted();
        if (done.type == MSG_ERROR)
            throw new SyncException(ERR_PEER_CANCEL, "peer apply failed");
        if (done.type != MSG_DONE)
            throw new SyncException(ERR_PROTOCOL, "expected done");
        listener.onState(STATE_DONE);
        listener.onComplete(merged);
    }

    private void sendSnapshot(byte[] gzip) throws Exception {
        int offset = 0;
        while (offset < gzip.length) {
            checkCancelled();
            int len = Math.min(SyncCrypto.CHUNK_BYTES, gzip.length - offset);
            byte[] chunk = new byte[len];
            System.arraycopy(gzip, offset, chunk, 0, len);
            writeEncrypted(MSG_CHUNK, chunk);
            offset += len;
        }
        ByteArrayOutputStream endBuf = new ByteArrayOutputStream();
        DataOutputStream endOut = new DataOutputStream(endBuf);
        endOut.writeInt(gzip.length);
        byte[] hash = SyncCore.sha256Hex(gzip)
                .getBytes(StandardCharsets.UTF_8);
        endOut.writeInt(hash.length); endOut.write(hash);
        endOut.flush();
        writeEncrypted(MSG_SNAPSHOT_END, endBuf.toByteArray());
    }

    private SyncCore.Snapshot receiveSnapshot() throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (true) {
            checkCancelled();
            SyncCrypto.Frame frame = readEncrypted();
            if (frame.type == MSG_CANCEL)
                throw new SyncException(ERR_PEER_CANCEL, "peer cancelled");
            if (frame.type == MSG_CHUNK) {
                if (frame.payload.length > SyncCrypto.CHUNK_BYTES)
                    throw new SyncException(ERR_TOO_LARGE, "chunk too large");
                buf.write(frame.payload);
                if (buf.size() > SyncCore.MAX_SNAPSHOT_BYTES)
                    throw new SyncException(ERR_TOO_LARGE, "snapshot too large");
            } else if (frame.type == MSG_SNAPSHOT_END) {
                DataInputStream endIn = new DataInputStream(
                        new java.io.ByteArrayInputStream(frame.payload));
                int total = endIn.readInt();
                byte[] hash = readLenBytes(endIn, 128);
                byte[] gzip = buf.toByteArray();
                if (total != gzip.length)
                    throw new SyncException(ERR_PROTOCOL, "snapshot truncated");
                String expected = new String(hash, StandardCharsets.UTF_8);
                if (!expected.equals(SyncCore.sha256Hex(gzip)))
                    throw new SyncException(ERR_PROTOCOL, "snapshot hash mismatch");
                try {
                    return SyncCore.decodeSnapshot(SyncCrypto.gunzip(gzip));
                } catch (IOException e) {
                    throw new SyncException(ERR_PROTOCOL, e.getMessage());
                }
            } else {
                throw new SyncException(ERR_PROTOCOL, "unexpected frame");
            }
        }
    }

    // ---------- 帧读写 ----------
    private void openStreams() throws IOException {
        socket.setTcpNoDelay(true);
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(socket.getOutputStream());
    }

    private void writePlainFrame(int type, byte[] payload) throws IOException {
        synchronized (writeLock) {
            out.writeInt(payload.length + 1);
            out.writeByte(type);
            out.write(payload);
            out.flush();
        }
    }

    private byte[] readPlainFrame(int expectedType) throws Exception {
        int len = in.readInt();
        if (len < 1 || len > SyncCrypto.MAX_FRAME_BYTES)
            throw new SyncException(ERR_PROTOCOL, "bad frame length");
        int type = in.readUnsignedByte();
        byte[] payload = new byte[len - 1];
        in.readFully(payload);
        if (type != expectedType)
            throw new SyncException(ERR_PROTOCOL, "unexpected handshake frame");
        return payload;
    }

    private void writeEncrypted(int type, byte[] payload) throws Exception {
        byte[] ct = sendCipher.encrypt(type, payload);
        synchronized (writeLock) {
            out.writeInt(ct.length);
            out.write(ct);
            out.flush();
        }
    }

    private SyncCrypto.Frame readEncrypted() throws Exception {
        int len;
        try {
            len = in.readInt();
        } catch (SocketTimeoutException e) {
            throw new SyncException(ERR_TIMEOUT, "read timeout");
        } catch (EOFException e) {
            throw new SyncException(cancelled ? ERR_CANCELLED : ERR_CONNECT,
                    "connection closed");
        }
        if (len < 1 || len > SyncCrypto.MAX_FRAME_BYTES)
            throw new SyncException(ERR_PROTOCOL, "bad frame length");
        byte[] ct = new byte[len];
        in.readFully(ct);
        try {
            return recvCipher.decrypt(ct);
        } catch (Exception e) {
            throw new SyncException(ERR_PROTOCOL, "frame authentication failed");
        }
    }

    private static byte[] readLenBytes(DataInputStream in, int max)
            throws IOException {
        int len = in.readInt();
        if (len < 0 || len > max) throw new IOException("bytes too large");
        byte[] b = new byte[len];
        in.readFully(b);
        return b;
    }

    private void checkCancelled() throws SyncException {
        if (cancelled) throw new SyncException(ERR_CANCELLED, "cancelled");
    }

    private SyncException wrap(Exception e) {
        if (cancelled) return new SyncException(ERR_CANCELLED, "cancelled");
        if (e instanceof SocketTimeoutException)
            return new SyncException(ERR_TIMEOUT, "timeout");
        if (e instanceof IOException)
            return new SyncException(ERR_CONNECT,
                    e.getMessage() == null ? "connection failed" : e.getMessage());
        return new SyncException(ERR_PROTOCOL,
                e.getMessage() == null ? e.toString() : e.getMessage());
    }

    private void reportError(SyncException e) {
        listener.onState(STATE_FAILED);
        listener.onError(e.code, e.getMessage() == null ? "" : e.getMessage());
    }
}
