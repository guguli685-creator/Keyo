package com.jamie.passvault;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** 设置预设 harness：全参数往返一致、非法/未知处理、敏感剥离。 */
public class SettingsPresetHarness {
    static int pass = 0, fail = 0;
    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] args) throws Exception {
        // 全设置清点：一项不少（外观/深色/语言/字体/菜单栏/图标/
        // 动画/卡片两组/隐藏/导出加密/解锁开关/生成器/资料名）
        check("spec-count-29", SettingsPreset.SPECS.length == 29);

        Map<String, Object> all = new LinkedHashMap<>();
        all.put("dynamic_color", true);
        all.put("seed_color", 0xFFB03060);
        all.put("dark_mode", "dark");
        all.put("lang", "ja");
        all.put("follow_system_font", false);
        all.put("anim_effects", false);
        all.put("nav_style", 1);
        all.put("nav_show_text", false);
        all.put("nav_expand", false);
        all.put("nav_show_passkey", false);
        all.put("icon_mode", "custom");
        all.put("icon_index", 6);
        all.put("card_show_title", true);
        all.put("card_show_user", false);
        all.put("card_show_phone", true);
        all.put("card_show_url", true);
        all.put("hide_card_show_title", true);
        all.put("hide_card_show_user", true);
        all.put("hide_card_show_phone", false);
        all.put("hide_card_show_url", true);
        all.put("hide_accounts", true);
        all.put("export_encrypt", true);
        all.put("pw_login", false);
        all.put("bio_enabled", true);
        all.put("gen_len", 24);
        all.put("gen_upper", false);
        all.put("gen_digit", true);
        all.put("gen_symbol", false);
        all.put("profile_name", "苏婉晴");
        String json = SettingsPreset.build(all);
        check("format-marker", json.contains("keyo-settings-preset"));
        SettingsPreset.Result r = SettingsPreset.parse(json);
        boolean roundTrip = r.values.size() == all.size();
        for (Map.Entry<String, Object> e : all.entrySet())
            if (!Objects.equals(e.getValue(), r.values.get(e.getKey())))
                roundTrip = false;
        check("roundtrip-all-29", roundTrip);
        check("roundtrip-clean", r.rejected.isEmpty()
                && r.unknown.isEmpty() && r.stripped.isEmpty());

        // 导出剥离：敏感/未知键传入也不落文件
        Map<String, Object> dirty = new LinkedHashMap<>(all);
        dirty.put("master_password", "should-not-leak");
        dirty.put("bio_ct", "ciphertext");
        dirty.put("hidden_credential", "cred");
        dirty.put("unknown_thing", 1);
        String dirtyJson = SettingsPreset.build(dirty);
        check("export-strips-sensitive",
                !dirtyJson.contains("should-not-leak")
                        && !dirtyJson.contains("ciphertext")
                        && !dirtyJson.contains("unknown_thing"));

        // 导入剥离+未知+非法：不整包失败，好项照常应用
        String evil = "{\"format\":\"keyo-settings-preset\",\"version\":1,"
                + "\"settings\":{"
                + "\"dark_mode\":\"light\","
                + "\"master_password\":\"x\",\"bio_ct\":\"y\","
                + "\"credential\":\"z\",\"future_option\":true,"
                + "\"nav_style\":9,\"lang\":\"fr\",\"gen_len\":3,"
                + "\"icon_index\":99,\"hide_accounts\":\"yes\","
                + "\"anim_effects\":true}}";
        SettingsPreset.Result e = SettingsPreset.parse(evil);
        check("import-good-applies", "light".equals(e.values.get("dark_mode"))
                && Boolean.TRUE.equals(e.values.get("anim_effects")));
        check("import-strips-sensitive", e.stripped.size() == 3
                && !e.values.containsKey("master_password"));
        check("import-unknown-ignored", e.unknown.size() == 1
                && e.unknown.contains("future_option"));
        check("import-invalid-rejected", e.rejected.size() == 5
                && !e.values.containsKey("nav_style")
                && !e.values.containsKey("lang")
                && !e.values.containsKey("gen_len")
                && !e.values.containsKey("icon_index")
                && !e.values.containsKey("hide_accounts"));

        // 卡片组全关拒绝该组，另一组不受影响
        String cardOff = "{\"format\":\"keyo-settings-preset\",\"version\":1,"
                + "\"settings\":{\"card_show_title\":false,"
                + "\"card_show_user\":false,\"card_show_phone\":false,"
                + "\"card_show_url\":false,\"hide_card_show_title\":true}}";
        SettingsPreset.Result c = SettingsPreset.parse(cardOff);
        check("card-group-all-off-rejected",
                !c.values.containsKey("card_show_title")
                        && Boolean.TRUE.equals(
                                c.values.get("hide_card_show_title")));

        // 格式不对整包拒绝
        check("not-preset-rejected", throwsPreset(
                "{\"format\":\"other\",\"settings\":{}}"));
        check("not-json-rejected", throwsPreset("hello"));
        check("no-settings-rejected", throwsPreset(
                "{\"format\":\"keyo-settings-preset\"}"));
        // 数字字符串容忍、浮点拒绝
        SettingsPreset.Result num = SettingsPreset.parse(
                "{\"format\":\"keyo-settings-preset\",\"version\":1,"
                        + "\"settings\":{\"gen_len\":\"20\","
                        + "\"nav_style\":0.5}}");
        check("numeric-string-ok-float-rejected",
                Integer.valueOf(20).equals(num.values.get("gen_len"))
                        && num.rejected.contains("nav_style"));

        // v1.60 同类指路嗅探：按内容认预设，改名/BOM/空白都认
        check("sniff-real-preset", SettingsPreset.isPresetText(json));
        check("sniff-renamed-bom-whitespace",
                SettingsPreset.isPresetText("\uFEFF  \n" + json));
        check("sniff-minimal-preset", SettingsPreset.isPresetText(
                "{\"format\":\"keyo-settings-preset\","
                        + "\"settings\":{}}"));
        // 不误判：Bitwarden JSON / CSV / 带 format 字样结构不对
        check("sniff-bitwarden-not-preset",
                !SettingsPreset.isPresetText(
                        "{\"encrypted\":false,\"folders\":[],"
                                + "\"items\":[{\"name\":\"x\","
                                + "\"login\":{\"username\":\"u\","
                                + "\"password\":\"keyo-settings-preset\"}}]}"));
        check("sniff-csv-not-preset", !SettingsPreset.isPresetText(
                "name,url,username,password\n"
                        + "keyo-settings-preset,https://x,u,p\n"));
        check("sniff-format-word-wrong-structure",
                !SettingsPreset.isPresetText(
                        "{\"format\":\"keyo-settings-preset\"}")
                        && !SettingsPreset.isPresetText(
                                "{\"format\":\"keyo-settings-preset\","
                                        + "\"settings\":[]}")
                        && !SettingsPreset.isPresetText(
                                "note: \"format\":"
                                        + "\"keyo-settings-preset\""));
        // 空/截断/坏 JSON 不崩、返回 false
        check("sniff-empty-truncated-safe",
                !SettingsPreset.isPresetText(null)
                        && !SettingsPreset.isPresetText("")
                        && !SettingsPreset.isPresetText("   ")
                        && !SettingsPreset.isPresetText(
                                json.substring(0, 20))
                        && !SettingsPreset.isPresetText("{oops"));
        // BOM 预设走正式解析也通（指路过去不能再被拒）
        check("parse-bom-preset",
                SettingsPreset.parse("\uFEFF" + json).values.size()
                        == all.size());

        System.out.println("SettingsPresetHarness " + pass + "/" + (pass + fail));
        if (fail > 0) System.exit(1);
    }

    static boolean throwsPreset(String text) {
        try { SettingsPreset.parse(text); return false; }
        catch (SettingsPreset.PresetException e) { return true; }
        catch (Exception e) { return false; }
    }
}
