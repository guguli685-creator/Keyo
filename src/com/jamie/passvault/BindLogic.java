package com.jamie.passvault;

/** 登录记录绑定验证器的纯逻辑：失效判定与重新绑定替换口径，
 *  MainActivity 与离线 harness 共用同一份，不各写一套。 */
final class BindLogic {
    private BindLogic() {}

    /** 已绑 id 非空但目标不存在/已删/密钥为空 = 失效。未绑不是失效。 */
    static boolean isDead(String bindId, boolean targetFound,
            boolean targetTotpEmpty) {
        if (bindId == null || bindId.isEmpty()) return false;
        return !targetFound || targetTotpEmpty;
    }

    /** 重新绑定：新 id 替换失效旧 id；新 id 为空则保持旧值不误清。 */
    static String rebind(String oldId, String newId) {
        if (newId == null || newId.isEmpty()) return oldId == null ? "" : oldId;
        return newId;
    }

    /** 扫码/手动新增后自动绑定目标：密钥已存在则绑已有条目，
     *  否则绑新建条目。返回应绑定的 id。 */
    static String autoBindTarget(String existingId, String createdId) {
        if (existingId != null && !existingId.isEmpty()) return existingId;
        return createdId == null ? "" : createdId;
    }
}
