package com.jamie.passvault;

/** 首次动态跟随默认 + 全圆点遮罩桌面 harness。
 *  运行：javac -cp android.jar 编译 src 的 AppearanceDefaults、
 *  PasswordMask 与本文件后 java com.jamie.passvault.FirstRunHarness */
public class FirstRunHarness {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] args) {
        // 三种情况：新装落默认 / 老用户已选色不写 / 老用户未选色不写
        check("新装无保险箱无外观键 -> 落动态默认",
                AppearanceDefaults.shouldSeedDynamicDefaults(
                        false, false, false, false));
        check("老用户已有保险箱且已选图标模式 -> 不写",
                !AppearanceDefaults.shouldSeedDynamicDefaults(
                        true, true, false, false));
        check("老用户已有保险箱且已选动态色开关 -> 不写",
                !AppearanceDefaults.shouldSeedDynamicDefaults(
                        true, false, true, false));
        check("老用户已有保险箱且已选种子色 -> 不写",
                !AppearanceDefaults.shouldSeedDynamicDefaults(
                        true, false, false, true));
        check("老用户已有保险箱三键全缺失 -> 不擅自换色",
                !AppearanceDefaults.shouldSeedDynamicDefaults(
                        true, false, false, false));
        check("无保险箱但已选过任一外观键 -> 尊重已选不写",
                !AppearanceDefaults.shouldSeedDynamicDefaults(
                        false, true, false, false)
                && !AppearanceDefaults.shouldSeedDynamicDefaults(
                        false, false, true, false)
                && !AppearanceDefaults.shouldSeedDynamicDefaults(
                        false, false, false, true));

        // 全圆点遮罩：最后一位也不明文，长度/子串/getChars 一致
        String secret = "Ab3!xYz9";
        // 桌面 android.jar 是 stub 不能实例化 TransformationMethod，
        // 直接测 getTransformation 返回的 DotCharSequence 本体
        CharSequence masked = new PasswordMask.DotCharSequence(secret);
        check("遮罩长度与原文一致", masked.length() == secret.length());
        boolean allDots = true;
        for (int i = 0; i < masked.length(); i++)
            if (masked.charAt(i) != '•') allDots = false;
        check("每一位含最后一位都是圆点", allDots);
        check("遮罩 toString 全圆点",
                masked.toString().equals("••••••••"));
        check("遮罩 subSequence 全圆点",
                masked.subSequence(2, 5).toString().equals("•••"));
        char[] buf = new char[4];
        ((android.text.GetChars) masked).getChars(1, 5, buf, 0);
        check("遮罩 getChars 全圆点", new String(buf).equals("••••"));
        check("空文本遮罩为空",
                new PasswordMask.DotCharSequence("").length() == 0);

        System.out.println("FirstRunHarness " + passed + "/"
                + (passed + failed));
        if (failed > 0) System.exit(1);
    }
}
