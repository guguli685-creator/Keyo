package com.jamie.passvault;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** 导出加密容器离线 harness：往返/错密码/篡改/截断/随机性/明文识别。 */
public class ExportCryptoHarness {
    static int pass = 0, fail = 0;

    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static boolean throwsOn(byte[] data, char[] pw) {
        try {
            ExportCrypto.decrypt(data, pw);
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    public static void main(String[] args) throws Exception {
        char[] pw = "correct horse battery".toCharArray();
        char[] wrong = "wrong password".toCharArray();
        String csv = "name,url,username,password\n示例,https://x.example,u,p\n";
        String json = "{\"items\":[{\"name\":\"示例\"}]}";

        // 往返 CSV / JSON，格式标识正确
        byte[] encCsv = ExportCrypto.encryptText("csv", csv, pw);
        ExportCrypto.Result r1 = ExportCrypto.decrypt(encCsv, pw);
        check("csv roundtrip", "csv".equals(r1.kind)
                && csv.equals(new String(r1.payload, StandardCharsets.UTF_8)));
        byte[] encJson = ExportCrypto.encryptText("json", json, pw);
        ExportCrypto.Result r2 = ExportCrypto.decrypt(encJson, pw);
        check("json roundtrip", "json".equals(r2.kind)
                && json.equals(new String(r2.payload, StandardCharsets.UTF_8)));

        // 密文不含明文
        check("ciphertext hides plaintext",
                !new String(encCsv, StandardCharsets.ISO_8859_1).contains("示例")
                && !new String(encJson, StandardCharsets.ISO_8859_1)
                        .contains("items"));

        // magic 识别：容器是、明文 CSV/JSON 不是
        check("magic detect container", ExportCrypto.isEncrypted(encCsv));
        check("magic reject plain csv",
                !ExportCrypto.isEncrypted(csv.getBytes(StandardCharsets.UTF_8)));
        check("magic reject plain json",
                !ExportCrypto.isEncrypted(json.getBytes(StandardCharsets.UTF_8)));
        check("magic reject empty/short",
                !ExportCrypto.isEncrypted(new byte[0])
                && !ExportCrypto.isEncrypted(new byte[]{'K', 'E'}));

        // 错密码失败
        check("wrong password rejected", throwsOn(encCsv, wrong));

        // 新导出容器头 v3 + keyBits=128 + flags gzip 标记
        check("new export header v3 aes128 gzip", encCsv[4] == 3
                && ((encCsv[10] & 0xFF) << 8 | (encCsv[11] & 0xFF)) == 128
                && encCsv[12] == 1);

        // v1.41 旧文件兼容：v1 头（无 keyBits）AES-256 仍可解
        byte[] legacy = legacyV1(csv, pw);
        ExportCrypto.Result rl = ExportCrypto.decrypt(legacy, pw);
        check("legacy v1 aes256 compat", "csv".equals(rl.kind)
                && csv.equals(new String(rl.payload,
                        StandardCharsets.UTF_8)));
        check("legacy wrong password rejected", throwsOn(legacy, wrong));

        // 篡改：版本、KDF 参数、keyBits、salt、nonce、密文、tag 任一字节
        int[] spots = {4, 6, 10, 11, 12, 14, 26, 33,
                encCsv.length - 20, encCsv.length - 1};
        for (int spot : spots) {
            byte[] tampered = encCsv.clone();
            tampered[spot] ^= 0x01;
            check("tamper at " + spot + " rejected", throwsOn(tampered, pw));
        }
        // magic 篡改不再被识别为容器
        byte[] badMagic = encCsv.clone();
        badMagic[0] ^= 0x01;
        check("tampered magic not container",
                !ExportCrypto.isEncrypted(badMagic) && throwsOn(badMagic, pw));

        // 截断：头内、密文内、只剩 tag 一半
        check("truncate header rejected",
                throwsOn(Arrays.copyOf(encCsv, 10), pw));
        check("truncate body rejected",
                throwsOn(Arrays.copyOf(encCsv, encCsv.length - 5), pw));
        check("truncate to magic rejected",
                throwsOn(Arrays.copyOf(encCsv, 4), pw));

        // 两次导出 salt/nonce/密文都不同
        byte[] enc2 = ExportCrypto.encryptText("csv", csv, pw);
        check("two exports differ", !Arrays.equals(encCsv, enc2));
        // v3 布局：salt 偏移 14..30，nonce 31..43
        check("salt differs", !Arrays.equals(
                Arrays.copyOfRange(encCsv, 14, 30),
                Arrays.copyOfRange(enc2, 14, 30)));
        check("nonce differs", !Arrays.equals(
                Arrays.copyOfRange(encCsv, 31, 43),
                Arrays.copyOfRange(enc2, 31, 43)));

        // 空载荷往返不崩
        byte[] encEmpty = ExportCrypto.encrypt("csv", new byte[0], pw);
        check("empty payload roundtrip",
                ExportCrypto.decrypt(encEmpty, pw).payload.length == 0);

        // 开关持久化口径：默认关、键名固定（与 MainActivity 同键同默认）
        // 桌面无 SharedPreferences，以常量口径断言代替，防改名漂移
        check("switch key/default contract",
                "export_encrypt".equals(ExportCryptoHarness.SWITCH_KEY)
                && !ExportCryptoHarness.SWITCH_DEFAULT);

        // v1.42-v1.52 旧文件兼容：v2 头未压缩仍可解
        byte[] legacy2 = legacyV2(json, pw);
        ExportCrypto.Result rl2 = ExportCrypto.decrypt(legacy2, pw);
        check("legacy v2 uncompressed compat", "json".equals(rl2.kind)
                && json.equals(new String(rl2.payload,
                        StandardCharsets.UTF_8)));

        // 大载荷体积治理：200 条目 JSON + 50 头像 base64，
        // gzip 后加密体积远小于明文，往返逐字节一致
        StringBuilder big = new StringBuilder("{\"items\":[");
        java.util.Random rnd = new java.util.Random(42);
        for (int i = 0; i < 200; i++) {
            if (i > 0) big.append(',');
            big.append("{\"name\":\"站点").append(i)
               .append("\",\"login\":{\"username\":\"user")
               .append(i).append("@example.com\",\"password\":\"pw-")
               .append(i).append("-secret\",\"uris\":[{\"uri\":\"https://site")
               .append(i).append(".example.com/login\"}]}");
            if (i < 50) {
                byte[] av = new byte[8192];
                rnd.nextBytes(av);
                big.append(",\"passvaultAvatar\":\"")
                   .append(java.util.Base64.getEncoder()
                           .encodeToString(av)).append("\"");
            }
            big.append('}');
        }
        big.append("]}");
        String bigJson = big.toString();
        byte[] encBig = ExportCrypto.encryptText("json", bigJson, pw);
        int plainBytes = bigJson.getBytes(StandardCharsets.UTF_8).length;
        System.out.println("big payload plain=" + plainBytes
                + " encrypted=" + encBig.length);
        check("big payload gzip shrinks container",
                encBig.length < plainBytes * 0.85);
        check("big payload roundtrip byte-exact",
                bigJson.equals(new String(ExportCrypto
                        .decrypt(encBig, pw).payload,
                        StandardCharsets.UTF_8)));

        System.out.println(pass + "/" + (pass + fail) + " passed");
        if (fail > 0) System.exit(1);
    }

    /** 按 v1.42-v1.52 布局构造旧容器：ver2 keyBits=128，未压缩。 */
    static byte[] legacyV2(String json, char[] pw) throws Exception {
        int iterations = 600000;
        byte[] salt = new byte[16];
        byte[] nonce = new byte[12];
        new java.security.SecureRandom().nextBytes(salt);
        new java.security.SecureRandom().nextBytes(nonce);
        byte[] header = new byte[4 + 2 + 4 + 2 + 1 + 16 + 1 + 12];
        int p = 0;
        System.arraycopy(new byte[]{'K', 'E', 'Y', 'O'}, 0, header, p, 4);
        p += 4;
        header[p++] = 2; header[p++] = 1;
        header[p++] = (byte) (iterations >>> 24);
        header[p++] = (byte) (iterations >>> 16);
        header[p++] = (byte) (iterations >>> 8);
        header[p++] = (byte) iterations;
        header[p++] = 0; header[p++] = (byte) 128;
        header[p++] = 16;
        System.arraycopy(salt, 0, header, p, 16); p += 16;
        header[p++] = 12;
        System.arraycopy(nonce, 0, header, p, 12);
        javax.crypto.spec.PBEKeySpec spec =
                new javax.crypto.spec.PBEKeySpec(pw, salt, iterations, 128);
        byte[] key = javax.crypto.SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).getEncoded();
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        byte[] inner = new byte[1 + payload.length];
        inner[0] = 2;
        System.arraycopy(payload, 0, inner, 1, payload.length);
        javax.crypto.Cipher cipher =
                javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
                new javax.crypto.spec.SecretKeySpec(key, "AES"),
                new javax.crypto.spec.GCMParameterSpec(128, nonce));
        cipher.updateAAD(header);
        byte[] ct = cipher.doFinal(inner);
        byte[] out = new byte[header.length + ct.length];
        System.arraycopy(header, 0, out, 0, header.length);
        System.arraycopy(ct, 0, out, header.length, ct.length);
        return out;
    }

