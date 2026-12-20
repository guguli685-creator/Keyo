package com.jamie.passvault;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/** 导出载荷生成（纯逻辑，harness 可测）：CSV/JSON 内层装全部
 *  未删除记录——密码 login、验证 totp、卡包 card、通行密钥 passkey、文件夹；
 *  隐藏凭证仅加密导出带（includeCredential），明文绝不带。
 *  v1.47 前卡包没进载荷，备份恢复后卡包全丢，现补齐。 */
public final class ExportPayload {
    private ExportPayload() { }

    /**
     * 按内容判是否明文数据文件（CSV / Bitwarden JSON），供
     * 设置预设入口选错文件时指路「导入明文」：JSON 对象带
     * items 数组算 Bitwarden/Keyo 明文；CSV 首行表头同时带
     * 名称列、密码列、账号/网址列才算（自家与 Bitwarden
     * 两种表头都认）。设置预设、普通文本、空/截断不误判。
     */
    public static boolean isPlainDataText(String text) {
        if (text == null) return false;
        String s = text.startsWith("\uFEFF")
                ? text.substring(1) : text;
        String t = s.trim();
        if (t.isEmpty()) return false;
        if (t.startsWith("{")) {
            try {
                JSONObject root = new JSONObject(t);
                // 带预设标识的归预设类，哪怕还塞了 items
                if (SettingsPreset.FORMAT.equals(
                        root.optString("format", "")))
                    return false;
                return root.optJSONArray("items") != null;
            } catch (Exception e) {
                // 大文件只嗅探文件头时 JSON 是截断的：顶层
                // "items": [ 出现即明文类（转义过的同名字样
                // 在字符串值里不算），指路后由导入再验全量；
                // 带预设 format 标识的仍归预设类，不抢指路
                if (t.contains("\"" + SettingsPreset.FORMAT + "\""))
                    return false;
                return java.util.regex.Pattern
                        .compile("(?<!\\\\)\"items\"\\s*:\\s*\\[")
                        .matcher(t).find();
            }
        }
        // CSV：只看首个非空行表头，不整包解析
        String first = null;
        for (String line : s.split("\r?\n")) {
            if (!line.trim().isEmpty()) { first = line; break; }
        }
        if (first == null) return false;
        java.util.Set<String> head = new java.util.HashSet<>();
        for (String cell : first.split(",", -1)) {
            String c = cell.trim().toLowerCase();
            if (c.length() >= 2 && c.startsWith("\"")
                    && c.endsWith("\""))
                c = c.substring(1, c.length() - 1).trim();
            head.add(c);
        }
        boolean name = head.contains("name")
                || head.contains("title");
        boolean pass = head.contains("password")
                || head.contains("login_password");
        boolean who = head.contains("username")
                || head.contains("login_username")
                || head.contains("url")
                || head.contains("login_uri");
        return name && pass && who;
    }

    public interface AvatarProvider {
        byte[] avatarBytes(Vault.Item i);
    }

    /** v4 二进制打包：头像字节交给 sink 落独立文件去重，
     *  载荷里只写 "sha256:<hex>" 引用，不再 base64 塞文本。 */
    public interface AvatarSink {
        String ref(byte[] bytes) throws Exception;
    }

    /** 个人资料打包：名称 + 头像字节（文件本身，不记本机路径）。 */
    public static final class Profile {
        public final String name;
        public final byte[] avatar;
        public Profile(String name, byte[] avatar) {
            this.name = name == null ? "" : name;
            this.avatar = avatar;
        }
        boolean isEmpty() {
            return name.trim().isEmpty()
                    && (avatar == null || avatar.length == 0);
        }
    }

    static boolean included(Vault.Item i, boolean includeCredential) {
        return !i.deleted && ("login".equals(i.type)
                || "totp".equals(i.type) || "card".equals(i.type)
                || "passkey".equals(i.type))
                && (includeCredential
                        || !ExportRecord.isHiddenCredential(i));
    }

