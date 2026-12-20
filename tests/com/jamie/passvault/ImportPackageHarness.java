package com.jamie.passvault;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Keyo-package.zip 导入 harness：清空/换机无凭证时靠 zip 内
 *  key 解密恢复（v4 与旧版容器）、key 换行容忍、key 错误口径、
 *  只有 keyo、无数据拒绝、优先 .keyo、路径穿越拒绝。 */
public class ImportPackageHarness {
    static int pass = 0, fail = 0;
    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static File makeZip(File dir, String name, String[] names,
            byte[][] contents) throws Exception {
        File zip = new File(dir, name);
        try (ZipOutputStream out = new ZipOutputStream(
                new FileOutputStream(zip))) {
            for (int i = 0; i < names.length; i++) {
                out.putNextEntry(new ZipEntry(names[i]));
                out.write(contents[i]);
                out.closeEntry();
            }
        }
        return zip;
    }

    public static void main(String[] args) throws Exception {
        String credential = "Ab3$xyZ9qW7eRtYu1234";
        File tmp = Files.createTempDirectory("keyo-package-harness")
                .toFile();
        try {
            run(tmp, credential);
        } finally {
            ExportPack.deleteTree(tmp);
        }
        System.out.println(pass + "/" + (pass + fail) + " passed");
        if (fail > 0) System.exit(1);
    }

