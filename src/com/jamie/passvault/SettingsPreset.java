package com.jamie.passvault;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 设置预设：把设置里所有功能开关与参数记成一个 JSON 文件，
 * 一键导入直接应用。只记非敏感设置：主密码、指纹密钥、隐藏
 * 凭证、条目数据绝不进预设，导入文件里就算塞了也剥离拒绝。
 * 解锁方式只记开关状态（pw_login / bio_enabled），秘密本身
 * 不在文件里，应用时走现有验证流程。
 *
 * 纯逻辑无 Android 依赖，桌面 harness 直接断言往返/非法/剥离。
 */
public final class SettingsPreset {
    public static final String FORMAT = "keyo-settings-preset";
    public static final int VERSION = 1;
    /** 预设文件上限：导入与数据入口嗅探共用同一口径，
     *  超过它的一律不整包读进内存判类。 */
    public static final int MAX_BYTES = 1024 * 1024;

    /**
     * 按内容判是否设置预设（不看文件名，改名也认）：必须是
     * JSON 对象、format 标识对、settings 是对象，三者齐才算。
     * Bitwarden JSON（items 数组）、CSV、正文里带 format 字样
     * 但结构不对的都不误判；空/截断/坏 JSON 返回 false 不抛。
     * 数据入口选错类时靠它指路「设置预设」，绝不自动应用。
     */
    public static boolean isPresetText(String text) {
        if (text == null) return false;
        String s = stripBom(text).trim();
        if (!s.startsWith("{")) return false;
        try {
            JSONObject root = new JSONObject(s);
            return FORMAT.equals(root.optString("format", ""))
                    && root.optJSONObject("settings") != null;
        } catch (Exception e) { return false; }
    }

    static String stripBom(String text) {
        return text != null && text.startsWith("\uFEFF")
                ? text.substring(1) : text;
    }

    public static final int BOOL = 0, INT = 1, STRING = 2;

    /** 一项设置参数的定义：键、类型、合法范围/枚举。 */
    public static final class Spec {
        public final String key;
        public final int type;
        public final int min, max;          // INT 范围（min>max=不限）
        public final String[] allowed;      // STRING 枚举（null=自由文本）
        public final int maxLen;            // STRING 长度上限
        Spec(String key, int type) { this(key, type, 1, 0, null, 0); }
        Spec(String key, int min, int max) { this(key, INT, min, max, null, 0); }
        Spec(String key, String[] allowed) { this(key, STRING, 1, 0, allowed, 0); }
        Spec(String key, int type, int min, int max, String[] allowed, int maxLen) {
            this.key = key; this.type = type; this.min = min; this.max = max;
            this.allowed = allowed; this.maxLen = maxLen;
        }
    }

    /**
     * 全设置清点（漏一项算没做完）：外观/动态色彩/自选色/深色/
     * 语言/字体/菜单栏样式与文字/图标模式色档/动画/卡片显示
     * 两组/隐藏账号/导出加密开关/解锁方式开关/生成器长度选项/
     * 个人资料名称。系统自动填充是系统状态、权限是系统授权，
     * 应用内无开关可记，不在预设内。
     */
    public static final Spec[] SPECS = {
        // 外观与主题
        new Spec("dynamic_color", BOOL),
        new Spec("seed_color", Integer.MIN_VALUE, Integer.MAX_VALUE),
        new Spec("dark_mode", new String[]{"system", "light", "dark"}),
        new Spec("lang", new String[]{"system", "zh", "en", "ja", "ko"}),
        new Spec("follow_system_font", BOOL),
        new Spec("anim_effects", BOOL),
        // 菜单栏
        new Spec("nav_style", 0, 1),
        new Spec("nav_show_text", BOOL),
        new Spec("nav_expand", BOOL),
        new Spec("nav_show_password", BOOL),
        new Spec("nav_show_totp", BOOL),
        new Spec("nav_show_passkey", BOOL),
        new Spec("nav_show_card", BOOL),
        new Spec("nav_show_generator", BOOL),
        new Spec("nav_show_settings", BOOL),
        // 桌面图标
        new Spec("icon_mode", new String[]{"dynamic", "custom", "manual"}),
        new Spec("icon_index", 0, 11),
        // 卡片显示两组（正常 / 隐藏账号时）
        new Spec("card_show_title", BOOL),
        new Spec("card_show_user", BOOL),
        new Spec("card_show_phone", BOOL),
        new Spec("card_show_url", BOOL),
        new Spec("hide_card_show_title", BOOL),
        new Spec("hide_card_show_user", BOOL),
        new Spec("hide_card_show_phone", BOOL),
        new Spec("hide_card_show_url", BOOL),
        // 隐私与加密开关
        new Spec("hide_accounts", BOOL),
        new Spec("export_encrypt", BOOL),
        new Spec("auto_download_update", BOOL),
        // 解锁方式开关状态（秘密本身不进预设）
        new Spec("pw_login", BOOL),
        new Spec("bio_enabled", BOOL),
        // 密码生成器长度与字符选项
        new Spec("gen_len", 8, 64),
        new Spec("gen_upper", BOOL),
        new Spec("gen_digit", BOOL),
        new Spec("gen_symbol", BOOL),
        // 个人资料名称（头像文件不进预设）
        new Spec("profile_name", STRING, 1, 0, null, 40),
    };

