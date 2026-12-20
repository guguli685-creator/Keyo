package com.jamie.passvault;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 自动填充字段识别与条目匹配的纯逻辑（无 Android 依赖，可桌面 JVM 验证）。 */
public class AutofillMatch {
    // 与 android.text.InputType 常量值一致
    static final int TYPE_MASK_CLASS = 0x0000000f;
    static final int TYPE_CLASS_PHONE = 0x00000003;
    static final int TYPE_MASK_VARIATION = 0x00000ff0;
    static final int VAR_PASSWORD = 0x00000080;
    static final int VAR_VISIBLE_PASSWORD = 0x00000090;
    static final int VAR_WEB_PASSWORD = 0x000000e0;
    static final int VAR_EMAIL = 0x00000020;
    static final int VAR_WEB_EMAIL = 0x000000d0;

    private static final String[] USER_KEYS = {
            "username", "user_name", "user name", "email", "e-mail", "account",
            "login", "账号", "帐号", "账户", "用户名", "邮箱"
    };
    private static final String[] PHONE_KEYS = {
            "phone", "mobile", "手机号", "手机号码", "电话号码", "联系电话"
    };
    private static final String[] PASS_KEYS = {
            "password", "passwd", "pwd", "密码", "口令"
    };

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static boolean containsAny(String s, String[] keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }

    /** tel 只认词界出现，避免 hotel/intel 误判。 */
    private static boolean hasTelToken(String s) {
        return s.contains(" tel") || s.contains("_tel") || s.contains("tel_")
                || s.contains("tel:") || s.startsWith("tel ");
    }

    /** 0=无关 1=账号 2=密码 3=手机号。hints 为 autofillHints，
     *  text 为 hint/idEntry 等可见文案拼串。手机号先于账号判，
     *  避免手机号框被当账号把邮箱填进去。 */
    public static int classify(String[] hints, int inputType, String text) {
        StringBuilder hb = new StringBuilder();
        if (hints != null) for (String h : hints) hb.append(lower(h)).append(' ');
        String h = hb.toString();
        String t = lower(text);
        int variation = inputType & TYPE_MASK_VARIATION;
        if (h.contains("password") || variation == VAR_PASSWORD
                || variation == VAR_VISIBLE_PASSWORD || variation == VAR_WEB_PASSWORD
                || containsAny(t, PASS_KEYS)) return 2;
        if ((inputType & TYPE_MASK_CLASS) == TYPE_CLASS_PHONE
                || h.contains("phone") || containsAny(t, PHONE_KEYS)
                || hasTelToken(t) || hasTelToken(h)) return 3;
        if (h.contains("username") || h.contains("email")
                || variation == VAR_EMAIL || variation == VAR_WEB_EMAIL
                || containsAny(t, USER_KEYS)) return 1;
        return 0;
    }

    /** 从网址或域名串提取主机名（小写，去 www. 与端口/路径）。无主机名返回空串。 */
    public static String hostOf(String url) {
        String s = lower(url).trim();
        if (s.isEmpty()) return "";
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int at = s.lastIndexOf('@');
        if (at >= 0) s = s.substring(at + 1);
        int end = s.length();
        for (char c : new char[]{'/', '?', '#', ':'}) {
            int i = s.indexOf(c);
            if (i >= 0 && i < end) end = i;
        }
        s = s.substring(0, end);
        if (s.startsWith("www.")) s = s.substring(4);
        if (!s.contains(".") || s.contains(" ")) return "";
        return s;
    }

    /** 主机名是否同站：相等或互为子域。 */
    public static boolean sameSite(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return false;
        return a.equals(b) || a.endsWith("." + b) || b.endsWith("." + a);
    }

    /** 主机名主标签：accounts.google.com -> google；github.com -> github。 */
    static String rootLabel(String host) {
        if (host.isEmpty()) return "";
        String[] parts = host.split("\\.");
        return parts.length >= 2 ? parts[parts.length - 2] : parts[0];
    }

    /** 包名有效段：com.tencent.mm -> [tencent, mm]，去掉 com/cn/org 等通用段与短段。 */
    static List<String> packageTokens(String pkg) {
        List<String> out = new ArrayList<>();
        if (pkg == null) return out;
        for (String p : lower(pkg).split("\\.")) {
            if (p.length() < 3) continue;
            if (p.equals("com") || p.equals("cn") || p.equals("org") || p.equals("net")
                    || p.equals("android") || p.equals("app") || p.equals("mobile"))
                continue;
            out.add(p);
        }
        return out;
    }

    /** 条目与目标（域名/包名）的匹配分，0=不命中，越高越准。 */
    public static int score(String title, String url, String domain, String pkg) {
        String host = hostOf(url);
        String dom = hostOf(domain);
        String t = lower(title);
        int s = 0;
        if (sameSite(host, dom)) s += 100;
        String root = rootLabel(dom);
        if (root.length() >= 3 && (t.contains(root) || host.contains(root))) s += 40;
        for (String tok : packageTokens(pkg)) {
            if (t.contains(tok) || host.contains(tok)) s += 30;
        }
        return s;
    }

    /** 命中的登录条目下标，按分降序。 */
    public static List<Integer> matchedIndexes(List<Vault.Item> items, String domain, String pkg) {
        List<Integer> idx = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            Vault.Item it = items.get(i);
            if (it.deleted || !"login".equals(it.type)) continue;
            if (ExportRecord.isHiddenCredential(it)) continue;
            int s = score(it.title, it.url, domain, pkg);
            if (s > 0) { idx.add(i); scores.add(s); }
        }
        // 简单插入排序（条目量小）
        for (int i = 1; i < idx.size(); i++) {
            int id = idx.get(i), sc = scores.get(i), j = i - 1;
            while (j >= 0 && scores.get(j) < sc) {
                idx.set(j + 1, idx.get(j)); scores.set(j + 1, scores.get(j)); j--;
            }
            idx.set(j + 1, id); scores.set(j + 1, sc);
        }
        return idx;
    }
}
