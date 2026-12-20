package com.jamie.passvault;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;

/** 手机号字段桌面 harness：正则判断 + 整库 JSON 往返/旧库迁移 +
 *  同步快照 V4 往返/V1 兼容解码/合并冲突 + 自动填充分类。
 *  运行：javac 编译 src 的 Vault/SyncCore/PhoneCheck/AutofillMatch +
 *  tests/stubs + 本文件后 java com.jamie.passvault.PhoneHarness */
public class PhoneHarness {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }
    static void checkEq(String name, Object a, Object b) {
        check(name + " [" + a + " vs " + b + "]",
                a == null ? b == null : a.equals(b));
    }

    public static void main(String[] args) throws Exception {
        // ---- 正则判断 ----
        checkEq("空可保存", PhoneCheck.normalizeIfValid(""), "");
        checkEq("纯空格为空", PhoneCheck.normalizeIfValid("   "), "");
        checkEq("null 为空", PhoneCheck.normalizeIfValid(null), "");
        checkEq("国内正常号", PhoneCheck.normalizeIfValid("13800138000"),
                "13800138000");
        checkEq("19 开头", PhoneCheck.normalizeIfValid("19912345678"),
                "19912345678");
        checkEq("空格连字符规范化",
                PhoneCheck.normalizeIfValid("138 0013-8000"), "13800138000");
        checkEq("括号规范化",
                PhoneCheck.normalizeIfValid("(138)00138000"), "13800138000");
        checkEq("+86 号", PhoneCheck.normalizeIfValid("+8613800138000"),
                "+8613800138000");
        checkEq("+86 带空格连字符",
                PhoneCheck.normalizeIfValid("+86 138-0013-8000"),
                "+8613800138000");
        checkEq("+1 号", PhoneCheck.normalizeIfValid("+14155552671"),
                "+14155552671");
        check("第二位非法 12", PhoneCheck.normalizeIfValid("12800138000") == null);
        check("第二位非法 10", PhoneCheck.normalizeIfValid("10800138000") == null);
        check("位数不够", PhoneCheck.normalizeIfValid("1380013800") == null);
        check("位数超长", PhoneCheck.normalizeIfValid("138001380000") == null);
        check("字母混入", PhoneCheck.normalizeIfValid("1380013800a") == null);
        check("纯 + 号", PhoneCheck.normalizeIfValid("+") == null);
        check("+ 后 0 开头", PhoneCheck.normalizeIfValid("+08613800138000") == null);
        check("E164 太短", PhoneCheck.normalizeIfValid("+1234567") == null);
        check("E164 超长", PhoneCheck.normalizeIfValid("+1234567890123456") == null);
        check("86 无 + 不过", PhoneCheck.normalizeIfValid("8613800138000") == null);
        check("固话不过", PhoneCheck.normalizeIfValid("01012345678") == null);

        // ---- 整库 JSON 往返与旧库迁移 ----
        Vault.Item i = new Vault.Item();
        i.title = "Google"; i.user = "a@gmail.com"; i.phone = "+8613800138000";
        Vault.Item back = Vault.Item.fromJson(i.toJson());
        checkEq("整库 JSON phone 往返", back.phone, "+8613800138000");
        JSONObject old = new JSONObject();
        old.put("id", "x1"); old.put("type", "login"); old.put("title", "旧条目");
        old.put("user", "old@example.com");
        Vault.Item migrated = Vault.Item.fromJson(old);
        checkEq("旧库无 phone 默认空", migrated.phone, "");

        // ---- 同步快照 V4 往返 ----
        SyncCore.Snapshot snap = new SyncCore.Snapshot();
        Vault.Item si = new Vault.Item();
        si.id = "s1"; si.type = "login"; si.title = "同步条目";
        si.user = "s@example.com"; si.phone = "13800138000"; si.rev = 3;
        si.type = "passkey"; si.passkeyCredentialId = "cred-1";
        si.passkeyRpId = "example.com"; si.passkeyPrivateKey = "pk";
        si.passkeyCounter = 9;
        snap.items.add(si);
        SyncCore.Snapshot decoded =
                SyncCore.decodeSnapshot(SyncCore.encodeSnapshot(snap));
        checkEq("快照 V4 phone 往返", decoded.items.get(0).phone, "13800138000");
        check("快照带 KEYOSYNC4 magic",
                new String(SyncCore.encodeSnapshot(snap), 0, 9,
                        StandardCharsets.UTF_8).equals("KEYOSYNC4"));
        checkEq("快照 V4 通行密钥往返",
                decoded.items.get(0).passkeyCredentialId, "cred-1");
        checkEq("快照 V4 counter 往返",
                decoded.items.get(0).passkeyCounter, 9L);

        // ---- V1 快照（旧版无 phone）兼容解码 ----
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buf);
        out.write("KEYOSYNC1".getBytes(StandardCharsets.UTF_8));
        out.writeInt(1);
        putStr(out, "old1"); putStr(out, "login"); putStr(out, "旧同步条目");
        putStr(out, "old@example.com"); putStr(out, "pw"); putStr(out, "");
        putStr(out, ""); putStr(out, "");
        out.writeInt(0); // notes
        putStr(out, ""); putStr(out, ""); putStr(out, "");
        out.writeBoolean(false);
        out.writeLong(2); out.writeLong(12345L);
        out.writeBoolean(false); putStr(out, "dev-old");
        out.writeInt(0); // folders
        out.writeInt(0); // avatars
        out.flush();
        SyncCore.Snapshot v1 = SyncCore.decodeSnapshot(buf.toByteArray());
        checkEq("V1 快照解码标题", v1.items.get(0).title, "旧同步条目");
        checkEq("V1 快照 phone 默认空", v1.items.get(0).phone, "");
        checkEq("V1 快照 rev 保留", v1.items.get(0).rev, 2L);

        // ---- 合并：phone 参与冲突判定 ----
        SyncCore.Snapshot local = new SyncCore.Snapshot();
        SyncCore.Snapshot remote = new SyncCore.Snapshot();
        Vault.Item a = cloneOf(si); a.phone = "13800138000";
        a.rev = 4; a.updatedAt = 2000;
        Vault.Item b = cloneOf(si); b.phone = "13900139000";
        b.rev = 4; b.updatedAt = 1000;
        local.items.add(a); remote.items.add(b);
        SyncCore.MergeResult mr = SyncCore.merge(local, remote);
        check("同 rev phone 不同计冲突", mr.conflicts == 1);
        boolean winnerOk = false, copyOk = false;
        for (Vault.Item m : mr.items) {
            if (m.id.equals("s1") && "13800138000".equals(m.phone)) winnerOk = true;
            if (!m.id.equals("s1") && "13900139000".equals(m.phone)) copyOk = true;
        }
        check("冲突胜者 phone 保留", winnerOk);
        check("冲突副本 phone 保留", copyOk);
        // 幂等：合并结果再与远端合并无新冲突副本
        SyncCore.Snapshot mergedSnap = new SyncCore.Snapshot();
        mergedSnap.items.addAll(mr.items);
        SyncCore.MergeResult mr2 = SyncCore.merge(mergedSnap, remote);
        checkEq("重复合并条目数不变", mr2.items.size(), mr.items.size());

        // ---- 自动填充分类 ----
        checkEq("inputType phone 判手机号",
                AutofillMatch.classify(null, 3, ""), 3);
        checkEq("hint phoneNumber 判手机号",
                AutofillMatch.classify(new String[]{"phoneNumber"}, 1, ""), 3);
        checkEq("标签手机号判手机号",
                AutofillMatch.classify(null, 1, "手机号"), 3);
        checkEq("标签 phone 判手机号",
                AutofillMatch.classify(null, 1, "Phone number"), 3);
        checkEq("idEntry tel 判手机号",
                AutofillMatch.classify(null, 1, "user_tel"), 3);
        checkEq("hotel 不误判",
                AutofillMatch.classify(null, 1, "hotel name"), 0);
        checkEq("邮箱仍判账号",
                AutofillMatch.classify(null, 1, "邮箱"), 1);
        checkEq("密码仍判密码",
                AutofillMatch.classify(null, 0x81, "密码"), 2);

        System.out.println("== " + passed + " passed, " + failed + " failed ==");
        if (failed > 0) System.exit(1);
    }

    static Vault.Item cloneOf(Vault.Item i) { return SyncCore.cloneItem(i); }

    static void putStr(DataOutputStream out, String s) throws Exception {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        out.writeInt(b.length);
        out.write(b);
    }
}
