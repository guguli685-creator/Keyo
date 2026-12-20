package com.jamie.passvault;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** v4 二进制打包 harness：1000 条目+200 头像引用（50 唯一去重）
 *  流式导出导入往返、体积对比 v3、旧版兼容、篡改/截断/重排
 *  拒绝、路径穿越/哈希校验、分块流式断言（内存不随包线性涨）。 */
public class ExportPackHarness {
    static int pass = 0, fail = 0;
    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static byte[] avatarBlob(int seed, int size) {
        byte[] b = new byte[size];
        new Random(seed).nextBytes(b);
        b[0] = (byte) 0xFF; b[1] = (byte) 0xD8; // JPEG magic
        return b;
    }

    public static void main(String[] args) throws Exception {
        char[] pw = "hidden-credential-password".toCharArray();
        File tmp = Files.createTempDirectory("keyo-pack-harness")
                .toFile();
        try {
            run(tmp, pw);
        } finally {
            ExportPack.deleteTree(tmp);
        }
        System.out.println(pass + "/" + (pass + fail) + " passed");
        if (fail > 0) System.exit(1);
    }

    static void run(File tmp, char[] pw) throws Exception {
        // 1000 条目：700 login / 200 totp / 99 card / 1 隐藏凭证
        // 200 头像引用轮用 50 张唯一头像，资料头像与其中一张相同
        List<Vault.Item> items = new ArrayList<>();
        List<Vault.Folder> folders = new ArrayList<>();
        Vault.Folder folder = new Vault.Folder();
        folder.name = "google"; folder.icon = "star"; folder.color = 3;
        folders.add(folder);
        Map<String, byte[]> avatarByName = new HashMap<>();
        byte[][] uniqueAvatars = new byte[50][];
        for (int i = 0; i < 50; i++)
            uniqueAvatars[i] = avatarBlob(1000 + i, 8192);
        int avatarRefs = 0;
        for (int i = 0; i < 999; i++) {
            Vault.Item it = new Vault.Item();
            it.title = "条目" + i;
            it.user = "user" + i + "@example.com";
            it.pass = "pw-" + i + "-secret";
            it.url = "https://site" + i + ".example.com/login";
            it.folderId = folder.id;
            if (i < 700) it.type = "login";
            else if (i < 900) {
                it.type = "totp";
                it.totp = "JBSWY3DPEHPK3PXP";
            } else it.type = "card";
            if (avatarRefs < 200) {
                it.avatar = "av" + avatarRefs + ".jpg";
                avatarByName.put(it.avatar,
                        uniqueAvatars[avatarRefs % 50]);
                avatarRefs++;
            }
            items.add(it);
        }
        Vault.Item cred = ExportRecord.createCredentialRecord(items,
                new String(pw));
        ExportPayload.AvatarProvider provider =
                i -> avatarByName.get(i.avatar);
        ExportPayload.Profile profile = new ExportPayload.Profile(
                "苏婉晴", uniqueAvatars[0]);

        int expect = ExportPayload.total(
                ExportPayload.counts(items, true));
        int expectAvatars = ExportPayload.avatarCountAvailable(
                items, true, provider, profile);
        check("1000 items expected", expect == 1000);
        check("201 avatar refs expected (200+profile)",
                expectAvatars == 201);

        // JSON 打包：引用写哈希、收集器去重到 50 份
        File collectDir = new File(tmp, "collect");
        ExportPack.AvatarCollector collector =
                new ExportPack.AvatarCollector(collectDir);
        String packedJson = ExportPayload.toJsonPacked(items, folders,
                true, cred.id, ExportRecord.SOURCE_RANDOM, provider,
                profile, collector);
        check("packed json refs count",
                ExportPayload.payloadAvatarCount("json", packedJson)
                        == 201);
        check("packed json item count",
                ExportPayload.payloadCount("json", packedJson) == 1000);
        check("collector dedup 201 refs -> 50 files",
                collector.refs == 201 && collector.files.size() == 50);
        check("packed json has no base64 avatar",
                !packedJson.contains(java.util.Base64.getEncoder()
                        .encodeToString(uniqueAvatars[1]).substring(0, 64)));
        check("packed json carries sha256 refs",
                packedJson.contains("sha256:"));

        // v4 流式加密写文件
        File keyo = new File(tmp, "backup.keyo");
        try (FileOutputStream fos = new FileOutputStream(keyo)) {
            OutputStream enc = ExportCrypto.encryptingStream(fos, pw);
            ExportPack.writePack(enc, "json",
                    packedJson.getBytes(StandardCharsets.UTF_8),
                    collector.files);
            enc.close();
            fos.getFD().sync();
        }
        byte[] head = new byte[5];
        try (InputStream in = new FileInputStream(keyo)) {
            int got = in.read(head);
            check("v4 header version", got == 5
                    && ExportCrypto.versionOf(head) == 4);
        }

        // 体积对比 v3：同数据 base64 JSON + gzip 容器
        String legacyJson = ExportPayload.toJson(items, folders, true,
                cred.id, ExportRecord.SOURCE_RANDOM, provider, profile);
        byte[] v3 = ExportCrypto.encryptText("json", legacyJson, pw);
        System.out.println("volume v3=" + v3.length
                + " v4=" + keyo.length()
                + " plainJsonB64="
                + legacyJson.getBytes(StandardCharsets.UTF_8).length
                + " packedJson="
                + packedJson.getBytes(StandardCharsets.UTF_8).length);
        check("v4 smaller than v3", keyo.length() < v3.length);
        // 旧 v3 仍可解（兼容）
        ExportCrypto.Result r3 = ExportCrypto.decrypt(v3, pw);
        check("legacy v3 still decrypts", "json".equals(r3.kind)
                && legacyJson.equals(new String(r3.payload,
                        StandardCharsets.UTF_8)));

        // v4 流式解密解包往返逐项一致
        File unpackDir = new File(tmp, "unpack");
        ExportPack.Result result;
        try (InputStream in = ExportCrypto.decryptingStream(
                new FileInputStream(keyo), pw)) {
            result = ExportPack.readPack(in, unpackDir);
        }
        String roundTrip = new String(Files.readAllBytes(
                result.dataFile.toPath()), StandardCharsets.UTF_8);
        check("v4 roundtrip kind/data exact", "json".equals(result.kind)
                && packedJson.equals(roundTrip));
        check("v4 roundtrip avatar files deduped 50",
                result.avatars.size() == 50);
        boolean avatarsExact = true;
        for (byte[] blob : uniqueAvatars) {
            File f = result.avatars.get(ExportPack.sha256Hex(blob));
            if (f == null || !Arrays.equals(
                    Files.readAllBytes(f.toPath()), blob))
                avatarsExact = false;
        }
        check("v4 roundtrip avatar bytes exact", avatarsExact);
        check("v4 roundtrip counts",
                ExportPayload.payloadCount("json", roundTrip) == 1000
                && ExportPayload.payloadAvatarCount("json", roundTrip)
                        == 201);

        // CSV 打包往返（小样本，含资料行引用）
        File collect2 = new File(tmp, "collect2");
        ExportPack.AvatarCollector collector2 =
                new ExportPack.AvatarCollector(collect2);
        String packedCsv = ExportPayload.toCsvPacked(items, folders,
                true, provider, profile, collector2);
        check("packed csv counts",
                ExportPayload.payloadCount("csv", packedCsv) == 1000
                && ExportPayload.payloadAvatarCount("csv", packedCsv)
                        == 201
                && collector2.files.size() == 50);
        ByteArrayOutputStream csvOut = new ByteArrayOutputStream();
        OutputStream encCsv = ExportCrypto.encryptingStream(csvOut, pw);
        ExportPack.writePack(encCsv, "csv",
                packedCsv.getBytes(StandardCharsets.UTF_8),
                collector2.files);
        encCsv.close();
        ExportPack.Result csvResult;
        try (InputStream in = ExportCrypto.decryptingStream(
                new ByteArrayInputStream(csvOut.toByteArray()), pw)) {
            csvResult = ExportPack.readPack(in, new File(tmp, "unpack2"));
        }
        check("v4 csv roundtrip exact", "csv".equals(csvResult.kind)
                && packedCsv.equals(new String(Files.readAllBytes(
                        csvResult.dataFile.toPath()),
                        StandardCharsets.UTF_8)));

        // 分块流式断言：写满两块多，close 前已有帧落盘；
        // 解密读首字节不需吞完整包（内存只占一块）
        CountingOut counting = new CountingOut();
        OutputStream encStream = ExportCrypto.encryptingStream(
                counting, pw);
        byte[] big = new byte[ExportCrypto.CHUNK_SIZE * 2 + 12345];
        new Random(7).nextBytes(big);
        encStream.write(big);
        check("encrypt streams frames before close",
                counting.count > ExportCrypto.CHUNK_SIZE);
        encStream.close();
        byte[] container = counting.bytes();
        CountingIn countingIn = new CountingIn(
                new ByteArrayInputStream(container));
        InputStream decStream = ExportCrypto.decryptingStream(
                countingIn, pw);
        byte[] first = new byte[100];
        int readFirst = decStream.read(first);
        check("decrypt yields before consuming whole input",
                readFirst == 100
                && countingIn.count < container.length);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(first);
        byte[] buf = new byte[65536];
        int n;
        while ((n = decStream.read(buf)) > 0) all.write(buf, 0, n);
        decStream.close();
        check("chunk stream roundtrip exact",
                Arrays.equals(big, all.toByteArray()));

        // 篡改分块 / 截断 / 重排 / 尾随数据 / 错密码一律拒绝
        byte[] keyoBytes = Files.readAllBytes(keyo.toPath());
        check("tampered chunk rejected",
                throwsOnPack(flip(keyoBytes, keyoBytes.length / 2), pw,
                        tmp));
        check("truncated rejected", throwsOnPack(
                Arrays.copyOf(keyoBytes, keyoBytes.length - 10), pw,
                tmp));
        check("trailing data rejected", throwsOnPack(
                Arrays.copyOf(keyoBytes, keyoBytes.length + 1), pw,
                tmp));
        check("reordered chunks rejected",
                throwsOnPack(swapFirstFrames(keyoBytes), pw, tmp));
        check("wrong password rejected", throwsOnPack(keyoBytes,
                "wrong-password".toCharArray(), tmp));

        // 路径穿越 / 哈希不符 / 超大头像条目拒绝
        check("path traversal entry rejected", throwsOnPack(
                craftPack(pw, "../evil.txt", new byte[]{1}), pw, tmp));
        String fakeHash = ExportPack.sha256Hex(new byte[]{9, 9, 9});
        check("avatar hash mismatch rejected", throwsOnPack(
                craftPack(pw, "avatars/" + fakeHash + ".jpg",
                        avatarBlob(5, 1024)), pw, tmp));
        String bigHash = ExportPack.sha256Hex(
                avatarBlob(6, 2 * 1024 * 1024 + 1));
        check("oversized avatar entry rejected", throwsOnPack(
                craftPack(pw, "avatars/" + bigHash + ".jpg",
                        avatarBlob(6, 2 * 1024 * 1024 + 1)), pw, tmp));
    }

