package com.jamie.passvault;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** 整库加密单文件：salt(16)+iv(12)+AES-256-GCM(JSON)，PBKDF2-HMAC-SHA256 310k。
 *  不绑设备密钥，换机输主密码即可恢复。 */
public class Vault {
    /** 分类文件夹：同一网站多个账号归一类；条目 folderId 关联，空=未分类。
     *  icon 为线条图标键，color 0=跟主题、1..5 为可选色。 */
    public static class Folder {
        public String id = UUID.randomUUID().toString();
        public String name = "", icon = "folder";
        public int color = 0;
        /** 离线同步元数据：rev 单调递增，deleted 为墓碑（不物理删，
         *  防同步时已删文件夹复活），origin 为最后修改设备 id。 */
        public long rev = 1, updatedAt = 0;
        public boolean deleted = false;
        public String origin = "";
        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("name", name);
            o.put("icon", icon); o.put("color", color);
            o.put("rev", rev); o.put("updatedAt", updatedAt);
            o.put("deleted", deleted); o.put("origin", origin);
            return o;
        }
        static Folder fromJson(JSONObject o) {
            Folder f = new Folder();
            f.id = o.optString("id", f.id);
            f.name = o.optString("name");
            f.icon = o.optString("icon", "folder");
            f.color = o.optInt("color", 0);
            // 旧库无同步字段：迁移 rev=1、updatedAt=0、未删除
            f.rev = Math.max(1, o.optLong("rev", 1));
            f.updatedAt = o.optLong("updatedAt", 0);
            f.deleted = o.optBoolean("deleted", false);
            f.origin = o.optString("origin");
            return f;
        }
    }

    public static class Item {
        public String id = UUID.randomUUID().toString();
        public String type = "login"; // login / card / totp / passkey
        public String title = "", user = "", phone = "", pass = "", url = "", note = "", totp = "";
        /** 多条备注/笔记（统一列表，每条多行）；note 为合并文本兼容旧版/导出。 */
        public final List<String> notes = new ArrayList<>();
        /** 绑定已有验证器条目的 id，空=未绑定（用自带 totp 密钥）。 */
        public String totpBindId = "";
        /** 所属分类文件夹 id，空=未分类；与收藏 fav 正交。 */
        public String folderId = "";
        /** 条目头像文件名（私有目录 avatars/ 下），空=无头像显示默认。 */
        public String avatar = "";
        public boolean fav = false;
        /** 系统生成的导出凭证记录：只在设置→导出加密显示管理，
         *  密码列表/搜索/计数/自动填充/明文导出全部隐藏。 */
        public boolean systemCredential = false;
        /** 通行密钥（type=passkey）：私钥只存整库加密内，界面不显示不复制。
         *  credentialId/userId 为 base64url，privateKey 为 PKCS#8 base64，
         *  publicKey 为未压缩 P-256 点 base64；counter 防克隆重放。 */
        public String passkeyCredentialId = "", passkeyRpId = "";
        public String passkeyUserId = "", passkeyDisplayName = "";
        public String passkeyPrivateKey = "", passkeyPublicKey = "";
        public long passkeyCounter = 0;
        public int passkeyAlgorithm = -7;
        public boolean passkeyBackupEligible = true;
        public boolean passkeyBackupState = false;
        /** 离线同步元数据：rev 单调递增，deleted 为墓碑（列表/搜索/
         *  导出/填充全部不可见，只参与同步合并防复活）。 */
        public long rev = 1, updatedAt = 0;
        public boolean deleted = false;
        public String origin = "";
        /** 全部备注合并文本（空行分隔），CSV/旧格式导出用。 */
        public String noteText() {
            StringBuilder sb = new StringBuilder();
            for (String n : notes) {
                if (n == null || n.trim().isEmpty()) continue;
                if (sb.length() > 0) sb.append("\n\n");
                sb.append(n.trim());
            }
            return sb.length() > 0 ? sb.toString() : note;
        }
        /** 以多条列表为准同步 note 合并文本。 */
        public void syncNote() { note = noteText(); }
        JSONObject toJson() throws Exception {
            syncNote();
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("type", type); o.put("title", title);
            o.put("user", user); o.put("phone", phone);
            o.put("pass", pass); o.put("url", url);
            o.put("note", note); o.put("totp", totp); o.put("fav", fav);
            o.put("systemCredential", systemCredential);
            o.put("passkeyCredentialId", passkeyCredentialId);
            o.put("passkeyRpId", passkeyRpId);
            o.put("passkeyUserId", passkeyUserId);
            o.put("passkeyDisplayName", passkeyDisplayName);
            o.put("passkeyPrivateKey", passkeyPrivateKey);
            o.put("passkeyPublicKey", passkeyPublicKey);
            o.put("passkeyCounter", passkeyCounter);
            o.put("passkeyAlgorithm", passkeyAlgorithm);
            o.put("passkeyBackupEligible", passkeyBackupEligible);
            o.put("passkeyBackupState", passkeyBackupState);
            JSONArray na = new JSONArray();
            for (String n : notes) if (n != null && !n.trim().isEmpty()) na.put(n);
            o.put("notes", na);
            o.put("totpBind", totpBindId);
            o.put("folderId", folderId);
            o.put("avatar", avatar);
            o.put("rev", rev); o.put("updatedAt", updatedAt);
            o.put("deleted", deleted); o.put("origin", origin);
            return o;
        }
        static Item fromJson(JSONObject o) {
            Item i = new Item();
            i.id = o.optString("id", i.id); i.type = o.optString("type", "login");
            i.title = o.optString("title"); i.user = o.optString("user");
            i.phone = o.optString("phone"); // 旧库无此字段默认空
            i.pass = o.optString("pass"); i.url = o.optString("url");
            i.note = o.optString("note"); i.totp = o.optString("totp");
            i.fav = o.optBoolean("fav");
            // 旧版凭证记录无标记：按名称+账号双标记自动认领隐藏
            i.systemCredential = o.optBoolean("systemCredential", false)
                    || ("login".equals(i.type)
                            && "Keyo 导出凭证".equals(i.title)
                            && "keyo-export".equals(i.user));
            i.passkeyCredentialId = o.optString("passkeyCredentialId");
            i.passkeyRpId = o.optString("passkeyRpId");
            i.passkeyUserId = o.optString("passkeyUserId");
            i.passkeyDisplayName = o.optString("passkeyDisplayName");
            i.passkeyPrivateKey = o.optString("passkeyPrivateKey");
            i.passkeyPublicKey = o.optString("passkeyPublicKey");
            i.passkeyCounter = Math.max(0, o.optLong("passkeyCounter", 0));
            i.passkeyAlgorithm = o.optInt("passkeyAlgorithm", -7);
            i.passkeyBackupEligible =
                    o.optBoolean("passkeyBackupEligible", true);
            i.passkeyBackupState = o.optBoolean("passkeyBackupState", false);
            i.totpBindId = o.optString("totpBind");
            i.folderId = o.optString("folderId");
            i.avatar = o.optString("avatar");
            i.rev = Math.max(1, o.optLong("rev", 1));
            i.updatedAt = o.optLong("updatedAt", 0);
            i.deleted = o.optBoolean("deleted", false);
            i.origin = o.optString("origin");
            JSONArray na = o.optJSONArray("notes");
            if (na != null) {
                for (int k = 0; k < na.length(); k++) {
                    String n = na.optString(k);
                    if (!n.trim().isEmpty()) i.notes.add(n);
                }
            }
            // 旧数据单条备注迁移为第一条，不丢
            if (i.notes.isEmpty() && !i.note.trim().isEmpty()) i.notes.add(i.note);
            i.syncNote();
            return i;
        }
    }

    public final List<Item> items = new ArrayList<>();
    public final List<Folder> folders = new ArrayList<>();
    /** 导出加密隐藏凭证 id：只存 id 在整库加密数据内，不存
     *  导出密码明文；空=未选中。记录删掉后选择自动失效。 */
    public String exportRecordId = "";
    /** 凭证来源：random=随机生成隐藏凭证，空=无凭证。
     *  picked 仅旧版数据，解锁时迁移为隐藏凭证。 */
    public String exportRecordSource = "";
    /** 凭证选中状态同步元数据：离线同步按 rev/updatedAt 收敛，
     *  两台选中同一凭证，同步后同样隐藏。 */
    public long exportRecordRev = 0, exportRecordUpdatedAt = 0;
    public String exportRecordOrigin = "";
    private final File file;
    private char[] master;

    public Vault(File file) { this.file = file; }
    public boolean exists() { return file.exists() && file.length() > 28; }

    private static byte[] derive(char[] pw, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pw, salt, 310000, 256);
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).getEncoded();
    }

    /** 新建库并写入空库。 */
    public synchronized void create(char[] pw) throws Exception {
        master = pw.clone();
        items.clear();
        folders.clear();
        exportRecordId = "";
        exportRecordSource = "";
        exportRecordRev = 0; exportRecordUpdatedAt = 0;
        exportRecordOrigin = "";
        save();
    }

    /** 解锁，密码错抛异常。 */
    public synchronized void unlock(char[] pw) throws Exception {
        byte[] all = readAll();
        byte[] salt = new byte[16], iv = new byte[12];
        System.arraycopy(all, 0, salt, 0, 16);
        System.arraycopy(all, 16, iv, 0, 12);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derive(pw, salt), "AES"),
                new GCMParameterSpec(128, iv));
        byte[] plain = c.doFinal(all, 28, all.length - 28);
        JSONObject root = new JSONObject(new String(plain, StandardCharsets.UTF_8));
        items.clear();
        JSONArray arr = root.optJSONArray("items");
        if (arr != null) for (int i = 0; i < arr.length(); i++)
            items.add(Item.fromJson(arr.getJSONObject(i)));
        folders.clear();
        JSONArray farr = root.optJSONArray("folders");
        if (farr != null) for (int i = 0; i < farr.length(); i++)
            folders.add(Folder.fromJson(farr.getJSONObject(i)));
        exportRecordId = root.optString("exportRecordId");
        exportRecordSource = root.optString("exportRecordSource");
        exportRecordRev = root.optLong("exportRecordRev", 0);
        exportRecordUpdatedAt = root.optLong("exportRecordUpdatedAt", 0);
        exportRecordOrigin = root.optString("exportRecordOrigin");
        // 指向墓碑/不存在文件夹的条目不在此改写 folderId：界面按
        // 未分类显示，同步合并时再统一清理，避免同 rev 内容分叉。
        master = pw.clone();
    }

    /** 下拉刷新：用已解锁主密码从磁盘整库重读。
     *  解密/解析失败抛异常且不清空现有条目，界面保留旧数据。 */
    public synchronized void reload() throws Exception {
        if (master == null) throw new IllegalStateException("locked");
        unlock(master.clone());
    }

    /** 只验证主密码是否正确，不改动已解锁状态（开启指纹前用）。 */
    public boolean verifyMaster(char[] pw) {
        try {
            byte[] all = readAll();
            byte[] salt = new byte[16], iv = new byte[12];
            System.arraycopy(all, 0, salt, 0, 16);
            System.arraycopy(all, 16, iv, 0, 12);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derive(pw, salt), "AES"),
                    new GCMParameterSpec(128, iv));
            c.doFinal(all, 28, all.length - 28);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized void save() throws Exception {
        if (master == null) return; // 已锁定不写空库
        JSONObject root = new JSONObject();
        JSONArray arr = new JSONArray();
        for (Item i : items) arr.put(i.toJson());
        root.put("items", arr);
        JSONArray farr = new JSONArray();
        for (Folder f : folders) farr.put(f.toJson());
        root.put("folders", farr);
        root.put("exportRecordId",
                exportRecordId == null ? "" : exportRecordId);
        root.put("exportRecordSource",
                exportRecordSource == null ? "" : exportRecordSource);
        root.put("exportRecordRev", exportRecordRev);
        root.put("exportRecordUpdatedAt", exportRecordUpdatedAt);
        root.put("exportRecordOrigin",
                exportRecordOrigin == null ? "" : exportRecordOrigin);
        SecureRandom r = new SecureRandom();
        byte[] salt = new byte[16], iv = new byte[12];
        r.nextBytes(salt); r.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derive(master, salt), "AES"),
                new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(root.toString().getBytes(StandardCharsets.UTF_8));
        File tmp = new File(file.getParent(), "vault.tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        out.write(salt); out.write(iv); out.write(ct);
        out.getFD().sync(); out.close();
        if (!tmp.renameTo(file)) throw new Exception("保存失败");
    }

    public synchronized void changeMaster(char[] pw) throws Exception {
        master = pw.clone();
        save();
    }

    public synchronized void lock() {
        if (master != null) java.util.Arrays.fill(master, '\0');
        master = null;
        items.clear();
        folders.clear();
        exportRecordId = "";
        exportRecordSource = "";
        exportRecordRev = 0; exportRecordUpdatedAt = 0;
        exportRecordOrigin = "";
    }

    private byte[] readAll() throws Exception {
        FileInputStream in = new FileInputStream(file);
        byte[] buf = new byte[(int) file.length()];
        int off = 0, n;
        while ((n = in.read(buf, off, buf.length - off)) > 0) off += n;
        in.close();
        return buf;
    }
}
