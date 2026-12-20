package com.jamie.passvault;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Arrays;

/** 导出载荷完整性 harness：账号密码+验证+卡包+文件夹+隐藏凭证
 *  一起打包，加密往返后逐条核对，条数=库内可见+凭证。 */
public class ExportPayloadHarness {
    static int pass = 0, fail = 0;
    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] args) throws Exception {
        List<Vault.Item> items = new ArrayList<>();
        List<Vault.Folder> folders = new ArrayList<>();
        Vault.Folder google = new Vault.Folder();
        google.name = "google";
        folders.add(google);

        Vault.Item login1 = new Vault.Item();
        login1.type = "login"; login1.title = "苏婉晴";
        login1.user = "user1@example.com"; login1.pass = "pass-one-123";
        login1.url = "https://myaccount.google.com";
        login1.folderId = google.id; login1.fav = true;
        login1.phone = "13800138000";
        items.add(login1);

        Vault.Item login2 = new Vault.Item();
        login2.type = "login"; login2.title = "Mail";
        login2.user = "user2@example.com"; login2.pass = "pass-two-456";
        login2.notes.add("备注,带逗号\n第二行");
        login2.syncNote();
        items.add(login2);

        Vault.Item totp = new Vault.Item();
        totp.type = "totp"; totp.title = "Google:user1@example.com";
        totp.totp = "JBSWY3DPEHPK3PXP";
        totp.folderId = google.id;
        items.add(totp);

        Vault.Item card = new Vault.Item();
        card.type = "card"; card.title = "银行卡";
        card.user = "6222021234567890"; card.pass = "12/28 123";
        items.add(card);

        Vault.Item passkey = new Vault.Item();
        passkey.type = "passkey"; passkey.title = "Example";
        passkey.user = "user1@example.com";
        passkey.url = "https://example.com";
        passkey.passkeyCredentialId = "credential-id-1";
        passkey.passkeyRpId = "example.com";
        passkey.passkeyUserId = "dXNlci0x";
        passkey.passkeyDisplayName = "Jamie";
        passkey.passkeyPrivateKey = "private-key-b64";
        passkey.passkeyPublicKey = "public-key-b64";
        passkey.passkeyCounter = 7;
        passkey.updatedAt = 123456789L;
        items.add(passkey);

        Vault.Item dead = new Vault.Item();
        dead.type = "login"; dead.title = "已删除";
        dead.user = "dead@example.com"; dead.pass = "dead-pass";
        dead.deleted = true;
        items.add(dead);

        Vault.Item cred = ExportRecord.createCredentialRecord(items,
                "credential-password-20");
        // 头像：保存时自动记录路径引用，导出按引用打包字节
        login1.avatar = "a-login1.jpg";
        totp.avatar = "a-totp.jpg";
        card.avatar = "a-card.jpg";
        Map<String, byte[]> avatarStore = new HashMap<>();
        byte[] av1 = {(byte)0xff,(byte)0xd8,1,2,3,(byte)0xff,(byte)0xd9};
        byte[] av2 = {(byte)0xff,(byte)0xd8,4,5,6,(byte)0xff,(byte)0xd9};
        byte[] av3 = {(byte)0xff,(byte)0xd8,7,8,9,(byte)0xff,(byte)0xd9};
        byte[] avProfile = {(byte)0xff,(byte)0xd8,10,11,12,(byte)0xff,(byte)0xd9};
        avatarStore.put(login1.avatar, av1);
        avatarStore.put(totp.avatar, av2);
        avatarStore.put(card.avatar, av3);
        ExportPayload.AvatarProvider provider =
                i -> avatarStore.get(i.avatar);
        ExportPayload.Profile profile =
                new ExportPayload.Profile("Jamie", avProfile);

        int[] c = ExportPayload.counts(items, true);
        check("counts login2 totp1 card1 cred1 passkey1",
                c[0] == 2 && c[1] == 1 && c[2] == 1 && c[3] == 1
                        && c[4] == 1);
        check("total = visible + credential",
                ExportPayload.total(c) == 6);
        int[] cp = ExportPayload.counts(items, false);
        check("plaintext counts exclude credential",
                ExportPayload.total(cp) == 5 && cp[3] == 0);

        // CSV 加密打包往返：解密后逐条都在，含卡包与凭证
        String csv = ExportPayload.toCsv(items, folders, true, provider, profile, true);
        check("csv payload count", ExportPayload.payloadCount("csv", csv) == 6);
        byte[] encCsv = ExportCrypto.encryptText("csv", csv,
                cred.pass.toCharArray());
        ExportCrypto.Result decCsv = ExportRecord.tryAutoDecrypt(
                encCsv, items, cred.id);
        String csvBack = new String(decCsv.payload, StandardCharsets.UTF_8);
        check("csv roundtrip all records",
                csvBack.contains("苏婉晴") && csvBack.contains("pass-one-123")
                && csvBack.contains("Mail") && csvBack.contains("pass-two-456")
                && csvBack.contains("JBSWY3DPEHPK3PXP")
                && csvBack.contains("6222021234567890")
                && csvBack.contains("google")
                && csvBack.contains(ExportRecord.CREDENTIAL_TITLE)
                && csvBack.contains("passkey_json")
                && csvBack.contains("credential-id-1")
                && csvBack.contains("123456789"));
        check("csv excludes tombstone", !csvBack.contains("已删除"));
        check("csv avatar count items+profile",
                ExportPayload.avatarCount(items, true, profile) == 4
                && ExportPayload.payloadAvatarCount("csv", csvBack) == 4);
        check("csv avatars byte-exact b64",
                csvBack.contains(java.util.Base64.getEncoder().encodeToString(av1))
                && csvBack.contains(java.util.Base64.getEncoder().encodeToString(av2))
                && csvBack.contains(java.util.Base64.getEncoder().encodeToString(av3))
                && csvBack.contains(java.util.Base64.getEncoder().encodeToString(avProfile))
                && csvBack.contains(login1.id)
                && csvBack.contains("profile"));

        String csvPlain = ExportPayload.toCsv(items, folders, false);
        check("plaintext csv no credential",
                !csvPlain.contains(cred.pass)
                && ExportPayload.payloadCount("csv", csvPlain) == 5);
        check("plaintext csv no avatars/profile",
                ExportPayload.payloadAvatarCount("csv", csvPlain) == 0
                && !csvPlain.contains("\nJamie,"));

        // JSON 加密打包往返
        String json = ExportPayload.toJson(items, folders, true,
                cred.id, ExportRecord.SOURCE_RANDOM, provider, profile);
        check("json payload count",
                ExportPayload.payloadCount("json", json) == 6);
        byte[] encJson = ExportCrypto.encryptText("json", json,
                cred.pass.toCharArray());
        ExportCrypto.Result decJson = ExportRecord.tryAutoDecrypt(
                encJson, items, cred.id);
        String jsonBack = new String(decJson.payload, StandardCharsets.UTF_8);
        check("json roundtrip all records",
                jsonBack.contains("pass-one-123")
                && jsonBack.contains("pass-two-456")
                && jsonBack.contains("JBSWY3DPEHPK3PXP")
                && jsonBack.contains("6222021234567890")
                && jsonBack.contains("passvaultCards")
                && jsonBack.contains("passvaultTotps")
                && jsonBack.contains(ExportRecord.CREDENTIAL_TITLE)
                && jsonBack.contains("passvaultPasskeys")
                && jsonBack.contains("credential-id-1")
                && jsonBack.contains("passvaultUpdatedAt"));
        String jsonPlain = ExportPayload.toJson(items, folders, false,
                cred.id, ExportRecord.SOURCE_RANDOM, provider, profile);
        check("plaintext json no credential",
                !jsonPlain.contains(cred.pass)
                && ExportPayload.payloadCount("json", jsonPlain) == 5);
        check("json avatars+profile byte-exact",
                ExportPayload.payloadAvatarCount("json", jsonBack) == 4
                && jsonBack.contains("passvaultProfile")
                && jsonBack.contains("Jamie")
                && jsonBack.contains(java.util.Base64.getEncoder().encodeToString(av1))
                && jsonBack.contains(java.util.Base64.getEncoder().encodeToString(av3))
                && jsonBack.contains(java.util.Base64.getEncoder().encodeToString(avProfile))
                && jsonBack.contains(login1.id));
        check("plaintext json carries avatars+profile",
                ExportPayload.payloadAvatarCount("json", jsonPlain) == 4
                && jsonPlain.contains("passvaultProfile"));
        // 缺失头像明确报出，不静默
        avatarStore.remove(card.avatar);
        check("missing avatar reported",
                ExportPayload.missingAvatars(items, true, provider,
                        profile, true).contains("银行卡"));
        avatarStore.put(card.avatar, av3);
        check("no missing when complete",
                ExportPayload.missingAvatars(items, true, provider,
                        profile, true).isEmpty());

        // 误标自愈：普通记录被标凭证解除，真凭证保留
        Vault.Item mis = new Vault.Item();
        mis.type = "login"; mis.title = "普通"; mis.user = "a@b.c";
        mis.systemCredential = true;
        List<Vault.Item> healList = new ArrayList<>(items);
        healList.add(mis);
        int healed = ExportRecord.healMislabelled(healList, cred.id);
        check("heal mislabelled user record",
                healed >= 1 && !mis.systemCredential
                && !ExportRecord.isHiddenCredential(mis)
                && ExportRecord.isHiddenCredential(cred));

        // Jamie 截图场景：密码1+验证1+卡包0+凭证=3条，
        // 头像：密码/验证/资料各1=3个，加密 CSV 往返自检全过
        List<Vault.Item> jamie = new ArrayList<>();
        Vault.Item jLogin = new Vault.Item();
        jLogin.type = "login"; jLogin.title = "Google";
        jLogin.user = "jamie@example.com"; jLogin.pass = "pw-123456";
        jLogin.avatar = "j-login.jpg";
        Vault.Item jTotp = new Vault.Item();
        jTotp.type = "totp"; jTotp.title = "Google";
        jTotp.user = "jamie@example.com";
        jTotp.totp = "JBSWY3DPEHPK3PXP"; jTotp.avatar = "j-totp.jpg";
        jamie.add(jLogin); jamie.add(jTotp);
        Vault.Item jCred = ExportRecord.createCredentialRecord(jamie,
                "credential-password-20");
        Map<String, byte[]> jStore = new HashMap<>();
        jStore.put(jLogin.avatar, av1); jStore.put(jTotp.avatar, av2);
        ExportPayload.AvatarProvider jProvider =
                i -> jStore.get(i.avatar);
        String jCsv = ExportPayload.toCsv(jamie, folders, true,
                jProvider, profile, true);
        check("jamie 3 items 3 avatars csv self-check",
                ExportPayload.total(ExportPayload.counts(jamie, true)) == 3
                && ExportPayload.payloadCount("csv", jCsv) == 3
                && ExportPayload.avatarCountAvailable(jamie, true,
                        jProvider, profile) == 3
                && ExportPayload.payloadAvatarCount("csv", jCsv) == 3);
        byte[] jEnc = ExportCrypto.encryptText("csv", jCsv,
                jCred.pass.toCharArray());
        ExportCrypto.Result jDec = ExportRecord.tryAutoDecrypt(
                jEnc, jamie, jCred.id);
        check("jamie encrypted csv auto-decrypt roundtrip",
                jDec != null && new String(jDec.payload,
                        StandardCharsets.UTF_8).contains("pw-123456"));
        // username/password 分列不黏连（注释吞逗号回归）
        check("csv username password separate columns",
                jCsv.contains("jamie@example.com,pw-123456"));
        // 缺头像跳过：可用数与载荷一致，自检不卡死
        jStore.remove(jTotp.avatar);
        String jCsvSkip = ExportPayload.toCsv(jamie, folders, true,
                jProvider, profile, true);
        check("missing avatar skip self-check passes",
                ExportPayload.avatarCountAvailable(jamie, true,
                        jProvider, profile) == 2
                && ExportPayload.payloadAvatarCount("csv", jCsvSkip) == 2
                && ExportPayload.missingAvatars(jamie, true,
                        jProvider, profile, true).size() == 1);
        // 旧配置空字段：null 字段给默认值，导出不整包失败
        Vault.Item oldCfg = new Vault.Item();
        oldCfg.type = "login"; oldCfg.title = null; oldCfg.user = null;
        oldCfg.pass = null; oldCfg.url = null; oldCfg.totp = null;
        oldCfg.phone = null; oldCfg.avatar = null;
        oldCfg.folderId = null; oldCfg.note = null;
        List<Vault.Item> oldList = new ArrayList<>();
        oldList.add(oldCfg);
        String oldCsv = ExportPayload.toCsv(oldList, folders, true,
                jProvider, new ExportPayload.Profile(null, null), true);
        String oldJson = ExportPayload.toJson(oldList, folders, true,
                "", "", jProvider,
                new ExportPayload.Profile(null, null));
        check("old config null fields export with defaults",
                ExportPayload.payloadCount("csv", oldCsv) == 1
                && ExportPayload.payloadCount("json", oldJson) == 1);

        // ---- v1.54 同类审计：收藏/多备注/绑定/文件夹样式往返 ----
        List<Vault.Folder> folders54 = new ArrayList<>();
        Vault.Folder bank = new Vault.Folder();
        bank.name = "银行"; bank.icon = "bank"; bank.color = 3;
        Vault.Folder emptyFo = new Vault.Folder();
        emptyFo.name = "空文件夹"; emptyFo.icon = "mail"; emptyFo.color = 5;
        folders54.add(bank); folders54.add(emptyFo);
        List<Vault.Item> items54 = new ArrayList<>();
        Vault.Item totp54 = new Vault.Item();
        totp54.type = "totp"; totp54.title = "BankAuth";
        totp54.user = "u@example.com"; totp54.totp = "JBSWY3DPEHPK3PXP";
        totp54.url = "https://auth.bank.example/login";
        totp54.fav = true; totp54.folderId = bank.id;
        totp54.notes.add("验证备注一"); totp54.notes.add("验证备注二\n第二行");
        totp54.syncNote();
        Vault.Item login54 = new Vault.Item();
        login54.type = "login"; login54.title = "BankLogin";
        login54.user = "u@example.com"; login54.pass = "pw-54";
        login54.folderId = bank.id; login54.totpBindId = totp54.id;
        Vault.Item card54 = new Vault.Item();
        card54.type = "card"; card54.title = "卡54";
        card54.user = "6222000011112222"; card54.pass = "01/30 321";
        card54.fav = true;
        card54.notes.add("卡备注一"); card54.notes.add("卡备注二");
        card54.syncNote();
        // login 行排在 totp 行之前，考验两遍绑定解析
        items54.add(login54); items54.add(totp54); items54.add(card54);

        String json54 = ExportPayload.toJson(items54, folders54, false,
                "", "", null, null);
        org.json.JSONObject root54 = new org.json.JSONObject(json54);
        org.json.JSONObject totpObj = root54
                .optJSONArray("passvaultTotps").getJSONObject(0);
        check("json totp favorite exported",
                totpObj.optBoolean("favorite"));
        check("json totp website exported",
                "https://auth.bank.example/login".equals(
                        totpObj.optString("url")));
        org.json.JSONObject bindObj = root54.optJSONArray("items")
                .getJSONObject(0).optJSONObject("passvaultTotpBind");
        check("json bound totp website exported", bindObj != null
                && "https://auth.bank.example/login".equals(
                        bindObj.optString("url")));
        check("json totp multi-notes roundtrip",
                ExportPayload.importedNotes(totpObj).size() == 2
                && ExportPayload.importedNotes(totpObj).get(0)
                        .equals("验证备注一")
                && ExportPayload.importedNotes(totpObj).get(1)
                        .contains("第二行"));
        org.json.JSONObject cardObj = root54
                .optJSONArray("passvaultCards").getJSONObject(0);
        check("json card multi-notes roundtrip",
                ExportPayload.importedNotes(cardObj).size() == 2
                && ExportPayload.importedNotes(cardObj).get(1)
                        .equals("卡备注二"));
        Vault.Item applied = new Vault.Item();
        applied.notes.add("旧备注");
        ExportPayload.applyImportedNotes(applied, totpObj);
        check("applyImportedNotes replaces (resurrect path)",
                applied.notes.size() == 2
                && applied.note.contains("验证备注一"));
        // 旧备份无 passvaultNotes：回落合并 notes
        org.json.JSONObject oldObj = new org.json.JSONObject(
                "{\"notes\":\"合并备注一条\",\"favorite\":true}");
        check("old json notes fallback merged text",
                ExportPayload.importedNotes(oldObj).size() == 1
                && ExportPayload.importedNotes(oldObj).get(0)
                        .equals("合并备注一条"));

        String csv54 = ExportPayload.toCsv(items54, folders54, true,
                null, profile, true);
        List<List<String>> rows54 = ExportPayload.parseCsv(csv54);
        List<String> head54 = rows54.get(0);
        int bindCol = head54.indexOf("totp_bind");
        int fIconCol = head54.indexOf("folder_icon");
        int fColorCol = head54.indexOf("folder_color");
        int typeCol54 = head54.indexOf("type");
        int nameCol54 = head54.indexOf("name");
        int folderCol54 = head54.indexOf("folder");
        boolean allWidth = true;
        for (List<String> r : rows54)
            if (r.size() != head54.size()) allWidth = false;
        check("csv new columns + every row header width (incl profile)",
                bindCol > 0 && fIconCol > 0 && fColorCol > 0 && allWidth);
        check("csv payloadCount excludes folder/profile rows",
                ExportPayload.payloadCount("csv", csv54) == 3);
        int loginRow = -1, totpRow = -1, emptyFolderRow = -1;
        for (int r = 1; r < rows54.size(); r++) {
            String tp = rows54.get(r).get(typeCol54);
            String nm = rows54.get(r).get(nameCol54);
            if ("login".equals(tp)) loginRow = r;
            if ("totp".equals(tp)) totpRow = r;
            if ("folder".equals(tp) && "空文件夹".equals(nm))
                emptyFolderRow = r;
        }
        check("csv login row before totp row, bind id written",
                loginRow > 0 && totpRow > loginRow
                && rows54.get(loginRow).get(bindCol).equals(totp54.id));
        check("csv totp website written", totpRow > 0
                && "https://auth.bank.example/login".equals(
                        rows54.get(totpRow).get(head54.indexOf("url"))));
        check("csv folder icon/color on item row",
                rows54.get(loginRow).get(folderCol54).equals("银行")
                && rows54.get(loginRow).get(fIconCol).equals("bank")
                && rows54.get(loginRow).get(fColorCol).equals("3"));
        check("csv empty folder row with icon/color",
                emptyFolderRow > 0
                && rows54.get(emptyFolderRow).get(fIconCol).equals("mail")
                && rows54.get(emptyFolderRow).get(fColorCol).equals("5"));
        check("folder color parse guards",
                ExportPayload.parseFolderColor("4") == 4
                && ExportPayload.parseFolderColor("") == 0
                && ExportPayload.parseFolderColor("x") == 0
                && ExportPayload.parseFolderColor("99") == 0
                && ExportPayload.parseFolderColor(null) == 0);

        // 两遍绑定：收集 pending（login 先）-> totp 重复已存在（异 id）
        Vault.Item existTotp = new Vault.Item();
        existTotp.type = "totp"; existTotp.title = "BankAuth";
        existTotp.totp = totp54.totp;
        Vault.Item freshLogin = new Vault.Item();
        freshLogin.type = "login"; freshLogin.title = "BankLogin";
        Map<String, Vault.Item> map54 = new HashMap<>();
        List<Vault.Item> pendL = new ArrayList<>();
        List<String> pendIds = new ArrayList<>();
        int idCol54 = head54.indexOf("id");
        for (int r = 1; r < rows54.size(); r++) {
            List<String> row = rows54.get(r);
            if ("login".equals(row.get(typeCol54))
                    && !row.get(bindCol).isEmpty()) {
                pendL.add(freshLogin); pendIds.add(row.get(bindCol));
            }
            if ("totp".equals(row.get(typeCol54)))
                map54.put(row.get(idCol54), existTotp);
        }
        List<Vault.Item> vault54 = new ArrayList<>(
                Arrays.asList(freshLogin, existTotp));
        check("csv bind resolves to existing totp (dup path)",
                ExportPayload.resolveCsvBinds(pendL, pendIds, map54,
                        vault54).size() == 1
                && freshLogin.totpBindId.equals(existTotp.id));
        // 墓碑复活的 totp（异 id）同样绑对；重复解析无变化不重复 touch
        Vault.Item dead54 = new Vault.Item();
        dead54.type = "totp"; dead54.deleted = false;
        freshLogin.totpBindId = "";
        map54.put(totp54.id, dead54);
        check("csv bind resolves to resurrected totp",
                ExportPayload.resolveCsvBinds(pendL, pendIds, map54,
                        vault54).size() == 1
                && freshLogin.totpBindId.equals(dead54.id)
                && ExportPayload.resolveCsvBinds(pendL, pendIds, map54,
                        vault54).isEmpty());
        // totp 不在 CSV、库内按 id 已存在：兜底找回
        freshLogin.totpBindId = "";
        Vault.Item inVault = new Vault.Item();
        inVault.type = "totp"; inVault.id = totp54.id;
        check("csv bind fallback by vault id",
                ExportPayload.resolveCsvBinds(pendL, pendIds,
                        new HashMap<String, Vault.Item>(),
                        Arrays.asList(freshLogin, inVault)).size() == 1
                && freshLogin.totpBindId.equals(totp54.id));
        // 找不到目标：不乱绑、不清原绑定
        freshLogin.totpBindId = "keep-me";
        check("csv bind unresolved keeps existing",
                ExportPayload.resolveCsvBinds(pendL, pendIds,
                        new HashMap<String, Vault.Item>(),
                        Arrays.asList(freshLogin)).isEmpty()
                && freshLogin.totpBindId.equals("keep-me"));
        // 旧 CSV 无新列：条数照常、无绑定列
        String oldCsv54 = "name,url,username,password,note,favorite,"
                + "folder,type,totp,phone,credential,id,avatar\n"
                + "Old,https://x.example,u,pw,,0,,login,,,,id-old-1,\n";
        check("old csv without new columns still counts",
                ExportPayload.payloadCount("csv", oldCsv54) == 1
                && ExportPayload.parseCsv(oldCsv54).get(0)
                        .indexOf("totp_bind") < 0);

        // v1.60 预设入口选错明文指路判定：自家/Bitwarden
        // CSV 与 JSON 都认，预设/普通文本/空截断不误判
        check("plain-own-csv", ExportPayload.isPlainDataText(
                "name,url,username,password,note,favorite,folder,"
                        + "type,totp,phone,credential,id,avatar,"
                        + "totp_bind,folder_icon,folder_color\n"
                        + "A,https://x,u,p,,0,,login,,,,,,\n"));
        check("plain-bitwarden-csv", ExportPayload.isPlainDataText(
                "folder,favorite,type,name,notes,fields,reprompt,"
                        + "login_uri,login_username,login_password,"
                        + "login_totp\n,0,login,A,,,0,https://x,u,p,\n"));
        check("plain-bitwarden-json", ExportPayload.isPlainDataText(
                "{\"encrypted\":false,\"folders\":[],\"items\":[]}"));
        check("plain-truncated-big-json-head",
                ExportPayload.isPlainDataText(
                        "{\"encrypted\":false,\"folders\":[],"
                                + "\"items\":[{\"name\":\"A\",\"login\":{"));
        check("plain-preset-not-plain",
                !ExportPayload.isPlainDataText(
                        "{\"format\":\"keyo-settings-preset\","
                                + "\"version\":1,\"settings\":{}}")
                        && !ExportPayload.isPlainDataText(
                                "{\"format\":\"keyo-settings-preset\","
                                        + "\"settings\":{\"profile_name\":"
                                        + "\"x\"},\"items\":["));
        check("plain-generic-not-plain",
                !ExportPayload.isPlainDataText("hello,world\n1,2\n")
                        && !ExportPayload.isPlainDataText(
                                "{\"foo\":1}")
                        && !ExportPayload.isPlainDataText("")
                        && !ExportPayload.isPlainDataText(null)
                        && !ExportPayload.isPlainDataText("{oops"));

        System.out.println(pass + "/" + (pass + fail) + " passed");
        if (fail > 0) System.exit(1);
    }
}
