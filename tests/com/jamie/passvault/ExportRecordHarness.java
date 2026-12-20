package com.jamie.passvault;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 导出加密「选中记录」离线 harness：状态口径/自动解密/兜底。 */
public class ExportRecordHarness {
    static int pass = 0, fail = 0;

    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static Vault.Item item(String type, String title, String pass) {
        Vault.Item i = new Vault.Item();
        i.type = type; i.title = title; i.pass = pass;
        return i;
    }

    public static void main(String[] args) throws Exception {
        Vault.Item rec = item("login", "Google", "record-password-1");
        Vault.Item weak = item("login", "Weak", "short");
        Vault.Item empty = item("login", "Empty", "");
        Vault.Item card = item("card", "Card", "card-password-1");
        Vault.Item dead = item("login", "Dead", "dead-password-1");
        dead.deleted = true;
        List<Vault.Item> items = new ArrayList<>();
        items.add(rec); items.add(weak); items.add(empty);
        items.add(card); items.add(dead);

        // 状态口径：未选中/可用/弱密码/空密码/墓碑/不存在/非登录
        check("none state", ExportRecord.state(items, "") == ExportRecord.NONE
                && ExportRecord.state(items, null) == ExportRecord.NONE);
        check("ok state", ExportRecord.state(items, rec.id) == ExportRecord.OK);
        check("weak state",
                ExportRecord.state(items, weak.id) == ExportRecord.WEAK);
        check("empty password weak",
                ExportRecord.state(items, empty.id) == ExportRecord.WEAK);
        check("deleted stale",
                ExportRecord.state(items, dead.id) == ExportRecord.STALE);
        check("missing stale", ExportRecord.state(items, "no-such-id")
                == ExportRecord.STALE);
        check("non-login stale",
                ExportRecord.state(items, card.id) == ExportRecord.STALE);
        check("exactly 8 usable", ExportRecord.usable(
                item("login", "Eight", "12345678")));
        check("7 not usable", !ExportRecord.usable(
                item("login", "Seven", "1234567")));

        // 选中记录密码加密往返 + 自动解密成功
        String csv = "name,url,username,password\n示例,,u,p\n";
        byte[] enc = ExportCrypto.encryptText("csv", csv,
                rec.pass.toCharArray());
        ExportCrypto.Result auto =
                ExportRecord.tryAutoDecrypt(enc, items, rec.id);
        check("auto decrypt ok", auto != null && "csv".equals(auto.kind)
                && csv.equals(new String(auto.payload,
                        StandardCharsets.UTF_8)));
        // 导出文件不写记录名/id
        String raw = new String(enc, StandardCharsets.ISO_8859_1);
        check("file hides record name/id",
                !raw.contains("Google") && !raw.contains(rec.id));

        // 记录改密码后自动失败 → 转手动（手动输旧密码仍可解）
        String oldPass = rec.pass;
        rec.pass = "record-password-2";
        check("changed password auto fails",
                ExportRecord.tryAutoDecrypt(enc, items, rec.id) == null);
        ExportCrypto.Result manual =
                ExportCrypto.decrypt(enc, oldPass.toCharArray());
        check("manual fallback with old password", manual != null
                && csv.equals(new String(manual.payload,
                        StandardCharsets.UTF_8)));
        // 改回后自动恢复
        rec.pass = oldPass;
        check("auto works again after restore",
                ExportRecord.tryAutoDecrypt(enc, items, rec.id) != null);

        // 未选中/弱密码/失效/新机空库 → 自动解密一律 null 转手动
        check("no selection manual",
                ExportRecord.tryAutoDecrypt(enc, items, "") == null);
        check("weak selection manual",
                ExportRecord.tryAutoDecrypt(enc, items, weak.id) == null);
        check("stale selection manual",
                ExportRecord.tryAutoDecrypt(enc, items, dead.id) == null);
        check("empty vault manual", ExportRecord.tryAutoDecrypt(enc,
                new ArrayList<Vault.Item>(), rec.id) == null);

        // 记录被删后选择失效（墓碑），手动密码仍可解
        rec.deleted = true;
        check("deleted after select stale",
                ExportRecord.state(items, rec.id) == ExportRecord.STALE
                && ExportRecord.tryAutoDecrypt(enc, items, rec.id) == null);
        check("manual still decrypts after delete",
                ExportCrypto.decrypt(enc, oldPass.toCharArray()) != null);
        rec.deleted = false;

        // 篡改文件自动解密失败不动数据（返回 null 走手动，手动也拒）
        byte[] tampered = enc.clone();
        tampered[tampered.length - 1] ^= 0x01;
        check("tampered auto fails",
                ExportRecord.tryAutoDecrypt(tampered, items, rec.id) == null);

        // 一证永证两路：随机凭证建记录+选中，导出导入自动解密
        java.security.SecureRandom sr = new java.security.SecureRandom();
        List<Vault.Item> vault2 = new ArrayList<>();
        check("no credential record yet",
                ExportRecord.findCredentialRecord(vault2) == null);
        Vault.Item cred = ExportRecord.createCredentialRecord(vault2,
                PasswordGen.generateStrong(sr, 20));
        check("credential record created hidden login",
                vault2.contains(cred) && "login".equals(cred.type)
                && ExportRecord.CREDENTIAL_TITLE.equals(cred.title)
                && cred.pass.length() == 20
                && ExportRecord.isCredentialRecord(cred)
                && ExportRecord.findCredentialRecord(vault2) == cred);
        byte[] enc1 = ExportCrypto.encryptText("json", "{\"a\":1}",
                cred.pass.toCharArray());
        check("random credential auto decrypt",
                ExportRecord.tryAutoDecrypt(enc1, vault2, cred.id) != null);
        String raw1 = new String(enc1, StandardCharsets.ISO_8859_1);
        check("file hides credential name/id",
                !raw1.contains(cred.title) && !raw1.contains(cred.id)
                && !raw1.contains(ExportRecord.CREDENTIAL_USER));

        // 刷新凭证：旧文件自动失效转手动，旧密码手动可解；
        // 新文件新凭证自动解
        String oldCredPass = cred.pass;
        ExportRecord.refreshCredentialRecord(cred,
                PasswordGen.generateStrong(sr, 20));
        check("refresh changes password",
                !cred.pass.equals(oldCredPass) && cred.pass.length() == 20);
        check("old export auto fails after refresh",
                ExportRecord.tryAutoDecrypt(enc1, vault2, cred.id) == null);
        check("old export manual with old password",
                ExportCrypto.decrypt(enc1, oldCredPass.toCharArray())
                        != null);
        byte[] enc2 = ExportCrypto.encryptText("json", "{\"a\":2}",
                cred.pass.toCharArray());
        check("new export auto decrypts with new credential",
                ExportRecord.tryAutoDecrypt(enc2, vault2, cred.id) != null);

        // 隐藏面口径：系统凭证隐藏，用户记录（含旧选中）照常显示
        Vault.Item picked = item("login", "Mail", "picked-password-1");
        vault2.add(picked);
        check("system credential hidden",
                ExportRecord.isHiddenCredential(cred));
        check("user record visible",
                !ExportRecord.isHiddenCredential(picked)
                && !ExportRecord.isHiddenCredential(rec));
        Vault.Item legacy = item("login",
                ExportRecord.CREDENTIAL_TITLE, "legacy-cred-pass");
        legacy.user = ExportRecord.CREDENTIAL_USER;
        check("legacy credential marker hidden",
                ExportRecord.isHiddenCredential(legacy));
        // 旧版选中迁移：复制密码进隐藏凭证，旧文件仍自动解密，
        // 原记录照常显示；两台迁移 id 确定性一致
        byte[] enc3 = ExportCrypto.encryptText("csv", csv,
                picked.pass.toCharArray());
        java.util.List<Vault.Item> migA = new ArrayList<>();
        Vault.Item pickedA = item("login", "Mail", "picked-password-1");
        pickedA.id = picked.id; migA.add(pickedA);
        Vault.Item migCredA = ExportRecord.migratePickedCredential(
                migA, pickedA.id);
        java.util.List<Vault.Item> migB = new ArrayList<>();
        Vault.Item pickedB = item("login", "Mail", "picked-password-1");
        pickedB.id = picked.id; migB.add(pickedB);
        Vault.Item migCredB = ExportRecord.migratePickedCredential(
                migB, pickedB.id);
        check("migration creates hidden credential",
                migCredA != null && ExportRecord.isHiddenCredential(migCredA)
                && migCredA.pass.equals(picked.pass)
                && !ExportRecord.isHiddenCredential(pickedA));
        check("migration deterministic id",
                migCredA.id.equals(migCredB.id));
        check("old export auto decrypts after migration",
                ExportRecord.tryAutoDecrypt(enc3, migA, migCredA.id)
                        != null);
        check("migration missing picked null",
                ExportRecord.migratePickedCredential(migA, "nope") == null);
        // 导入认领：无凭证认领、已有可用凭证不覆盖、同 id 认领
        check("adopt when none",
                ExportRecord.shouldAdoptImported(migA, "", migCredA));
        check("adopt same id",
                ExportRecord.shouldAdoptImported(migA, migCredA.id,
                        migCredA));
        java.util.List<Vault.Item> withCred = new ArrayList<>(migA);
        Vault.Item other = ExportRecord.createCredentialRecord(
                new ArrayList<Vault.Item>(), "other-credential-1");
        check("no adopt over usable credential",
                !ExportRecord.shouldAdoptImported(withCred, migCredA.id,
                        other));
        check("no adopt user record",
                !ExportRecord.shouldAdoptImported(migA, "", pickedA));

        // 删凭证失效、无凭证拦截口径（state 非 OK 即不许导出）
        cred.deleted = true;
        check("deleted credential stale + not found",
                ExportRecord.state(vault2, cred.id) == ExportRecord.STALE
                && ExportRecord.findCredentialRecord(vault2) == null
                && ExportRecord.tryAutoDecrypt(enc2, vault2, cred.id)
                        == null);
        check("no credential blocks export state",
                ExportRecord.state(vault2, "") == ExportRecord.NONE
                && !ExportRecord.usable(null));

        System.out.println(pass + "/" + (pass + fail) + " passed");
        if (fail > 0) System.exit(1);
    }
}
