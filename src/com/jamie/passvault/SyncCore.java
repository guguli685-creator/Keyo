package com.jamie.passvault;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** 离线同步纯逻辑核心：快照编解码 + 确定性合并。无 Android 依赖，
 *  可在桌面 JVM 用 harness 实跑。合并规则：
 *  一方有复制过去（墓碑也复制）；rev 高者胜；同 rev 内容同无事；
 *  同 rev 内容不同按 updatedAt、再按内容哈希定胜者，条目败者保留
 *  冲突副本（确定性 id，重复同步不重复生成），删除对编辑保留编辑版；
 *  文件夹同理定胜者不生成副本。结果幂等：合并后两边再同步无变化。 */
public final class SyncCore {
    private SyncCore() {}

    public static final int MAX_SNAPSHOT_BYTES = 32 * 1024 * 1024;
    static final int MAX_RECORDS = 100000;
    static final int MAX_FIELD_BYTES = 1024 * 1024;
    static final int MAX_AVATAR_BYTES = 2 * 1024 * 1024;
    // 快照格式版本：V2 起条目带 phone 字段；V3 起带系统凭证标记
    // 与凭证选中状态；V4 起带通行密钥字段。解码兼容 V1/V2/V3，
    // 旧版收到新版会因 magic 不符干净失败、不崩，两台同升新版同步。
    private static final byte[] MAGIC_V1 = "KEYOSYNC1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] MAGIC_V2 = "KEYOSYNC2".getBytes(StandardCharsets.UTF_8);
    private static final byte[] MAGIC_V3 = "KEYOSYNC3".getBytes(StandardCharsets.UTF_8);
    private static final byte[] MAGIC = "KEYOSYNC4".getBytes(StandardCharsets.UTF_8);
    public static final String CONFLICT_SUFFIX = "（冲突副本）";

    /** 一份可同步快照：全部条目/文件夹（含墓碑）+ 条目头像字节。 */
    public static class Snapshot {
        public final List<Vault.Item> items = new ArrayList<>();
        public final List<Vault.Folder> folders = new ArrayList<>();
        /** 头像文件名（basename）-> JPEG 字节。 */
        public final Map<String, byte[]> avatars = new LinkedHashMap<>();
        /** 凭证选中状态（一证永证）：随同步收敛，两台认同一凭证。 */
        public String exportRecordId = "", exportRecordSource = "";
        public long exportRecordRev = 0, exportRecordUpdatedAt = 0;
        public String exportRecordOrigin = "";
    }

    public static class MergeResult {
        public final List<Vault.Item> items = new ArrayList<>();
        public final List<Vault.Folder> folders = new ArrayList<>();
        public String exportRecordId = "", exportRecordSource = "";
        public long exportRecordRev = 0, exportRecordUpdatedAt = 0;
        public String exportRecordOrigin = "";
        /** 本机视角计数。 */
        public int added, updated, deleted, conflicts;
        public String mergedHash = "";
    }

    // ---------- touch：所有改动路径统一入口 ----------
    public static void touchNew(Vault.Item i, String deviceId, long now) {
        if (i.rev < 1) i.rev = 1;
        i.updatedAt = now;
        i.origin = deviceId == null ? "" : deviceId;
    }
    public static void touch(Vault.Item i, String deviceId, long now) {
        i.rev = Math.max(1, i.rev) + 1;
        i.updatedAt = now;
        i.origin = deviceId == null ? "" : deviceId;
    }
    public static void touchNew(Vault.Folder f, String deviceId, long now) {
        if (f.rev < 1) f.rev = 1;
        f.updatedAt = now;
        f.origin = deviceId == null ? "" : deviceId;
    }
    public static void touch(Vault.Folder f, String deviceId, long now) {
        f.rev = Math.max(1, f.rev) + 1;
        f.updatedAt = now;
        f.origin = deviceId == null ? "" : deviceId;
    }