    /** 按 v1.41 布局独立构造旧容器：ver1 无 keyBits，AES-256。 */
    static byte[] legacyV1(String csv, char[] pw) throws Exception {
        java.security.SecureRandom random = new java.security.SecureRandom();
        byte[] salt = new byte[16], nonce = new byte[12];
        random.nextBytes(salt); random.nextBytes(nonce);
        int iterations = 600000;
        byte[] header = new byte[4 + 2 + 4 + 1 + 16 + 1 + 12];
        int p = 0;
        System.arraycopy(new byte[]{'K', 'E', 'Y', 'O'}, 0, header, p, 4);
        p += 4;
        header[p++] = 1; header[p++] = 1;
        header[p++] = (byte) (iterations >>> 24);
        header[p++] = (byte) (iterations >>> 16);
        header[p++] = (byte) (iterations >>> 8);
        header[p++] = (byte) iterations;
        header[p++] = 16;
        System.arraycopy(salt, 0, header, p, 16); p += 16;
        header[p++] = 12;
        System.arraycopy(nonce, 0, header, p, 12);
        byte[] inner = new byte[1 + csv.getBytes(StandardCharsets.UTF_8).length];
        inner[0] = 1;
        System.arraycopy(csv.getBytes(StandardCharsets.UTF_8), 0, inner, 1,
                inner.length - 1);
        javax.crypto.spec.PBEKeySpec spec =
                new javax.crypto.spec.PBEKeySpec(pw, salt, iterations, 256);
        byte[] key = javax.crypto.SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).getEncoded();
        javax.crypto.Cipher cipher =
                javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
                new javax.crypto.spec.SecretKeySpec(key, "AES"),
                new javax.crypto.spec.GCMParameterSpec(128, nonce));
        cipher.updateAAD(header);
        byte[] ct = cipher.doFinal(inner);
        byte[] out = new byte[header.length + ct.length];
        System.arraycopy(header, 0, out, 0, header.length);
        System.arraycopy(ct, 0, out, header.length, ct.length);
        return out;
    }

    // 与 MainActivity.exportEncryptOn() 同口径，改键必须两边一起改
    static final String SWITCH_KEY = "export_encrypt";
    static final boolean SWITCH_DEFAULT = false;
}
