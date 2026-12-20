package com.jamie.passvault;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Keyo-package.zip 导出 harness：与 v1.56 导入配对——导出包
 *  结构（.keyo + key 两文件）、key 内容与隐藏凭证一致、空库
 *  导入往返恢复条目载荷与凭证认领、无/弱凭证拦截。 */
public class ExportPackageHarness {
    static int pass = 0, fail = 0;
    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] args) throws Exception {
        String credential = "Ab3$xyZ9qW7eRtYu1234";
        File tmp = Files.createTempDirectory("keyo-export-package")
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

        // 1) 导出恢复包：流式写 zip，.keyo 边加密边写条目
        File pkg = new File(tmp, ExportPackage.PACKAGE_NAME);
        try (FileOutputStream fos = new FileOutputStream(pkg)) {
            ExportPackage.writeRecoveryPackage(fos,
                    "keyo-json-20261220-1939.keyo",
                    credential.toCharArray(), zipOut -> {
                        OutputStream enc = ExportCrypto
                                .encryptingStream(zipOut,
                                        credential.toCharArray());
                        ExportPack.writePack(enc, "json",
                                packedJson.getBytes(
                                        StandardCharsets.UTF_8),
                                collector.files);
                        enc.close();
                    });
            fos.getFD().sync();
        }
        check("package is zip by magic",
                ImportPackage.isZip(readHead(pkg)));

        // 2) 包结构：恰好 .keyo + key 两文件
        List<String> names = new ArrayList<>();
        String keyText = null;
        try (ZipFile zip = new ZipFile(pkg)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                names.add(e.getName());
                if (ExportPackage.KEY_ENTRY.equals(e.getName())) {
                    try (InputStream in = zip.getInputStream(e)) {
                        keyText = new String(readAll(in),
                                StandardCharsets.UTF_8);
                    }
                }
            }
        }
        check("package has exactly keyo + key",
                names.size() == 2
                        && names.contains(
                                "keyo-json-20261220-1939.keyo")
                        && names.contains("key"));
        check("key content matches credential",
                credential.equals(keyText));

        // 3) 与 v1.56 导入往返：key 解密出原载荷，空库认领凭证
        ImportPackage.Result r = ImportPackage.extract(pkg,
                new File(tmp, "data.bin"));
        check("import reads exported key", r.hasKey()
                && credential.equals(new String(r.key)));
        ExportPack.Result unpacked;
        try (InputStream in = ExportCrypto.decryptingStream(
                new FileInputStream(r.dataFile), r.key)) {
            unpacked = ExportPack.readPack(in,
                    new File(tmp, "unpack"));
        }
        String roundTrip = new String(Files.readAllBytes(
                unpacked.dataFile.toPath()), StandardCharsets.UTF_8);
        check("export-import roundtrip payload",
                packedJson.equals(roundTrip));
        check("empty vault adopts packaged credential",
                ExportRecord.shouldAdoptImported(new ArrayList<>(),
                        null, cred));
        Arrays.fill(r.key, '\0');

        // 4) 无凭证 / 弱凭证拦截：不写包
        check("no credential blocked",
                !ExportPackage.credentialUsable(null)
                        && !ExportPackage.credentialUsable(
                                new char[0]));
        check("weak credential blocked",
                !ExportPackage.credentialUsable(
                        "short".toCharArray()));
        boolean blocked = false;
        try (FileOutputStream fos = new FileOutputStream(
                new File(tmp, "blocked.zip"))) {
            ExportPackage.writeRecoveryPackage(fos, "backup.keyo",
                    null, out -> { });
        } catch (IllegalStateException e) { blocked = true; }
        check("export without credential throws", blocked);

        // 5) 条目名穿越被剥到文件名段，非 .keyo 拒绝
        File pkg2 = new File(tmp, "pkg2.zip");
        try (FileOutputStream fos = new FileOutputStream(pkg2)) {
            ExportPackage.writeRecoveryPackage(fos,
                    "../../evil.keyo", credential.toCharArray(),
                    out -> out.write(new byte[]{1, 2, 3}));
        }
        boolean stripped = false;
        try (ZipFile zip = new ZipFile(pkg2)) {
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements())
                if ("evil.keyo".equals(en.nextElement().getName()))
                    stripped = true;
        }
        check("keyo entry name stripped to basename", stripped);
        boolean badName = false;
        try (FileOutputStream fos = new FileOutputStream(
                new File(tmp, "pkg3.zip"))) {
            ExportPackage.writeRecoveryPackage(fos, "backup.zip",
                    credential.toCharArray(), out -> { });
        } catch (Exception e) { badName = true; }
        check("non-keyo entry name rejected", badName);
    }

    static byte[] readHead(File f) throws Exception {
        byte[] head = new byte[5];
        try (InputStream in = new FileInputStream(f)) {
            int got = 0, n;
            while (got < head.length
                    && (n = in.read(head, got,
                            head.length - got)) > 0)
                got += n;
        }
        return head;
    }

    static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