    /** 敏感键：出现即剥离，绝不应用、绝不导出。 */
    static boolean isSensitiveKey(String key) {
        // bio_enabled 只是开关状态，不是密钥，清单内合法参数
        if ("bio_enabled".equals(key)) return false;
        String k = key.toLowerCase();
        return k.contains("password") || k.contains("passwd")
                || k.contains("master") || k.contains("secret")
                || k.contains("credential") || k.contains("token")
                || k.startsWith("bio_") || k.equals("bio")
                || k.contains("vault") || k.contains("items")
                || k.contains("totp") || k.equals("key")
                || k.contains("private") || k.contains("salt");
    }

    public static Spec specOf(String key) {
        for (Spec s : SPECS) if (s.key.equals(key)) return s;
        return null;
    }

    /** 导出：只写清单内参数，传入的敏感/未知键一律不落文件。 */
    public static String build(Map<String, Object> values) throws Exception {
        JSONObject settings = new JSONObject();
        for (Spec s : SPECS) {
            Object v = values.get(s.key);
            if (v == null) continue;
            Object ok = validate(s, v);
            if (ok != null) settings.put(s.key, ok);
        }
        JSONObject root = new JSONObject();
        root.put("format", FORMAT);
        root.put("version", VERSION);
        root.put("app", "Keyo");
        root.put("settings", settings);
        return root.toString(2);
    }

    /** 解析结果：可应用值 + 被拒项（键:原因）+ 未知项 + 剥离的敏感项。 */
    public static final class Result {
        public final Map<String, Object> values = new LinkedHashMap<>();
        public final List<String> rejected = new ArrayList<>();
        public final List<String> unknown = new ArrayList<>();
        public final List<String> stripped = new ArrayList<>();
    }

    public static final class PresetException extends Exception {
        PresetException(String msg) { super(msg); }
    }

    /**
     * 解析预设文件。格式标识不对/结构坏=整包拒绝（抛异常）；
     * 单项非法只拒该项、未知参数忽略、敏感键剥离，不整包失败。
     */
    public static Result parse(String text) throws Exception {
        if (text == null || text.trim().isEmpty())
            throw new PresetException("empty");
        JSONObject root;
        try { root = new JSONObject(stripBom(text)); }
        catch (Exception e) { throw new PresetException("not-json"); }
        if (!FORMAT.equals(root.optString("format", "")))
            throw new PresetException("not-preset");
        JSONObject settings = root.optJSONObject("settings");
        if (settings == null) throw new PresetException("no-settings");
        Result r = new Result();
        Iterator<String> keys = settings.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object raw;
            try { raw = settings.get(key); }
            catch (Exception e) { raw = null; }
            if (isSensitiveKey(key)) { r.stripped.add(key); continue; }
            Spec s = specOf(key);
            if (s == null) { r.unknown.add(key); continue; }
            Object ok = validate(s, raw);
            if (ok == null) r.rejected.add(key);
            else r.values.put(key, ok);
        }
        // 卡片显示每组至少一项：整组全关的预设拒该组（与设置页同规矩）
        guardCardGroup(r, "card_show_");
        guardCardGroup(r, "hide_card_show_");
        return r;
    }

    static void guardCardGroup(Result r, String prefix) {
        String[] fields = {"title", "user", "phone", "url"};
        int present = 0, on = 0;
        for (String f : fields) {
            Object v = r.values.get(prefix + f);
            if (v != null) { present++; if (Boolean.TRUE.equals(v)) on++; }
        }
        if (present == 4 && on == 0) {
            for (String f : fields) {
                r.values.remove(prefix + f);
                r.rejected.add(prefix + f);
            }
        }
    }

    /** 校验并规范化单值；非法返回 null。数字字符串容忍转 int。 */
    static Object validate(Spec s, Object v) {
        if (v == null || v == JSONObject.NULL) return null;
        switch (s.type) {
            case BOOL:
                return v instanceof Boolean ? v : null;
            case INT: {
                long n;
                if (v instanceof Number) {
                    double d = ((Number) v).doubleValue();
                    if (d != Math.floor(d)) return null;
                    n = ((Number) v).longValue();
                } else if (v instanceof String) {
                    try { n = Long.parseLong(((String) v).trim()); }
                    catch (Exception e) { return null; }
                } else return null;
                if (s.min <= s.max && (n < s.min || n > s.max)) return null;
                if (n < Integer.MIN_VALUE || n > Integer.MAX_VALUE) return null;
                return (int) n;
            }
            default: { // STRING
                if (!(v instanceof String)) return null;
                String str = (String) v;
                if (s.allowed != null)
                    return Arrays.asList(s.allowed).contains(str) ? str : null;
                if (s.maxLen > 0 && str.length() > s.maxLen) return null;
                return str;
            }
        }
    }

    private SettingsPreset() { }
}
