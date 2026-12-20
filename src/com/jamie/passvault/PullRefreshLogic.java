package com.jamie.passvault;

/** 下拉刷新纯逻辑：密码/验证/卡包三页共用同一套判定，
 *  MainActivity 与离线 harness 共用，不各写一份。 */
final class PullRefreshLogic {
    private PullRefreshLogic() {}

    /** 只在列表顶部、竖直下拉占主导时拦截；横滑文件夹 chips、
     *  多选、刷新中都不抢手势。 */
    static boolean shouldIntercept(int scrollY, float dx, float dy,
            float touchSlop, boolean selecting, boolean refreshing) {
        return scrollY <= 0 && !selecting && !refreshing
                && dy > touchSlop && dy > Math.abs(dx) * 1.2f;
    }

    /** 下拉阻尼：越拉越重，封顶不把页面拖飞。 */
    static float dampedOffset(float dy, float maxOffset) {
        if (dy <= 0 || maxOffset <= 0) return 0f;
        return Math.min(maxOffset, dy * 0.45f);
    }

    static boolean shouldTrigger(float offset, float threshold) {
        return threshold > 0 && offset >= threshold;
    }

    /** 指示器进度 0..1：到阈值满格，继续拉不再涨。 */
    static float progress(float offset, float threshold) {
        if (offset <= 0 || threshold <= 0) return 0f;
        return Math.min(1f, offset / threshold);
    }
}