    // ---------- 克隆 ----------
    public static Vault.Item cloneItem(Vault.Item i) {
        Vault.Item c = new Vault.Item();
        c.id = i.id; c.type = i.type; c.title = i.title; c.user = i.user;
        c.phone = i.phone == null ? "" : i.phone;
        c.pass = i.pass; c.url = i.url; c.note = i.note; c.totp = i.totp;
        c.notes.addAll(i.notes);
        c.totpBindId = i.totpBindId; c.folderId = i.folderId;
        c.avatar = i.avatar; c.fav = i.fav;
        c.systemCredential = i.systemCredential;
        c.passkeyCredentialId = i.passkeyCredentialId;
        c.passkeyRpId = i.passkeyRpId;
        c.passkeyUserId = i.passkeyUserId;
        c.passkeyDisplayName = i.passkeyDisplayName;
        c.passkeyPrivateKey = i.passkeyPrivateKey;
        c.passkeyPublicKey = i.passkeyPublicKey;
        c.passkeyCounter = i.passkeyCounter;
        c.passkeyAlgorithm = i.passkeyAlgorithm;
        c.passkeyBackupEligible = i.passkeyBackupEligible;
        c.passkeyBackupState = i.passkeyBackupState;
        c.rev = i.rev; c.updatedAt = i.updatedAt;
        c.deleted = i.deleted; c.origin = i.origin;
        return c;
    }
    public static Vault.Folder cloneFolder(Vault.Folder f) {
        Vault.Folder c = new Vault.Folder();
        c.id = f.id; c.name = f.name; c.icon = f.icon; c.color = f.color;
        c.rev = f.rev; c.updatedAt = f.updatedAt;
        c.deleted = f.deleted; c.origin = f.origin;
        return c;
    }
    public static Snapshot cloneSnapshot(Snapshot s) {
        Snapshot c = new Snapshot();
        c.exportRecordId = s.exportRecordId;
        c.exportRecordSource = s.exportRecordSource;
        c.exportRecordRev = s.exportRecordRev;
        c.exportRecordUpdatedAt = s.exportRecordUpdatedAt;
        c.exportRecordOrigin = s.exportRecordOrigin;
        for (Vault.Item i : s.items) c.items.add(cloneItem(i));
        for (Vault.Folder f : s.folders) c.folders.add(cloneFolder(f));
        for (Map.Entry<String, byte[]> e : s.avatars.entrySet())
            c.avatars.put(e.getKey(), e.getValue().clone());
        return c;
    }

