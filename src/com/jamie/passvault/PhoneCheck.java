package com.jamie.passvault;

import java.util.regex.Pattern;

/** 手机号正则判断（纯逻辑，无 Android 依赖，可桌面 JVM 实跑）。
 *  可空；非空先去掉空格/连字符/括号再判：
 *  国内号 ^1[3-9]\d{9}$，国际号 E.164 ^\+[1-9]\d{7,14}$。
 *  存储规范形：去空格/连字符/括号，保留 + 前缀。 */
public final class PhoneCheck {
    private PhoneCheck() {}

    private static final Pattern CN = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern E164 = Pattern.compile("^\\+[1-9]\\d{7,14}$");

    /** 规范化：去首尾空白与内部空格（含全角）、连字符、半/全角括号。 */
    public static String normalize(String raw) {
        if (raw == null) return "";
        return raw.trim().replaceAll("[\\s\\u3000\\-()（）]", "");
    }

    /** 空或合规返回规范形；不合规返回 null。 */
    public static String normalizeIfValid(String raw) {
        String n = normalize(raw);
        if (n.isEmpty()) return "";
        return (CN.matcher(n).matches() || E164.matcher(n).matches())
                ? n : null;
    }

    public static boolean isValidOrEmpty(String raw) {
        return normalizeIfValid(raw) != null;
    }
}