    /** 应打包头像数：记录头像引用数 + 资料头像。引用在但
     *  文件字节取不到的由 missingAvatars 报出，导出中止。 */
    public static int avatarCount(List<Vault.Item> items,
            boolean includeCredential, Profile profile) {
        int n = 0;
        for (Vault.Item i : items)
            if (included(i, includeCredential)
                    && i.avatar != null && !i.avatar.isEmpty()) n++;
        if (profile != null && profile.avatar != null
                && profile.avatar.length > 0) n++;
        return n;
    }

    /** 实际能打包的头像数：引用在且文件字节取得到 + 资料头像。
     *  用户选择跳过缺失头像后，自检按这个数比对，不卡死。 */
    public static int avatarCountAvailable(List<Vault.Item> items,
            boolean includeCredential, AvatarProvider avatars,
            Profile profile) {
        int n = 0;
        for (Vault.Item i : items) {
            if (!included(i, includeCredential)
                    || i.avatar == null || i.avatar.isEmpty()) continue;
            byte[] b = avatars == null ? null : avatars.avatarBytes(i);
            if (b != null && b.length > 0) n++;
        }
        if (profile != null && profile.avatar != null
                && profile.avatar.length > 0) n++;
        return n;
    }

    /** 头像引用在、文件却丢了/为空的记录标题（资料头像记为
     *  个人资料）：导出前明确提示，不静默导出坏备份。 */
    public static java.util.List<String> missingAvatars(
            List<Vault.Item> items, boolean includeCredential,
            AvatarProvider avatars, Profile profile,
            boolean profileAvatarExpected) {
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (Vault.Item i : items) {
            if (!included(i, includeCredential)
                    || i.avatar == null || i.avatar.isEmpty()) continue;
            byte[] b = avatars == null ? null : avatars.avatarBytes(i);
            if (b == null || b.length == 0) missing.add(i.title);
        }
        if (profileAvatarExpected && (profile == null
                || profile.avatar == null || profile.avatar.length == 0))
            missing.add("个人资料");
        return missing;
    }

    /** 载荷应装条数：login/totp/card/凭证/passkey 分开数。 */
    public static int[] counts(List<Vault.Item> items,
            boolean includeCredential) {
        int login = 0, totp = 0, card = 0, cred = 0, passkey = 0;
        for (Vault.Item i : items) {
            if (i.deleted) continue;
            if (ExportRecord.isHiddenCredential(i)) {
                if (includeCredential) cred++;
                continue;
            }
            if ("login".equals(i.type)) login++;
            else if ("totp".equals(i.type)) totp++;
            else if ("card".equals(i.type)) card++;
            else if ("passkey".equals(i.type)) passkey++;
        }
        return new int[]{login, totp, card, cred, passkey};
    }

    public static int total(int[] c) {
        int n = 0;
        for (int v : c) n += v;
        return n;
    }

    static Vault.Folder folderById(List<Vault.Folder> folders, String id) {
        if (id == null || id.isEmpty()) return null;
        for (Vault.Folder f : folders)
            if (!f.deleted && id.equals(f.id)) return f;
        return null;
    }

    static Vault.Item findItem(List<Vault.Item> items, String id) {
        if (id == null || id.isEmpty()) return null;
        for (Vault.Item i : items)
            if (!i.deleted && id.equals(i.id)) return i;
        return null;
    }

    /** 旧配置缺字段/空值给默认值，导出不整包失败。 */
    static String nz(String s) { return s == null ? "" : s; }

