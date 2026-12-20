package com.jamie.passvault;

import java.util.List;

/** 导出加密隐藏凭证：一证永证，凭证只有随机生成一条路，默认
 *  隐藏，只在设置→导出加密显示管理。凭证 id 存整库加密数据内
 *  （Vault.exportRecordId），导入直接取凭证密码自动解密。
 *  导出文件里不写凭证名/id；换新手机空库没有凭证时，
 *  导入走手动输密码兜底。 */
public class ExportRecord {
    /** 凭证来源：只有随机生成。SOURCE_PICKED 仅认旧版迁移。 */
    public static final String SOURCE_RANDOM = "random";
    public static final String SOURCE_PICKED = "picked";
    /** 随机凭证记录名：系统记录，只在设置→导出加密显示管理，
     *  密码列表等普通面隐藏，不另缓存密码。 */
    public static final String CREDENTIAL_TITLE = "Keyo 导出凭证";
    public static final String CREDENTIAL_USER = "keyo-export";
    public static final int NONE = 0;   // 未选中
    public static final int OK = 1;     // 选中且密码可用
    public static final int STALE = 2;  // 记录已删/墓碑/不存在/非登录
    public static final int WEAK = 3;   // 记录在，但密码为空或 <8 位

    /** 按 id 找未删除的登录记录，找不到返回 null。 */
    public static Vault.Item find(List<Vault.Item> items, String id) {
        if (items == null || id == null || id.isEmpty()) return null;
        for (Vault.Item i : items)
            if (!i.deleted && "login".equals(i.type) && id.equals(i.id))
                return i;
        return null;
    }

    /** 记录密码能否作导出密码：至少 8 位，不静默用弱密码。 */
    public static boolean usable(Vault.Item i) {
        return i != null && i.pass != null && i.pass.length() >= 8;
    }

    public static int state(List<Vault.Item> items, String id) {
        if (id == null || id.isEmpty()) return NONE;
        Vault.Item i = find(items, id);
        if (i == null) return STALE;
        return usable(i) ? OK : WEAK;
    }

    /** 是否系统生成的随机凭证记录：显式标记优先，旧版记录按
     *  名称+账号双标记认领。选中已有记录作凭证时那条用户记录
     *  无此标记，照常显示。 */
    public static boolean isCredentialRecord(Vault.Item i) {
        return i != null && !i.deleted && "login".equals(i.type)
                && (i.systemCredential
                        || (CREDENTIAL_TITLE.equals(i.title)
                                && CREDENTIAL_USER.equals(i.user)));
    }

    /** 自愈误标：除真凭证（名称+账号双标记或当前凭证 id）外，
     *  被误标 systemCredential 的普通记录解除标记恢复显示。
     *  返回解除条数。类型异常一并归位（有密钥归验证、否则密码）。 */
    public static int healMislabelled(List<Vault.Item> items,
            String currentId) {
        int healed = 0;
        if (items == null) return 0;
        for (Vault.Item i : items) {
            boolean trueCred = CREDENTIAL_TITLE.equals(i.title)
                    && CREDENTIAL_USER.equals(i.user);
            if (i.systemCredential && !trueCred
                    && (currentId == null || !currentId.equals(i.id))) {
                i.systemCredential = false;
                healed++;
            }
            if (!"login".equals(i.type) && !"totp".equals(i.type)
                    && !"card".equals(i.type)) {
                i.type = i.totp != null && !i.totp.isEmpty()
                        ? "totp" : "login";
                healed++;
            }
        }
        return healed;
    }

    /** 普通面（列表/搜索/计数/填充/选择）是否隐藏这条记录。 */
    public static boolean isHiddenCredential(Vault.Item i) {
        return isCredentialRecord(i);
    }

    /** 导入的系统凭证是否设为当前凭证：本机无可用凭证时认领；
     *  已有可用凭证不被导入覆盖；同 id（本机已有同一条）认领。 */
    public static boolean shouldAdoptImported(List<Vault.Item> items,
            String currentId, Vault.Item imported) {
        if (!isCredentialRecord(imported)) return false;
        if (imported.id != null && imported.id.equals(currentId))
            return true;
        return state(items, currentId) != OK;
    }

    /** 库里已有的随机凭证记录（清除凭证后仍在，可复用不自动换）。 */
    public static Vault.Item findCredentialRecord(
            List<Vault.Item> items) {
        if (items == null) return null;
        // 优先本尊（名称未带冲突副本后缀），冲突副本同样隐藏
        for (Vault.Item i : items)
            if (isCredentialRecord(i) && CREDENTIAL_TITLE.equals(i.title))
                return i;
        for (Vault.Item i : items)
            if (isCredentialRecord(i)) return i;
        return null;
    }

    /** 新建随机凭证记录并加入库，调用方负责 touch 与设为选中。 */
    public static Vault.Item createCredentialRecord(
            List<Vault.Item> items, String password) {
        Vault.Item i = new Vault.Item();
        i.type = "login";
        i.title = CREDENTIAL_TITLE;
        i.user = CREDENTIAL_USER;
        i.pass = password;
        i.systemCredential = true;
        items.add(i);
        return i;
    }

    /** 刷新随机凭证：更新记录密码，旧凭证立即失效——旧导出文件
     *  不再自动解密（设计如此），只能手动输旧密码兜底。 */
    public static void refreshCredentialRecord(Vault.Item i,
            String password) {
        if (i != null) i.pass = password;
    }

    /** 旧版选中已有记录迁移：把该记录密码复制进隐藏凭证记录，
     *  旧导出文件仍可自动解密；用户原记录照常显示。已有隐藏
     *  凭证则更新其密码。新建凭证 id 由旧记录 id 确定性派生，
     *  两台手机迁移得到同一条，不产生双凭证。找不到旧记录
     *  返回 null，调用方清除失效选择。 */
    public static Vault.Item migratePickedCredential(
            List<Vault.Item> items, String pickedId) {
        Vault.Item picked = find(items, pickedId);
        if (picked == null || isCredentialRecord(picked)) return picked;
        Vault.Item cred = findCredentialRecord(items);
        if (cred == null) {
            cred = createCredentialRecord(items, picked.pass);
            cred.id = java.util.UUID.nameUUIDFromBytes(
                    ("keyo-credential:" + picked.id).getBytes(
                            java.nio.charset.StandardCharsets.UTF_8))
                    .toString();
        } else {
            cred.pass = picked.pass;
            cred.systemCredential = true;
        }
        return cred;
    }

    /** 导入自动解密：用隐藏凭证的当前密码试解，成功返回结果；
     *  未选中/已失效/弱密码/密码已改（解不开）一律返回 null，
     *  调用方转手动输密码兜底，不动现有数据。 */
    public static ExportCrypto.Result tryAutoDecrypt(byte[] data,
            List<Vault.Item> items, String id) {
        if (state(items, id) != OK) return null;
        char[] password = find(items, id).pass.toCharArray();
        try {
            return ExportCrypto.decrypt(data, password);
        } catch (Exception e) {
            return null;
        } finally {
            java.util.Arrays.fill(password, '\0');
        }
    }
}