    static void run(File tmp, String credential) throws Exception {
        // 源库：一条登录 + 隐藏凭证，载荷含凭证（恢复后认领）
        List<Vault.Item> items = new ArrayList<>();
        Vault.Item login = new Vault.Item();
        login.type = "login";
        login.title = "Google";
        login.user = "user@example.com";
        login.pass = "login-secret";
        items.add(login);
        Vault.Item cred = ExportRecord.createCredentialRecord(items,
                credential);
        ExportPack.AvatarCollector collector =
                new ExportPack.AvatarCollector(new File(tmp, "collect"));
        String packedJson = ExportPayload.toJsonPacked(items,
                new ArrayList<>(), true, cred.id,
                ExportRecord.SOURCE_RANDOM, i -> null, null,
                collector);

        // v4 .keyo
        ByteArrayOutputStream keyoOut = new ByteArrayOutputStream();
        OutputStream enc = ExportCrypto.encryptingStream(keyoOut,
                credential.toCharArray());
        ExportPack.writePack(enc, "json",
                packedJson.getBytes(StandardCharsets.UTF_8),
                collector.files);
        enc.close();
        byte[] keyoV4 = keyoOut.toByteArray();

        // 1) zip(keyo v4 + key 带换行空白) 往返：key 解密出原载荷
        File zip1 = makeZip(tmp, "Keyo-package.zip",
                new String[]{"keyo-json-20261220.keyo", "key"},
                new byte[][]{keyoV4,
                        ("  " + credential + "\r\n")
                                .getBytes(StandardCharsets.UTF_8)});
        byte[] head = new byte[5];
        try (InputStream in = new FileInputStream(zip1)) {
            check("zip magic detected", in.read(head) == 5
                    && ImportPackage.isZip(head));
        }
        ImportPackage.Result r1 = ImportPackage.extract(zip1,
                new File(tmp, "data1.bin"));
        check("zip v4 has key trimmed", r1.hasKey()
                && credential.equals(new String(r1.key)));
        check("zip v4 data name", r1.dataName.endsWith(".keyo"));
        ExportPack.Result unpacked;
        try (InputStream in = ExportCrypto.decryptingStream(
                new FileInputStream(r1.dataFile), r1.key)) {
            unpacked = ExportPack.readPack(in, new File(tmp, "unpack1"));
        }
        String roundTrip = new String(Files.readAllBytes(
                unpacked.dataFile.toPath()), StandardCharsets.UTF_8);
        check("zip v4 key decrypt roundtrip",
                packedJson.equals(roundTrip));
        // 空库无凭证：包内凭证应被认领为当前凭证（一证永证）
        check("empty vault adopts packaged credential",
                ExportRecord.shouldAdoptImported(new ArrayList<>(),
                        null, cred));
        Arrays.fill(r1.key, '\0');

        // 2) key 错误：解密必失败（MainActivity 转手动口径）
        File zip2 = makeZip(tmp, "wrong-key.zip",
                new String[]{"backup.keyo", "key.txt"},
                new byte[][]{keyoV4,
                        "wrong-credential-0000\n"
                                .getBytes(StandardCharsets.UTF_8)});
        ImportPackage.Result r2 = ImportPackage.extract(zip2,
                new File(tmp, "data2.bin"));
        check("key.txt recognized", r2.hasKey());
        boolean wrongRejected = false;
        try (InputStream in = ExportCrypto.decryptingStream(
                new FileInputStream(r2.dataFile), r2.key)) {
            ExportPack.readPack(in, new File(tmp, "unpack2"));
        } catch (Exception e) { wrongRejected = true; }
        check("wrong key rejected for manual fallback",
                wrongRejected);
        Arrays.fill(r2.key, '\0');

        // 3) zip 只有 keyo：无 key，走隐藏凭证自动/手动
        File zip3 = makeZip(tmp, "only-keyo.zip",
                new String[]{"backup.keyo"}, new byte[][]{keyoV4});
        ImportPackage.Result r3 = ImportPackage.extract(zip3,
                new File(tmp, "data3.bin"));
        check("zip only keyo has no key", !r3.hasKey()
                && Arrays.equals(keyoV4,
                        Files.readAllBytes(r3.dataFile.toPath())));

        // 4) zip 无数据文件：明确拒绝
        File zip4 = makeZip(tmp, "no-data.zip",
                new String[]{"key", "readme.txt"},
                new byte[][]{credential.getBytes(
                        StandardCharsets.UTF_8),
                        "hi".getBytes(StandardCharsets.UTF_8)});
        int code4 = -1;
        try {
            ImportPackage.extract(zip4, new File(tmp, "data4.bin"));
        } catch (ImportPackage.PackageException e) { code4 = e.code; }
        check("zip without data rejected",
                code4 == ImportPackage.ERR_NO_DATA);

        // 5) 旧版容器 keyo + key：同样自动解密
        byte[] keyoOld = ExportCrypto.encryptText("json", packedJson,
                credential.toCharArray());
        File zip5 = makeZip(tmp, "old-package.zip",
                new String[]{"key", "old.keyo"},
                new byte[][]{("\uFEFF" + credential + "\n")
                        .getBytes(StandardCharsets.UTF_8), keyoOld});
        ImportPackage.Result r5 = ImportPackage.extract(zip5,
                new File(tmp, "data5.bin"));
        ExportCrypto.Result dec5 = ExportCrypto.decrypt(
                Files.readAllBytes(r5.dataFile.toPath()), r5.key);
        check("legacy keyo + key decrypts (BOM tolerated)",
                packedJson.equals(new String(dec5.payload,
                        StandardCharsets.UTF_8)));
        Arrays.fill(r5.key, '\0');

        // 6) keyo+csv+json 多数据：优先 .keyo
        File zip6 = makeZip(tmp, "multi.zip",
                new String[]{"keyo.csv", "keyo.json", "backup.keyo",
                        "key"},
                new byte[][]{"a,b".getBytes(StandardCharsets.UTF_8),
                        "{}".getBytes(StandardCharsets.UTF_8), keyoV4,
                        credential.getBytes(StandardCharsets.UTF_8)});
        ImportPackage.Result r6 = ImportPackage.extract(zip6,
                new File(tmp, "data6.bin"));
        check("keyo preferred over csv/json",
                "backup.keyo".equals(r6.dataName) && r6.hasKey());
        Arrays.fill(r6.key, '\0');

        // 7) 路径穿越条目拒绝
        File zip7 = makeZip(tmp, "evil.zip",
                new String[]{"../backup.keyo", "key"},
                new byte[][]{keyoV4,
                        credential.getBytes(StandardCharsets.UTF_8)});
        int code7 = -1;
        try {
            ImportPackage.extract(zip7, new File(tmp, "data7.bin"));
        } catch (ImportPackage.PackageException e) { code7 = e.code; }
        check("path traversal rejected",
                code7 == ImportPackage.ERR_UNSAFE);

        // 8) 损坏 zip 明确拒绝
        File bad = new File(tmp, "bad.zip");
        Files.write(bad.toPath(),
                "PK\u0003\u0004garbage".getBytes(
                        StandardCharsets.UTF_8));
        int code8 = -1;
        try {
            ImportPackage.extract(bad, new File(tmp, "data8.bin"));
        } catch (ImportPackage.PackageException e) { code8 = e.code; }
        check("corrupt zip rejected",
                code8 == ImportPackage.ERR_BAD_ZIP);
    }
}