    static String csvCell(String s) {
        if (s == null) s = "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n"))
            return "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }

    public static String toCsv(List<Vault.Item> items,
            List<Vault.Folder> folders, boolean includeCredential) {
        return toCsv(items, folders, includeCredential, null, null, false);
    }

    /** v4 打包 CSV：头像列写 sha256 引用，字节走 sink 独立文件。 */
    public static String toCsvPacked(List<Vault.Item> items,
            List<Vault.Folder> folders, boolean includeCredential,
            AvatarProvider avatars, Profile profile,
            AvatarSink sink) throws Exception {
        return toCsv(items, folders, includeCredential, avatars,
                profile, true, sink);
    }

    /** CSV 内层：includeAvatars 时每行带 id + 头像 base64
     *  （sink 非空时写 sha256 引用），末尾 profile 行带资料
     *  名称+头像；明文 CSV 不带头像。 */
    public static String toCsv(List<Vault.Item> items,
            List<Vault.Folder> folders, boolean includeCredential,
            AvatarProvider avatars, Profile profile,
            boolean includeAvatars) {
        try {
            return toCsv(items, folders, includeCredential, avatars,
                    profile, includeAvatars, null);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toCsv(List<Vault.Item> items,
            List<Vault.Folder> folders, boolean includeCredential,
            AvatarProvider avatars, Profile profile,
            boolean includeAvatars, AvatarSink sink) throws Exception {
        StringBuilder sb = new StringBuilder(
                "name,url,username,password,note,favorite,folder,type,totp,phone,credential,id,avatar,totp_bind,folder_icon,folder_color,updated_at,passkey_json\n");
        // 文件夹行在前：空文件夹也恢复，图标/颜色随行带（导入按名复用，
        // 已有同名文件夹不覆盖本机样式）；folder 行不算条目
        for (Vault.Folder f : folders) {
            if (f.deleted) continue;
            sb.append(csvCell(f.name)).append(",,,,,0,,folder,,,0,")
              .append(csvCell(f.id)).append(",,,")
              .append(csvCell(nz(f.icon))).append(',').append(f.color)
              .append(',').append(f.updatedAt).append(',')
              .append('\n');
        }
        for (Vault.Item i : items) {
            if (i.deleted) continue;
            boolean cred = ExportRecord.isHiddenCredential(i);
            if (!includeCredential && cred) continue;
            if (!"login".equals(i.type) && !"totp".equals(i.type)
                    && !"card".equals(i.type)
                    && !"passkey".equals(i.type)) continue;
            Vault.Folder fo = folderById(folders, i.folderId);
            boolean login = "login".equals(i.type);
            boolean card = "card".equals(i.type);
            boolean passkey = "passkey".equals(i.type);
            sb.append(csvCell(i.title)).append(',')
              .append(csvCell(login || "totp".equals(i.type) || passkey
                      ? i.url : "")).append(',')
              // totp 行 username=账号邮箱一并带
              .append(csvCell(i.user)).append(',')
              .append(csvCell(login || card ? i.pass : "")).append(',')
              .append(csvCell(i.noteText())).append(',')
              .append(i.fav ? "1" : "0")
              .append(',').append(csvCell(fo == null ? "" : fo.name))
              .append(',').append(i.type)
              .append(',').append(csvCell(i.totp))
              .append(',').append(csvCell(login && i.phone != null
                      ? i.phone : ""))
              .append(',').append(cred ? "1" : "0")
              .append(',').append(csvCell(i.id))
              .append(',').append(includeAvatars
                      ? avatarCell(i, avatars, sink) : "")
              // 绑定关系：写被绑定验证器的 id，导入两遍解析找回
              .append(',').append(csvCell(login
                      ? nz(i.totpBindId) : ""))
              .append(',').append(csvCell(fo == null
                      ? "" : nz(fo.icon)))
              .append(',').append(fo == null ? "" : "" + fo.color)
              .append(',').append(i.updatedAt)
              .append(',').append(csvCell(passkey
                      ? passkeyJson(i).toString() : ""))
              .append('\n');
        }
        if (includeAvatars && profile != null && !profile.isEmpty()) {
            sb.append(csvCell(profile.name))
              .append(",,,,,,,").append("profile").append(",,,,,")
              .append(csvCell(profile.avatar != null
                      && profile.avatar.length > 0
                      ? avatarCell(profile.avatar, sink) : ""))
              .append(",,,,,")
              .append('\n');
        }
        return sb.toString();
    }

    private static String avatarCell(Vault.Item i,
            AvatarProvider avatars, AvatarSink sink) throws Exception {
        if (avatars == null || i.avatar == null || i.avatar.isEmpty())
            return "";
        byte[] bytes = avatars.avatarBytes(i);
        return bytes != null && bytes.length > 0
                ? avatarCell(bytes, sink) : "";
    }

    /** sink 非空写 sha256 引用（v4 打包），否则 base64（明文/旧路）。 */
    private static String avatarCell(byte[] bytes, AvatarSink sink)
            throws Exception {
        return sink != null ? sink.ref(bytes)
                : java.util.Base64.getEncoder().encodeToString(bytes);
    }

    public static String toJson(List<Vault.Item> items,
            List<Vault.Folder> folders, boolean includeCredential,
            String exportRecordId, String exportRecordSource,
            AvatarProvider avatars) throws Exception {
        return toJson(items, folders, includeCredential,
                exportRecordId, exportRecordSource, avatars, null);
    }

    /** v4 打包 JSON：头像字段写 sha256 引用，字节走 sink 独立文件。 */
    public static String toJsonPacked(List<Vault.Item> items,
            List<Vault.Folder> folders, boolean includeCredential,
            String exportRecordId, String exportRecordSource,
            AvatarProvider avatars, Profile profile,
            AvatarSink sink) throws Exception {
        return toJson(items, folders, includeCredential,
                exportRecordId, exportRecordSource, avatars, profile,
                sink);
    }

    public static String toJson(List<Vault.Item> items,
            List<Vault.Folder> folders, boolean includeCredential,
            String exportRecordId, String exportRecordSource,
            AvatarProvider avatars, Profile profile) throws Exception {
        return toJson(items, folders, includeCredential,
                exportRecordId, exportRecordSource, avatars, profile,
                null);
    }

    private static String toJson(List<Vault.Item> items,
            List<Vault.Folder> folders, boolean includeCredential,
            String exportRecordId, String exportRecordSource,
            AvatarProvider avatars, Profile profile,
            AvatarSink sink) throws Exception {
        JSONObject root = new JSONObject();
        if (profile != null && !profile.isEmpty()) {
            JSONObject pf = new JSONObject();
            pf.put("name", profile.name);
            if (profile.avatar != null && profile.avatar.length > 0)
                pf.put("avatar", avatarCell(profile.avatar, sink));
            root.put("passvaultProfile", pf);
        }
        root.put("encrypted", false);
        if (includeCredential) {
            Vault.Item cur = ExportRecord.find(items, exportRecordId);
            if (cur != null) {
                JSONObject ec = new JSONObject();
                ec.put("source", exportRecordSource);
                ec.put("title", cur.title);
                ec.put("username", cur.user);
                root.put("passvaultExportCredential", ec);
            }
        }
        JSONArray farr = new JSONArray();
        for (Vault.Folder f : folders) {
            if (f.deleted) continue;
            JSONObject fo = new JSONObject();
            fo.put("id", f.id); fo.put("name", f.name);
            fo.put("passvaultIcon", f.icon);
            fo.put("passvaultColor", f.color);
            farr.put(fo);
        }
        root.put("folders", farr);
        JSONArray arr = new JSONArray();
        for (Vault.Item i : items) {
            if (i.deleted || !"login".equals(i.type)) continue;
            if (!includeCredential
                    && ExportRecord.isHiddenCredential(i)) continue;
            JSONObject o = new JSONObject();
            o.put("type", 1); o.put("name", i.title);
            o.put("passvaultId", i.id); o.put("passvaultUpdatedAt", i.updatedAt);
            o.put("notes", i.noteText());
            if (ExportRecord.isHiddenCredential(i))
                o.put("passvaultCredential", true);
            o.put("favorite", i.fav);
            putFolder(o, folders, i);
            putNotes(o, i);
            if (i.phone != null && !i.phone.isEmpty())
                o.put("passvaultPhone", i.phone);
            Vault.Item bound = findItem(items, i.totpBindId);
            if (bound != null && !nz(bound.totp).isEmpty()) {
                JSONObject b = new JSONObject();
                b.put("title", bound.title); b.put("totp", bound.totp);
                b.put("user", bound.user); b.put("url", bound.url);
                b.put("passvaultId", bound.id);
                b.put("passvaultUpdatedAt", bound.updatedAt);
                o.put("passvaultTotpBind", b);
            }
            putAvatar(o, i, avatars, sink);
            JSONObject login = new JSONObject();
            login.put("username", i.user);
            login.put("password", i.pass);
            if (!nz(i.totp).isEmpty()) login.put("totp", i.totp);
            JSONArray uris = new JSONArray();
            if (!nz(i.url).isEmpty())
                uris.put(new JSONObject().put("uri", i.url));
            login.put("uris", uris);
            o.put("login", login);
            arr.put(o);
        }
        root.put("items", arr);
        JSONArray tarr = new JSONArray();
        for (Vault.Item i : items) {
            if (i.deleted || !"totp".equals(i.type)) continue;
            JSONObject o = new JSONObject();
            o.put("title", i.title); o.put("totp", i.totp);
            o.put("user", i.user); // 账号邮箱随备份走
            o.put("url", i.url); // 网站网址随备份走，纯密钥靠它认领
            o.put("passvaultId", i.id); o.put("passvaultUpdatedAt", i.updatedAt);
            o.put("notes", i.noteText());
            o.put("favorite", i.fav);
            putNotes(o, i);
            putFolder(o, folders, i);
            putAvatar(o, i, avatars, sink);
            tarr.put(o);
        }
        if (tarr.length() > 0) root.put("passvaultTotps", tarr);
        // 卡包走扩展数组：卡号 user、有效期/CVV pass，导入还原
        JSONArray carr = new JSONArray();
        for (Vault.Item i : items) {
            if (i.deleted || !"card".equals(i.type)) continue;
            JSONObject o = new JSONObject();
            o.put("title", i.title);
            o.put("passvaultId", i.id); o.put("passvaultUpdatedAt", i.updatedAt);
            o.put("number", i.user);
            o.put("expiry", i.pass);
            o.put("notes", i.noteText());
            o.put("favorite", i.fav);
            putNotes(o, i);
            putFolder(o, folders, i);
            putAvatar(o, i, avatars, sink);
            carr.put(o);
        }
        if (carr.length() > 0) root.put("passvaultCards", carr);
        JSONArray parr = new JSONArray();
        for (Vault.Item i : items) {
            if (i.deleted || !"passkey".equals(i.type)) continue;
            JSONObject o = passkeyJson(i);
            o.put("title", i.title);
            o.put("user", i.user);
            o.put("url", i.url);
            o.put("passvaultId", i.id);
            o.put("passvaultUpdatedAt", i.updatedAt);
            o.put("notes", i.noteText());
            o.put("favorite", i.fav);
            putNotes(o, i);
            putFolder(o, folders, i);
            putAvatar(o, i, avatars, sink);
            parr.put(o);
        }
        if (parr.length() > 0) root.put("passvaultPasskeys", parr);
        return root.toString(2);
    }

    /** 通行密钥完整字段：私钥随明文/加密载荷走，导入按
     *  credentialId 去重；CSV 同一 JSON 放 passkey_json 列。 */
    public static JSONObject passkeyJson(Vault.Item i) throws Exception {
        JSONObject o = new JSONObject();
        o.put("credentialId", nz(i.passkeyCredentialId));
        o.put("rpId", nz(i.passkeyRpId));
        o.put("userId", nz(i.passkeyUserId));
        o.put("displayName", nz(i.passkeyDisplayName));
        o.put("privateKey", nz(i.passkeyPrivateKey));
        o.put("publicKey", nz(i.passkeyPublicKey));
        o.put("counter", i.passkeyCounter);
        o.put("algorithm", i.passkeyAlgorithm);
        o.put("backupEligible", i.passkeyBackupEligible);
        o.put("backupState", i.passkeyBackupState);
        return o;
    }

    public static void applyPasskeyJson(Vault.Item i, JSONObject o) {
        if (o == null) return;
        i.passkeyCredentialId = o.optString("credentialId",
                o.optString("credentialID", i.passkeyCredentialId));
        i.passkeyRpId = o.optString("rpId", i.passkeyRpId);
        i.passkeyUserId = o.optString("userId",
                o.optString("userHandle", i.passkeyUserId));
        i.passkeyDisplayName = o.optString("displayName",
                o.optString("userDisplayName", i.passkeyDisplayName));
        i.passkeyPrivateKey = o.optString("privateKey",
                o.optString("keyValue", i.passkeyPrivateKey));
        i.passkeyPublicKey = o.optString("publicKey", i.passkeyPublicKey);
        i.passkeyCounter = Math.max(0, o.optLong("counter",
                i.passkeyCounter));
        i.passkeyAlgorithm = o.optInt("algorithm", i.passkeyAlgorithm);
        i.passkeyBackupEligible = o.optBoolean("backupEligible",
                i.passkeyBackupEligible);
        i.passkeyBackupState = o.optBoolean("backupState",
                i.passkeyBackupState);
    }

    private static void putFolder(JSONObject o,
            List<Vault.Folder> folders, Vault.Item i) throws Exception {
        Vault.Folder f = folderById(folders, i.folderId);
        if (f == null) return;
        o.put("folderId", f.id);
        JSONObject pf = new JSONObject();
        pf.put("name", f.name);
        pf.put("icon", f.icon);
        pf.put("color", f.color);
        o.put("passvaultFolder", pf);
    }

    /** 多条备注数组：边界原样走，合并 notes 仍写兼容旧版。 */
    private static void putNotes(JSONObject o, Vault.Item i)
            throws Exception {
        JSONArray na = new JSONArray();
        for (String n : i.notes)
            if (n != null && !n.trim().isEmpty()) na.put(n);
        if (na.length() > 0) o.put("passvaultNotes", na);
    }

    /** 导入备注：优先 passvaultNotes 多条数组，旧备份无此字段
     *  回落合并 notes 文本一条。 */
    public static java.util.List<String> importedNotes(JSONObject o) {
        java.util.List<String> out = new java.util.ArrayList<>();
        JSONArray na = o.optJSONArray("passvaultNotes");
        if (na != null) {
            for (int m = 0; m < na.length(); m++) {
                String n = na.optString(m);
                if (!n.trim().isEmpty()) out.add(n);
            }
        }
        if (out.isEmpty()) {
            String merged = o.optString("notes");
            if (!merged.trim().isEmpty()) out.add(merged);
        }
        return out;
    }

    /** 以备份备注整表替换（新建/墓碑复活共用，与新建一致）。 */
    public static void applyImportedNotes(Vault.Item i, JSONObject o) {
        i.notes.clear();
        i.notes.addAll(importedNotes(o));
        i.syncNote();
    }

    /** 文件夹颜色列解析：非法/越界回 0（跟主题）。 */
    public static int parseFolderColor(String s) {
        try {
            int c = Integer.parseInt(s == null ? "" : s.trim());
            return c >= 0 && c <= 5 ? c : 0;
        } catch (Exception e) { return 0; }
    }

    /** CSV 绑定两遍解析：login 行可能在 totp 行前，导入先收集
     *  待绑定 (login, 导出 totp id)，全行处理完再找回实际条目
     *  （新建/墓碑复活/重复已存在都已登记映射；未登记者按 id
     *  在库内找已存在验证器）。只在解析成功且有变化时改绑定，
     *  返回被改动的 login 供调用方 touch。 */
    public static java.util.List<Vault.Item> resolveCsvBinds(
            java.util.List<Vault.Item> logins,
            java.util.List<String> exportedBindIds,
            java.util.Map<String, Vault.Item> totpByExportedId,
            java.util.List<Vault.Item> vaultItems) {
        java.util.List<Vault.Item> changed = new java.util.ArrayList<>();
        for (int k = 0; k < logins.size(); k++) {
            Vault.Item login = logins.get(k);
            String bindId = exportedBindIds.get(k);
            if (login == null || bindId == null
                    || bindId.trim().isEmpty()) continue;
            Vault.Item target = totpByExportedId == null
                    ? null : totpByExportedId.get(bindId.trim());
            if (target == null)
                for (Vault.Item ex : vaultItems)
                    if (!ex.deleted && "totp".equals(ex.type)
                            && bindId.trim().equals(ex.id)) {
                        target = ex; break;
                    }
            if (target == null || target.deleted
                    || !"totp".equals(target.type)
                    || target == login) continue;
            if (!target.id.equals(login.totpBindId)) {
                login.totpBindId = target.id;
                changed.add(login);
            }
        }
        return changed;
    }

    private static void putAvatar(JSONObject o, Vault.Item i,
            AvatarProvider avatars, AvatarSink sink) throws Exception {
        if (avatars == null || i.avatar == null || i.avatar.isEmpty())
            return;
        byte[] bytes = avatars.avatarBytes(i);
        if (bytes != null && bytes.length > 0)
            o.put("passvaultAvatar", avatarCell(bytes, sink));
    }

    /** 载荷实际条数核对：CSV 数数据行（profile 行不算条目），
     *  JSON 数三数组。导出前与 counts 比对，防空/半截备份。 */
    public static int payloadCount(String kind, String payload)
            throws Exception {
        if ("json".equals(kind)) {
            JSONObject root = new JSONObject(payload);
            int n = 0;
            JSONArray a = root.optJSONArray("items");
            if (a != null) n += a.length();
            JSONArray t = root.optJSONArray("passvaultTotps");
            if (t != null) n += t.length();
            JSONArray c = root.optJSONArray("passvaultCards");
            if (c != null) n += c.length();
            JSONArray pk = root.optJSONArray("passvaultPasskeys");
            if (pk != null) n += pk.length();
            return n;
        }
        List<List<String>> rows = parseCsv(payload);
        if (rows.isEmpty()) return 0;
        int typeCol = rows.get(0).indexOf("type");
        int n = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.size() < 4) continue;
            if (typeCol >= 0 && typeCol < row.size()
                    && ("profile".equals(row.get(typeCol))
                            || "folder".equals(row.get(typeCol))))
                continue;
            n++;
        }
        return n;
    }

    /** 载荷实际头像数：CSV avatar 列非空行（含 profile 行），
     *  JSON 三数组 passvaultAvatar + 资料头像。 */
    public static int payloadAvatarCount(String kind, String payload)
            throws Exception {
        if ("json".equals(kind)) {
            JSONObject root = new JSONObject(payload);
            int n = 0;
            for (String key : new String[]{"items", "passvaultTotps",
                    "passvaultCards", "passvaultPasskeys"}) {
                JSONArray a = root.optJSONArray(key);
                if (a == null) continue;
                for (int k = 0; k < a.length(); k++)
                    if (!a.getJSONObject(k)
                            .optString("passvaultAvatar").isEmpty()) n++;
            }
            JSONObject pf = root.optJSONObject("passvaultProfile");
            if (pf != null && !pf.optString("avatar").isEmpty()) n++;
            return n;
        }
        List<List<String>> rows = parseCsv(payload);
        if (rows.isEmpty()) return 0;
        int avatarCol = rows.get(0).indexOf("avatar");
        if (avatarCol < 0) return 0;
        int typeCol = rows.get(0).indexOf("type");
        int n = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (typeCol >= 0 && typeCol < row.size()
                    && "folder".equals(row.get(typeCol))) continue;
            if (avatarCol < row.size()
                    && !row.get(avatarCol).trim().isEmpty()) n++;
        }
        return n;
    }

    static List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new java.util.ArrayList<>();
        List<String> row = new java.util.ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQ) {
                if (ch == '"') {
                    if (i + 1 < text.length()
                            && text.charAt(i + 1) == '"') {
                        cell.append('"'); i++;
                    } else inQ = false;
                } else cell.append(ch);
            } else if (ch == '"') inQ = true;
            else if (ch == ',') {
                row.add(cell.toString()); cell.setLength(0);
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < text.length()
                        && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString()); cell.setLength(0);
                rows.add(row); row = new java.util.ArrayList<>();
            } else cell.append(ch);
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString()); rows.add(row);
        }
        return rows;
    }
}
