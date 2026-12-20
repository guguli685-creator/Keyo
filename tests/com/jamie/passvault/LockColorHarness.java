package com.jamie.passvault;

/** 解锁页跟随图标取色桌面 harness：12 色档 × 浅/深派生配色对比度断言。
 *  运行：javac 编译 src 的 IconPalette + 本文件后
 *  java com.jamie.passvault.LockColorHarness */
public class LockColorHarness {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] args) {
        int[] icons = {
                0xFF0A5A48, 0xFF6750A4, 0xFF0B57D0, 0xFF386A20,
                0xFF984061, 0xFFE65100, 0xFFC2185B, 0xFFB3261E,
                0xFF00838F, 0xFF3949AB, 0xFF6D4C41, 0xFF455A64};
        String[] names = {"青绿", "紫", "蓝", "绿", "红棕", "橙",
                "粉", "红", "青", "靛", "棕", "灰蓝"};
        double minBtn = 99, minMark = 99, minSub = 99, minInk = 99, minAccent = 99;
        for (int i = 0; i < icons.length; i++) {
            // 指纹框 overlay 色 = 主按钮色，白字达标且与解锁按钮同源
            check(names[i] + " overlay 白字对比度",
                    IconPalette.contrast(0xFFFFFFFF,
                            IconPalette.buttonColor(icons[i])) >= 4.5);
            for (boolean dark : new boolean[]{false, true}) {
                IconPalette.Palette p = IconPalette.lockPalette(icons[i], dark);
                String tag = names[i] + (dark ? " 深" : " 浅");
                double btn = IconPalette.contrast(0xFFFFFFFF, p.accent);
                double mark = IconPalette.contrast(p.mark, p.soft);
                double sub = Math.min(IconPalette.contrast(p.sub, p.bg),
                        IconPalette.contrast(p.sub, p.surface));
                double ink = IconPalette.contrast(p.ink, p.bg);
                double accent = Math.min(IconPalette.contrast(p.accentText, p.card2),
                        IconPalette.contrast(p.accentText, p.surface));
                minBtn = Math.min(minBtn, btn);
                minMark = Math.min(minMark, mark);
                minSub = Math.min(minSub, sub);
                minInk = Math.min(minInk, ink);
                minAccent = Math.min(minAccent, accent);
                check(tag + " 主按钮白字", btn >= 4.5);
                check(tag + " 标志与底色", mark >= 4.5);
                check(tag + " 次级文字", sub >= 4.5);
                check(tag + " 主文字", ink >= 7.0);
                check(tag + " 指纹按钮/眼睛激活色", accent >= 4.5);
                check(tag + " 主按钮与 overlay 同色",
                        p.accent == IconPalette.buttonColor(icons[i]));
            }
        }
        System.out.printf("MIN 主按钮=%.2f 标志=%.2f 次级=%.2f 主文字=%.2f 强调=%.2f%n",
                minBtn, minMark, minSub, minInk, minAccent);
        System.out.println("LockColorHarness " + passed + "/" + (passed + failed));
        if (failed > 0) System.exit(1);
    }
}
