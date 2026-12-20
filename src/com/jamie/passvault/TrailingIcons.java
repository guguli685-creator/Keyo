package com.jamie.passvault;

/** 输入框尾部图标统一槽位几何（dp）：所有带尾部图标的框共用一处，
 *  不再每框手写右距——手写曾把小眼睛与复制/生成写到同一右距重叠。
 *  槽 0 最靠右，往左依次递增；每槽 44dp 触控宽、右边距 6dp，
 *  图标中心距恒为 44dp 互不侵占；文字右内边距按图标数留足，
 *  长文本不钻到图标底下。 */
final class TrailingIcons {
    static final int SLOT_DP = 44;
    static final int EDGE_DP = 6;
    static final int TEXT_GAP_DP = 6;

    private TrailingIcons() {}

    /** 第 slot 个图标（0=最右）的右外边距 dp。 */
    static int marginDp(int slot) {
        return EDGE_DP + slot * SLOT_DP;
    }

    /** 第 slot 个图标中心距框右边的距离 dp。 */
    static int centerFromRightDp(int slot) {
        return marginDp(slot) + SLOT_DP / 2;
    }

    /** count 个尾部图标时输入文字的右内边距 dp。 */
    static int textPaddingDp(int count) {
        return EDGE_DP + count * SLOT_DP + TEXT_GAP_DP;
    }
}
