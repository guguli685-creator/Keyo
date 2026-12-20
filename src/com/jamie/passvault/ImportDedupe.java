package com.jamie.passvault;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 导入去重与重复合并纯逻辑：账号、验证器、卡包共用。
 *  身份按规范化主机/账号/手机号/标题/密钥多键认领，不靠原文全等；
 *  重复不静默跳过：补齐空字段、备注并集，较新备份覆盖变化字段。 */
final class ImportDedupe {
    private ImportDedupe() {}

    static String nz(String s) { return s == null ? "" : s; }

    static String normText(String s) {
        return nz(s).trim().toLowerCase()
                .replaceAll("\\s+", " ");
    }

    static String titleKey(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < nz(s).length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if (Character.isLetterOrDigit(c)) out.append(c);
        }
        return out.toString();
    }

    static String userKey(String s) {
        String v = normText(s);
        String phone = PhoneCheck.normalizeIfValid(v);
        return phone != null && !phone.isEmpty() ? phone : v;
    }

    static String phoneKey(String s) {
        String phone = PhoneCheck.normalizeIfValid(nz(s));
        return phone == null ? PhoneCheck.normalize(nz(s)) : phone;
    }

    static String hostKey(String url) {
        String host = Totp.hostIdentity(nz(url));
        if (!host.isEmpty()) return host;
        String v = normText(url);
        return v.contains(".") && !v.contains(" ") ? v : "";
    }

    static String digits(String s) {
        return nz(s).replaceAll("\\D", "");
    }

    static String secretOf(Vault.Item i) {
        return i == null ? "" : Totp.parse(nz(i.totp)).secret;
    }

    /** 一条记录的全部身份键。extraSecret 是登录绑定验证器的密钥，
     *  让“密码记录 + 绑定验证器”与“密码记录内嵌密钥”互相认领。 */
    static Set<String> keys(Vault.Item i, String extraSecret) {
        Set<String> out = new HashSet<>();
        if (i == null) return out;
        String type = nz(i.type).isEmpty() ? "login" : i.type;
        String title = titleKey(i.title);
        String user = userKey(i.user);
        String phone = phoneKey(i.phone);
        String host = hostKey(i.url);
        String secret = secretOf(i);
        if (secret.isEmpty()) secret = Totp.parse(nz(extraSecret)).secret;
        if ("passkey".equals(type)) {
            String credentialId = nz(i.passkeyCredentialId).trim()
                    .replaceAll("=+$", "");
            if (!credentialId.isEmpty())
                out.add("passkey|credential|" + credentialId);
            return out;
        }
        if ("totp".equals(type)) {
            if (!secret.isEmpty()) out.add("totp|secret|" + secret);
            return out;
        }
        if ("card".equals(type)) {
            String number = digits(i.user);
            if (number.length() >= 8) out.add("card|number|" + number);
            if (!title.isEmpty() && !nz(i.pass).trim().isEmpty())
                out.add("card|title-expiry|" + title + "|"
                        + normText(i.pass));
            return out;
        }
        if (!host.isEmpty() && !user.isEmpty())
            out.add("login|host-user|" + host + "|" + user);
        if (!title.isEmpty() && !user.isEmpty())
            out.add("login|title-user|" + title + "|" + user);
        if (!host.isEmpty() && !phone.isEmpty())
            out.add("login|host-phone|" + host + "|" + phone);
        if (!title.isEmpty() && !phone.isEmpty())
            out.add("login|title-phone|" + title + "|" + phone);
        if (!secret.isEmpty()) {
            if (!user.isEmpty())
                out.add("login|secret-user|" + secret + "|" + user);
            if (!host.isEmpty())
                out.add("login|secret-host|" + secret + "|" + host);
            if (!title.isEmpty())
                out.add("login|secret-title|" + secret + "|" + title);
        }
        if (user.isEmpty() && phone.isEmpty()
                && !title.isEmpty() && !nz(i.pass).isEmpty()) {
            out.add("login|title-host-pass|" + title + "|" + host
                    + "|" + i.pass);
            if (host.isEmpty())
                out.add("login|title-pass|" + title + "|" + i.pass);
        }
        return out;
    }

    /** 多键索引：同一键优先可见条目，其次较新条目。 */
    static final class Index {
        final Map<String, Vault.Item> byKey = new HashMap<>();
        final Map<String, Vault.Item> byId = new HashMap<>();

        void add(Vault.Item i, String extraSecret) {
            if (i == null) return;
            if (!nz(i.id).isEmpty()) {
                Vault.Item prev = byId.get(i.id);
                if (prev == null || better(i, prev)) byId.put(i.id, i);
            }
            for (String key : keys(i, extraSecret)) {
                Vault.Item prev = byKey.get(key);
                if (prev == null || better(i, prev)) byKey.put(key, i);
            }
        }

        Vault.Item find(Vault.Item i, String extraSecret,
                String importedId) {
            if (importedId != null && !importedId.trim().isEmpty()) {
                Vault.Item byImportedId = byId.get(importedId.trim());
                if (byImportedId != null
                        && nz(i.type).equals(nz(byImportedId.type)))
                    return byImportedId;
            }
            Vault.Item best = null;
            for (String key : keys(i, extraSecret)) {
                Vault.Item hit = byKey.get(key);
                if (hit != null && (best == null || better(hit, best)))
                    best = hit;
            }
            return best;
        }

        static boolean better(Vault.Item a, Vault.Item b) {
            if (a.deleted != b.deleted) return !a.deleted;
            if (a.updatedAt != b.updatedAt)
                return a.updatedAt > b.updatedAt;
            return a.rev > b.rev;
        }
    }

    private static boolean mergeField(Vault.Item dst, String field,
            String srcValue, boolean srcNewer) {
        String cur;
        switch (field) {
            case "title": cur = dst.title; break;
            case "user": cur = dst.user; break;
            case "phone": cur = dst.phone; break;
            case "pass": cur = dst.pass; break;
            case "url": cur = dst.url; break;
            case "totp": cur = dst.totp; break;
            case "folderId": cur = dst.folderId; break;
            case "totpBindId": cur = dst.totpBindId; break;
            case "avatar": cur = dst.avatar; break;
            case "passkeyCredentialId": cur = dst.passkeyCredentialId; break;
            case "passkeyRpId": cur = dst.passkeyRpId; break;
            case "passkeyUserId": cur = dst.passkeyUserId; break;
            case "passkeyDisplayName": cur = dst.passkeyDisplayName; break;
            case "passkeyPrivateKey": cur = dst.passkeyPrivateKey; break;
            case "passkeyPublicKey": cur = dst.passkeyPublicKey; break;
            default: return false;
        }
        String next = nz(srcValue);
        if (next.trim().isEmpty() || next.equals(nz(cur))) return false;
        boolean placeholder = "title".equals(field)
                && ("未命名".equals(nz(cur).trim())
                        || "Unnamed".equalsIgnoreCase(nz(cur).trim()));
        if (!nz(cur).trim().isEmpty() && !srcNewer && !placeholder)
            return false;
        if ("title".equals(field) && "未命名".equals(next.trim())
                && !nz(cur).trim().isEmpty()) return false;
        switch (field) {
            case "title": dst.title = next; break;
            case "user": dst.user = next; break;
            case "phone": dst.phone = next; break;
            case "pass": dst.pass = next; break;
            case "url": dst.url = next; break;
            case "totp": dst.totp = next; break;
            case "folderId": dst.folderId = next; break;
            case "totpBindId": dst.totpBindId = next; break;
            case "avatar": dst.avatar = next; break;
            case "passkeyCredentialId": dst.passkeyCredentialId = next; break;
            case "passkeyRpId": dst.passkeyRpId = next; break;
            case "passkeyUserId": dst.passkeyUserId = next; break;
            case "passkeyDisplayName": dst.passkeyDisplayName = next; break;
            case "passkeyPrivateKey": dst.passkeyPrivateKey = next; break;
            case "passkeyPublicKey": dst.passkeyPublicKey = next; break;
        }
        return true;
    }

    /** 重复合并：空字段补齐、备注并集、收藏取或；
     *  src 较新时非空字段覆盖，旧备份不回滚本机新密码。 */
    static boolean merge(Vault.Item dst, Vault.Item src,
            boolean srcNewer) {
        if (dst == null || src == null || dst == src) return false;
        boolean changed = false;
        // 同一验证器密钥：导入带非默认位数/周期/算法时补齐参数，
        // 否则纯密钥条目会一直按默认参数算错码；较新导入可覆盖参数。
        if ("totp".equals(dst.type) && "totp".equals(src.type)) {
            Totp.Parsed a = Totp.parse(nz(dst.totp));
            Totp.Parsed b = Totp.parse(nz(src.totp));
            boolean sameSecret = !a.secret.isEmpty()
                    && a.secret.equals(b.secret);
            boolean paramsDiffer = a.digits != b.digits
                    || a.period != b.period
                    || !nz(a.algorithm).equals(nz(b.algorithm));
            boolean dstDefault = a.digits == 6 && a.period == 30
                    && "SHA1".equals(nz(a.algorithm));
            if (sameSecret && paramsDiffer && (srcNewer || dstDefault)
                    && !nz(src.totp).equals(nz(dst.totp))) {
                dst.totp = src.totp;
                changed = true;
            }
        }
        changed |= mergeField(dst, "title", src.title, srcNewer);
        changed |= mergeField(dst, "user", src.user, srcNewer);
        changed |= mergeField(dst, "phone", src.phone, srcNewer);
        changed |= mergeField(dst, "pass", src.pass, srcNewer);
        changed |= mergeField(dst, "url", src.url, srcNewer);
        changed |= mergeField(dst, "totp", src.totp, srcNewer);
        changed |= mergeField(dst, "folderId", src.folderId, srcNewer);
        changed |= mergeField(dst, "totpBindId", src.totpBindId,
                srcNewer);
        changed |= mergeField(dst, "avatar", src.avatar, false);
        if ("passkey".equals(dst.type) && "passkey".equals(src.type)) {
            changed |= mergeField(dst, "passkeyCredentialId",
                    src.passkeyCredentialId, false);
            changed |= mergeField(dst, "passkeyRpId",
                    src.passkeyRpId, srcNewer);
            changed |= mergeField(dst, "passkeyUserId",
                    src.passkeyUserId, srcNewer);
            changed |= mergeField(dst, "passkeyDisplayName",
                    src.passkeyDisplayName, srcNewer);
            // 同 credentialId 的私钥不应被旧备份替换；本机缺失才补。
            changed |= mergeField(dst, "passkeyPrivateKey",
                    src.passkeyPrivateKey, false);
            changed |= mergeField(dst, "passkeyPublicKey",
                    src.passkeyPublicKey, false);
            if (src.passkeyCounter > dst.passkeyCounter) {
                dst.passkeyCounter = src.passkeyCounter;
                changed = true;
            }
            if (srcNewer && src.passkeyAlgorithm != dst.passkeyAlgorithm) {
                dst.passkeyAlgorithm = src.passkeyAlgorithm;
                changed = true;
            }
            if (srcNewer
                    && src.passkeyBackupEligible != dst.passkeyBackupEligible) {
                dst.passkeyBackupEligible = src.passkeyBackupEligible;
                changed = true;
            }
            if (src.passkeyBackupState && !dst.passkeyBackupState) {
                dst.passkeyBackupState = true;
                changed = true;
            }
        }
        if (!dst.fav && src.fav) { dst.fav = true; changed = true; }
        if (!dst.systemCredential && src.systemCredential) {
            dst.systemCredential = true;
            changed = true;
        }
        Set<String> have = new HashSet<>();
        for (String n : dst.notes)
            if (n != null && !n.trim().isEmpty()) have.add(n.trim());
        for (String n : src.notes) {
            if (n == null || n.trim().isEmpty()
                    || have.contains(n.trim())) continue;
            dst.notes.add(n);
            have.add(n.trim());
            changed = true;
        }
        if (dst.notes.isEmpty() && !nz(src.note).trim().isEmpty()
                && !nz(src.note).trim().equals(nz(dst.note).trim())) {
            dst.notes.add(src.note);
            changed = true;
        }
        if (changed) dst.syncNote();
        return changed;
    }

    static boolean mergeExisting(Vault.Item dst, Vault.Item src) {
        return merge(dst, src, src.updatedAt > dst.updatedAt);
    }

    /** 现有重复分组：共享任一身份键即同组（并查集）。 */
    static List<List<Vault.Item>> duplicateGroups(
            List<Vault.Item> items,
            Map<String, String> boundSecretByItemId) {
        List<Vault.Item> visible = new ArrayList<>();
        for (Vault.Item i : items) if (!i.deleted) visible.add(i);
        int[] parent = new int[visible.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        Map<String, Integer> firstByKey = new HashMap<>();
        for (int i = 0; i < visible.size(); i++) {
            Vault.Item item = visible.get(i);
            String extra = boundSecretByItemId == null ? ""
                    : nz(boundSecretByItemId.get(item.id));
            for (String key : keys(item, extra)) {
                Integer first = firstByKey.get(key);
                if (first == null) firstByKey.put(key, i);
                else union(parent, first, i);
            }
        }
        Map<Integer, List<Vault.Item>> grouped = new LinkedHashMap<>();
        for (int i = 0; i < visible.size(); i++) {
            int root = find(parent, i);
            List<Vault.Item> group = grouped.get(root);
            if (group == null) {
                group = new ArrayList<>();
                grouped.put(root, group);
            }
            group.add(visible.get(i));
        }
        List<List<Vault.Item>> out = new ArrayList<>();
        for (List<Vault.Item> group : grouped.values())
            if (group.size() > 1) out.add(group);
        return out;
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a), rb = find(parent, b);
        if (ra != rb) parent[rb] = ra;
    }

    static int completeness(Vault.Item i) {
        int score = 0;
        if (!nz(i.title).trim().isEmpty()
                && !"未命名".equals(i.title.trim())) score += 2;
        if (!nz(i.user).trim().isEmpty()) score += 2;
        if (!nz(i.phone).trim().isEmpty()) score++;
        if (!nz(i.pass).isEmpty()) score += 2;
        if (!nz(i.url).trim().isEmpty()) score++;
        if (!nz(i.totp).trim().isEmpty()) score += 2;
        if (!nz(i.passkeyCredentialId).trim().isEmpty()) score += 3;
        if (!nz(i.passkeyPrivateKey).trim().isEmpty()) score += 3;
        if (!nz(i.folderId).trim().isEmpty()) score++;
        if (!nz(i.totpBindId).trim().isEmpty()) score++;
        if (!nz(i.avatar).trim().isEmpty()) score++;
        if (i.fav) score++;
        score += Math.min(3, i.notes.size());
        return score;
    }

    /** 导入时间：毫秒/秒/ISO 时间都认，认不出为 0（只补空不覆盖）。 */
    static long parseUpdatedAt(String s) {
        String v = nz(s).trim();
        if (v.isEmpty()) return 0;
        try {
            long n = Long.parseLong(v);
            return n > 0 && n < 100000000000L ? n * 1000L : n;
        } catch (Exception ignored) { }
        try {
            return java.time.Instant.parse(v).toEpochMilli();
        } catch (Exception ignored) { }
        try {
            return java.time.OffsetDateTime.parse(v)
                    .toInstant().toEpochMilli();
        } catch (Exception ignored) { }
        return 0;
    }
}