    static byte[] flip(byte[] data, int at) {
        byte[] copy = data.clone();
        copy[at] ^= 0x01;
        return copy;
    }

    /** 交换前两帧（头长按 v4 布局解析），序号 AAD 应拒绝。 */
    static byte[] swapFirstFrames(byte[] data) {
        int p = 13;
        int saltLen = data[p++] & 0xFF;
        p += saltLen;
        int nonceLen = data[p++] & 0xFF;
        p += nonceLen + 4;
        int frame1Len = 4 + be32(data, p);
        int frame2Len = 4 + be32(data, p + frame1Len);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(data, 0, p);
        out.write(data, p + frame1Len, frame2Len);
        out.write(data, p, frame1Len);
        out.write(data, p + frame1Len + frame2Len,
                data.length - p - frame1Len - frame2Len);
        return out.toByteArray();
    }

    static int be32(byte[] b, int p) {
        return ((b[p] & 0xFF) << 24) | ((b[p + 1] & 0xFF) << 16)
                | ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
    }

    /** 构造含恶意条目的 v4 包（meta/data 正常 + 一条坏条目）。 */
    static byte[] craftPack(char[] pw, String entryName, byte[] entryData)
            throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        OutputStream enc = ExportCrypto.encryptingStream(raw, pw);
        ZipOutputStream zip = new ZipOutputStream(enc);
        zip.putNextEntry(new ZipEntry("meta.json"));
        zip.write("{\"keyoPack\":4,\"kind\":\"csv\"}"
                .getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry("data.csv"));
        zip.write("name,url\n".getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry(entryName));
        zip.write(entryData);
        zip.closeEntry();
        zip.finish();
        zip.flush();
        enc.close();
        return raw.toByteArray();
    }

    static boolean throwsOnPack(byte[] data, char[] pw, File tmp) {
        File dir = new File(tmp, "reject-" + System.nanoTime());
        try (InputStream in = ExportCrypto.decryptingStream(
                new ByteArrayInputStream(data), pw)) {
            ExportPack.readPack(in, dir);
            return false;
        } catch (Exception e) {
            return true;
        } finally {
            ExportPack.deleteTree(dir);
        }
    }

    static final class CountingOut extends FilterOutputStream {
        final ByteArrayOutputStream sink = new ByteArrayOutputStream();
        long count = 0;
        CountingOut() { super(new ByteArrayOutputStream()); }
        @Override public void write(byte[] b, int off, int len) {
            sink.write(b, off, len);
            count += len;
        }
        @Override public void write(int b) {
            sink.write(b);
            count++;
        }
        byte[] bytes() { return sink.toByteArray(); }
    }

    static final class CountingIn extends FilterInputStream {
        long count = 0;
        CountingIn(InputStream in) { super(in); }
        @Override public int read(byte[] b, int off, int len)
                throws java.io.IOException {
            int n = super.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }
        @Override public int read() throws java.io.IOException {
            int n = super.read();
            if (n >= 0) count++;
            return n;
        }
    }
}
