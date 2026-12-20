package com.jamie.passvault;

/** 尾部图标槽位几何断言：中心距≥触控宽不重叠、文字区宽>0。 */
public class TrailingIconsHarness {
    static int pass = 0, fail = 0;
    static void ck(boolean ok, String name) {
        if (ok) pass++; else { fail++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] a) {
        // 1/2/3 图标框：相邻槽中心距恒 44 = 触控宽，不侵占
        for (int n = 1; n <= 3; n++)
            for (int s = 0; s + 1 < n; s++)
                ck(TrailingIcons.centerFromRightDp(s + 1)
                        - TrailingIcons.centerFromRightDp(s)
                        >= TrailingIcons.SLOT_DP, "centerDist n=" + n + " s=" + s);
        // 槽区间互不重叠：[margin, margin+44) 两两不交
        for (int i = 0; i < 3; i++)
            for (int j = i + 1; j < 3; j++)
                ck(TrailingIcons.marginDp(j)
                        >= TrailingIcons.marginDp(i) + TrailingIcons.SLOT_DP,
                        "noOverlap " + i + "/" + j);
        // 文字右内边距盖住全部图标 + 间隙，长文本不钻图标底
        for (int n = 1; n <= 3; n++)
            ck(TrailingIcons.textPaddingDp(n)
                    >= TrailingIcons.marginDp(n - 1) + TrailingIcons.SLOT_DP,
                    "textPad n=" + n);
        // 窄屏 320dp 框：左内边距16 + 文字区 + 右内边距，文字区 >0
        for (int n = 1; n <= 3; n++)
            ck(320 - 16 - TrailingIcons.textPaddingDp(n) > 0,
                    "textWidth n=" + n);
        // 与旧正确值一致：1图标56 / 2图标100 / 3图标144
        ck(TrailingIcons.textPaddingDp(1) == 56, "pad1");
        ck(TrailingIcons.textPaddingDp(2) == 100, "pad2");
        ck(TrailingIcons.textPaddingDp(3) == 144, "pad3");
        ck(TrailingIcons.marginDp(0) == 6
                && TrailingIcons.marginDp(1) == 50
                && TrailingIcons.marginDp(2) == 94, "margins");
        System.out.println("TrailingIconsHarness " + pass + "/" + (pass + fail));
        if (fail > 0) System.exit(1);
    }
}