    // ---------- 规范编码与哈希 ----------
    private static void putStr(DataOutputStream out, String s) throws IOException {
        byte[] b = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
        out.writeInt(b.length);
        out.write(b);
    }
    private static String getStr(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > MAX_FIELD_BYTES) throw new IOException("field too large");
        byte[] b = new byte[len];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }
    private static void putBytes(DataOutputStream out, byte[] b) throws IOException {
        out.writeInt(b == null ? 0 : b.length);
        if (b != null) out.write(b);
    }
    private static byte[] getBytes(DataInputStream in, int max) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > max) throw new IOException("bytes too large");
        byte[] b = new byte[len];
        in.readFully(b);
        return b;
    }

    /** 条目内容规范编码（不含 rev/updatedAt/origin，含 deleted）。 */
    static byte[] itemContentBytes(Vault.Item i) {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buf);
            putStr(out, i.id); putStr(out, i.type); putStr(out, i.title);
            putStr(out, i.user); putStr(out, i.phone == null ? "" : i.phone);
            putStr(out, i.pass); putStr(out, i.url);
            putStr(out, i.noteText()); putStr(out, i.totp);
            out.writeInt(i.notes.size());
            for (String n : i.notes) putStr(out, n);
            putStr(out, i.totpBindId); putStr(out, i.folderId);
            putStr(out, i.avatar);
            out.writeBoolean(i.fav); out.writeBoolean(i.deleted);
            out.writeBoolean(i.systemCredential);
            putStr(out, i.passkeyCredentialId); putStr(out, i.passkeyRpId);
            putStr(out, i.passkeyUserId); putStr(out, i.passkeyDisplayName);
            putStr(out, i.passkeyPrivateKey); putStr(out, i.passkeyPublicKey);
            out.writeLong(i.passkeyCounter);
            out.writeInt(i.passkeyAlgorithm);
            out.writeBoolean(i.passkeyBackupEligible);
            out.writeBoolean(i.passkeyBackupState);
            out.flush();
            return buf.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
    static byte[] folderContentBytes(Vault.Folder f) {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buf);
            putStr(out, f.id); putStr(out, f.name); putStr(out, f.icon);
            out.writeInt(f.color); out.writeBoolean(f.deleted);
            out.flush();
            return buf.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
    public static String sha256Hex(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
    public static String itemHash(Vault.Item i) {
        return sha256Hex(itemContentBytes(i));
    }
    public static String folderHash(Vault.Folder f) {
        return sha256Hex(folderContentBytes(f));
    }

    /** 合并结果指纹：按 id 排序的全部记录（内容+元数据），两边应一致。 */
    public static String recordsHash(List<Vault.Item> items,
                                     List<Vault.Folder> folders) {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buf);
            List<Vault.Item> si = new ArrayList<>(items);
            Collections.sort(si, new Comparator<Vault.Item>() {
                public int compare(Vault.Item a, Vault.Item b) {
                    return a.id.compareTo(b.id);
                }
            });
            out.writeInt(si.size());
            for (Vault.Item i : si) {
                putBytes(out, itemContentBytes(i));
                out.writeLong(i.rev); out.writeLong(i.updatedAt);
                putStr(out, i.origin);
            }
            List<Vault.Folder> sf = new ArrayList<>(folders);
            Collections.sort(sf, new Comparator<Vault.Folder>() {
                public int compare(Vault.Folder a, Vault.Folder b) {
                    return a.id.compareTo(b.id);
                }
            });
            out.writeInt(sf.size());
            for (Vault.Folder f : sf) {
                putBytes(out, folderContentBytes(f));
                out.writeLong(f.rev); out.writeLong(f.updatedAt);
                putStr(out, f.origin);
            }
            out.flush();
            return sha256Hex(buf.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- 快照编解码 ----------
    public static byte[] encodeSnapshot(Snapshot s) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buf);
        out.write(MAGIC);
        out.writeInt(s.items.size());
        for (Vault.Item i : s.items) {
            putStr(out, i.id); putStr(out, i.type); putStr(out, i.title);
            putStr(out, i.user); putStr(out, i.phone == null ? "" : i.phone);
            putStr(out, i.pass); putStr(out, i.url);
            putStr(out, i.note); putStr(out, i.totp);
            out.writeInt(i.notes.size());
            for (String n : i.notes) putStr(out, n);
            putStr(out, i.totpBindId); putStr(out, i.folderId);
            putStr(out, i.avatar);
            out.writeBoolean(i.fav);
            out.writeBoolean(i.systemCredential);
            putStr(out, i.passkeyCredentialId); putStr(out, i.passkeyRpId);
            putStr(out, i.passkeyUserId); putStr(out, i.passkeyDisplayName);
            putStr(out, i.passkeyPrivateKey); putStr(out, i.passkeyPublicKey);
            out.writeLong(i.passkeyCounter);
            out.writeInt(i.passkeyAlgorithm);
            out.writeBoolean(i.passkeyBackupEligible);
            out.writeBoolean(i.passkeyBackupState);
            out.writeLong(i.rev); out.writeLong(i.updatedAt);
            out.writeBoolean(i.deleted); putStr(out, i.origin);
        }
        out.writeInt(s.folders.size());
        for (Vault.Folder f : s.folders) {
            putStr(out, f.id); putStr(out, f.name); putStr(out, f.icon);
            out.writeInt(f.color);
            out.writeLong(f.rev); out.writeLong(f.updatedAt);
            out.writeBoolean(f.deleted); putStr(out, f.origin);
        }
        Map<String, byte[]> avatars = new TreeMap<>(s.avatars);
        out.writeInt(avatars.size());
        for (Map.Entry<String, byte[]> e : avatars.entrySet()) {
            putStr(out, e.getKey());
            putBytes(out, e.getValue());
        }
        putStr(out, s.exportRecordId);
        putStr(out, s.exportRecordSource);
        out.writeLong(s.exportRecordRev);
        out.writeLong(s.exportRecordUpdatedAt);
        putStr(out, s.exportRecordOrigin);
        out.flush();
        byte[] data = buf.toByteArray();
        if (data.length > MAX_SNAPSHOT_BYTES)
            throw new IOException("snapshot too large");
        return data;
    }

    public static Snapshot decodeSnapshot(byte[] data) throws IOException {
        if (data == null || data.length > MAX_SNAPSHOT_BYTES)
            throw new IOException("snapshot too large");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        byte[] magic = new byte[MAGIC.length];
        in.readFully(magic);
        boolean v4 = true, v3 = true, v2 = true, v1 = true;
        for (int i = 0; i < MAGIC.length; i++) {
            if (magic[i] != MAGIC[i]) v4 = false;
            if (magic[i] != MAGIC_V3[i]) v3 = false;
            if (magic[i] != MAGIC_V2[i]) v2 = false;
            if (magic[i] != MAGIC_V1[i]) v1 = false;
        }
        if (!v4 && !v3 && !v2 && !v1)
            throw new IOException("bad snapshot magic");
        Snapshot s = new Snapshot();
        int itemCount = in.readInt();
        if (itemCount < 0 || itemCount > MAX_RECORDS)
            throw new IOException("too many items");
        for (int k = 0; k < itemCount; k++) {
            Vault.Item i = new Vault.Item();
            i.id = getStr(in); i.type = getStr(in); i.title = getStr(in);
            i.user = getStr(in);
            i.phone = v1 ? "" : getStr(in); // V1 快照无 phone 字段
            i.pass = getStr(in); i.url = getStr(in);
            i.note = getStr(in); i.totp = getStr(in);
            int noteCount = in.readInt();
            if (noteCount < 0 || noteCount > 10000)
                throw new IOException("too many notes");
            for (int n = 0; n < noteCount; n++) i.notes.add(getStr(in));
            i.totpBindId = getStr(in); i.folderId = getStr(in);
            i.avatar = getStr(in);
            i.fav = in.readBoolean();
            i.systemCredential = (v3 || v4) && in.readBoolean();
            if (v4) {
                i.passkeyCredentialId = getStr(in);
                i.passkeyRpId = getStr(in);
                i.passkeyUserId = getStr(in);
                i.passkeyDisplayName = getStr(in);
                i.passkeyPrivateKey = getStr(in);
                i.passkeyPublicKey = getStr(in);
                i.passkeyCounter = Math.max(0, in.readLong());
                i.passkeyAlgorithm = in.readInt();
                i.passkeyBackupEligible = in.readBoolean();
                i.passkeyBackupState = in.readBoolean();
            }
            i.rev = Math.max(1, in.readLong());
            i.updatedAt = in.readLong();
            i.deleted = in.readBoolean();
            i.origin = getStr(in);
            if (i.id.isEmpty()) throw new IOException("item without id");
            if (i.notes.isEmpty() && !i.note.trim().isEmpty())
                i.notes.add(i.note);
            i.syncNote();
            // 旧版快照无标记：凭证记录按名称+账号认领，同步后同样隐藏
            if (ExportRecord.isCredentialRecord(i))
                i.systemCredential = true;
            s.items.add(i);
        }
        int folderCount = in.readInt();
        if (folderCount < 0 || folderCount > MAX_RECORDS)
            throw new IOException("too many folders");
        for (int k = 0; k < folderCount; k++) {
            Vault.Folder f = new Vault.Folder();
            f.id = getStr(in); f.name = getStr(in); f.icon = getStr(in);
            f.color = in.readInt();
            f.rev = Math.max(1, in.readLong());
            f.updatedAt = in.readLong();
            f.deleted = in.readBoolean();
            f.origin = getStr(in);
            if (f.id.isEmpty()) throw new IOException("folder without id");
            s.folders.add(f);
        }
        int avatarCount = in.readInt();
        if (avatarCount < 0 || avatarCount > MAX_RECORDS)
            throw new IOException("too many avatars");
        for (int k = 0; k < avatarCount; k++) {
            String name = getStr(in);
            byte[] bytes = getBytes(in, MAX_AVATAR_BYTES);
            if (isSafeAvatarName(name)) s.avatars.put(name, bytes);
        }
        if (v3 || v4) {
            s.exportRecordId = getStr(in);
            s.exportRecordSource = getStr(in);
            s.exportRecordRev = in.readLong();
            s.exportRecordUpdatedAt = in.readLong();
            s.exportRecordOrigin = getStr(in);
        }
        return s;
    }

    /** 头像文件名防路径穿越：只认 basename 安全字符 + .jpg。 */
    public static boolean isSafeAvatarName(String name) {
        if (name == null || name.isEmpty() || name.length() > 128) return false;
        if (name.contains("/") || name.contains("\\") || name.contains(".."))
            return false;
        if (!name.endsWith(".jpg")) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_'
                    || c == '.';
            if (!ok) return false;
        }
        return true;
    }

    // ---------- 合并 ----------
    /** 同 rev 分叉定胜者：updatedAt 大者胜，再比内容哈希（字典序大者胜），
     *  两边独立计算结果一致。返回 true 表示 a 胜。 */
    private static boolean itemWins(Vault.Item a, Vault.Item b) {
        if (a.updatedAt != b.updatedAt) return a.updatedAt > b.updatedAt;
        return itemHash(a).compareTo(itemHash(b)) > 0;
    }
    private static boolean folderWins(Vault.Folder a, Vault.Folder b) {
        if (a.updatedAt != b.updatedAt) return a.updatedAt > b.updatedAt;
        return folderHash(a).compareTo(folderHash(b)) > 0;
    }
    /** 内容相同时元数据收敛：updatedAt 大者、再 origin 字典序大者，
     *  保证两边合并后记录逐字一致（指纹相同）。 */
    private static Vault.Item convergeItemMeta(Vault.Item a, Vault.Item b) {
        if (a.updatedAt != b.updatedAt)
            return cloneItem(a.updatedAt > b.updatedAt ? a : b);
        return cloneItem(a.origin.compareTo(b.origin) >= 0 ? a : b);
    }
    private static Vault.Folder convergeFolderMeta(Vault.Folder a, Vault.Folder b) {
        if (a.updatedAt != b.updatedAt)
            return cloneFolder(a.updatedAt > b.updatedAt ? a : b);
        return cloneFolder(a.origin.compareTo(b.origin) >= 0 ? a : b);
    }

    static String conflictCopyId(Vault.Item loser) {
        String seed = loser.id + "|" + itemHash(loser);
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(seed.getBytes(StandardCharsets.UTF_8));
            byte[] uuidBytes = new byte[16];
            System.arraycopy(d, 0, uuidBytes, 0, 16);
            uuidBytes[6] = (byte) ((uuidBytes[6] & 0x0f) | 0x50);
            uuidBytes[8] = (byte) ((uuidBytes[8] & 0x3f) | 0x80);
            long msb = 0, lsb = 0;
            for (int i = 0; i < 8; i++) msb = (msb << 8) | (uuidBytes[i] & 0xffL);
            for (int i = 8; i < 16; i++) lsb = (lsb << 8) | (uuidBytes[i] & 0xffL);
            return new UUID(msb, lsb).toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static MergeResult merge(Snapshot local, Snapshot remote) {
        MergeResult result = new MergeResult();
        Map<String, Vault.Folder> localFolders = new HashMap<>();
        for (Vault.Folder f : local.folders) localFolders.put(f.id, f);
        Map<String, Vault.Folder> remoteFolders = new HashMap<>();
        for (Vault.Folder f : remote.folders) remoteFolders.put(f.id, f);
        Map<String, Vault.Item> localItems = new HashMap<>();
        for (Vault.Item i : local.items) localItems.put(i.id, i);
        Map<String, Vault.Item> remoteItems = new HashMap<>();
        for (Vault.Item i : remote.items) remoteItems.put(i.id, i);

        // 文件夹合并（保持本机顺序，远端独有按 id 排序追加，两边内容一致）
        Map<String, Vault.Folder> mergedFolders = new LinkedHashMap<>();
        for (Vault.Folder lf : local.folders) {
            Vault.Folder rf = remoteFolders.get(lf.id);
            if (rf == null) {
                mergedFolders.put(lf.id, cloneFolder(lf));
                continue;
            }
            Vault.Folder winner;
            if (lf.rev != rf.rev) {
                winner = cloneFolder(lf.rev > rf.rev ? lf : rf);
            } else if (folderHash(lf).equals(folderHash(rf))) {
                winner = convergeFolderMeta(lf, rf);
            } else {
                result.conflicts++;
                winner = cloneFolder(folderWins(lf, rf) ? lf : rf);
            }
            mergedFolders.put(lf.id, winner);
            countFolderChange(result, lf, winner);
        }
        List<Vault.Folder> remoteOnlyFolders = new ArrayList<>();
        for (Vault.Folder rf : remote.folders)
            if (!localFolders.containsKey(rf.id)) remoteOnlyFolders.add(rf);
        Collections.sort(remoteOnlyFolders, new Comparator<Vault.Folder>() {
            public int compare(Vault.Folder a, Vault.Folder b) {
                return a.id.compareTo(b.id);
            }
        });
        for (Vault.Folder rf : remoteOnlyFolders) {
            mergedFolders.put(rf.id, cloneFolder(rf));
            if (!rf.deleted) result.added++;
        }

        // 条目合并
        Map<String, Vault.Item> mergedItems = new LinkedHashMap<>();
        java.util.Set<String> countedUpdated = new java.util.HashSet<>();
        List<Vault.Item> conflictCopies = new ArrayList<>();
        for (Vault.Item li : local.items) {
            Vault.Item ri = remoteItems.get(li.id);
            if (ri == null) {
                mergedItems.put(li.id, cloneItem(li));
                continue;
            }
            Vault.Item winner;
            if (li.rev != ri.rev) {
                winner = cloneItem(li.rev > ri.rev ? li : ri);
            } else if (itemHash(li).equals(itemHash(ri))) {
                winner = convergeItemMeta(li, ri);
            } else {
                result.conflicts++;
                if (li.deleted != ri.deleted) {
                    // 删除对编辑同 rev：保留编辑版，不丢数据，不生成副本
                    winner = cloneItem(li.deleted ? ri : li);
                } else if (li.deleted) {
                    // 双删内容不同：定胜者即可，无可见副本
                    winner = cloneItem(itemWins(li, ri) ? li : ri);
                } else {
                    boolean localWins = itemWins(li, ri);
                    winner = cloneItem(localWins ? li : ri);
                    Vault.Item loser = localWins ? ri : li;
                    Vault.Item copy = cloneItem(loser);
                    copy.id = conflictCopyId(loser);
                    copy.title = (loser.title == null || loser.title.trim().isEmpty()
                            ? "未命名" : loser.title) + CONFLICT_SUFFIX;
                    copy.deleted = false;
                    // 副本已存在（上次同步生成）则不重复生成；
                    // 已存在副本本身按普通条目在各自 id 下合并。
                    if (!localItems.containsKey(copy.id)
                            && !remoteItems.containsKey(copy.id)
                            && !mergedItems.containsKey(copy.id)) {
                        conflictCopies.add(copy);
                    }
                }
            }
            mergedItems.put(li.id, winner);
            if (countItemChange(result, li, winner))
                countedUpdated.add(li.id);
        }
        List<Vault.Item> remoteOnlyItems = new ArrayList<>();
        for (Vault.Item ri : remote.items)
            if (!localItems.containsKey(ri.id)) remoteOnlyItems.add(ri);
        Collections.sort(remoteOnlyItems, new Comparator<Vault.Item>() {
            public int compare(Vault.Item a, Vault.Item b) {
                return a.id.compareTo(b.id);
            }
        });
        for (Vault.Item ri : remoteOnlyItems) {
            mergedItems.put(ri.id, cloneItem(ri));
            if (!ri.deleted) result.added++;
        }
        Collections.sort(conflictCopies, new Comparator<Vault.Item>() {
            public int compare(Vault.Item a, Vault.Item b) {
                return a.id.compareTo(b.id);
            }
        });
        for (Vault.Item copy : conflictCopies)
            if (!mergedItems.containsKey(copy.id))
                mergedItems.put(copy.id, copy);

        // 指向已删/不存在文件夹的条目回未分类：清理并 rev+1，
        // 两边同一口径，重复同步不再变化；本机视角计更新。
        for (Vault.Item i : mergedItems.values()) {
            if (i.folderId == null || i.folderId.isEmpty()) continue;
            Vault.Folder f = mergedFolders.get(i.folderId);
            if (f == null || f.deleted) {
                Vault.Item before = localItems.get(i.id);
                i.folderId = "";
                i.rev = Math.max(1, i.rev) + 1;
                if (before != null && !before.deleted && !i.deleted
                        && before.folderId != null && !before.folderId.isEmpty()
                        && !countedUpdated.contains(i.id))
                    result.updated++;
            }
        }

        // 凭证选中状态收敛：rev 高者胜，同 rev 比 updatedAt，
        // 再比 id/source/origin 字典序，两边独立计算结果一致。
        Snapshot selWin = selectionWins(local, remote) ? local : remote;
        result.exportRecordId = selWin.exportRecordId == null
                ? "" : selWin.exportRecordId;
        result.exportRecordSource = selWin.exportRecordSource == null
                ? "" : selWin.exportRecordSource;
        result.exportRecordRev = selWin.exportRecordRev;
        result.exportRecordUpdatedAt = selWin.exportRecordUpdatedAt;
        result.exportRecordOrigin = selWin.exportRecordOrigin == null
                ? "" : selWin.exportRecordOrigin;
        Vault.Item selItem = mergedItems.get(result.exportRecordId);
        if (!result.exportRecordId.isEmpty()
                && (selItem == null || selItem.deleted
                        || !"login".equals(selItem.type))) {
            // 凭证记录已删/不存在：选中失效，两边同一口径清除
            result.exportRecordId = "";
            result.exportRecordSource = "";
        }

        result.items.addAll(mergedItems.values());
        result.folders.addAll(mergedFolders.values());
        result.mergedHash = recordsHash(result.items, result.folders);
        return result;
    }

    private static boolean selectionWins(Snapshot a, Snapshot b) {
        if (a.exportRecordRev != b.exportRecordRev)
            return a.exportRecordRev > b.exportRecordRev;
        if (a.exportRecordUpdatedAt != b.exportRecordUpdatedAt)
            return a.exportRecordUpdatedAt > b.exportRecordUpdatedAt;
        String ka = nz(a.exportRecordId) + "|" + nz(a.exportRecordSource)
                + "|" + nz(a.exportRecordOrigin);
        String kb = nz(b.exportRecordId) + "|" + nz(b.exportRecordSource)
                + "|" + nz(b.exportRecordOrigin);
        return ka.compareTo(kb) >= 0;
    }
    private static String nz(String s) { return s == null ? "" : s; }

    private static boolean countItemChange(MergeResult result,
                                        Vault.Item before, Vault.Item after) {
        if (itemHash(before).equals(itemHash(after))) return false;
        if (!before.deleted && after.deleted) { result.deleted++; return true; }
        if (!after.deleted) { result.updated++; return true; }
        return false;
    }
    private static void countFolderChange(MergeResult result,
                                          Vault.Folder before, Vault.Folder after) {
        if (folderHash(before).equals(folderHash(after))) return;
        if (!before.deleted && after.deleted) result.deleted++;
        else if (!after.deleted) result.updated++;
    }
}
