package com.jamie.passvault;

/** 下拉刷新判定：顶部竖拉才拦截，阻尼封顶，阈值触发。 */
public class PullRefreshHarness {
    static int pass, fail;
    static void ck(String name, boolean ok) {
        if (ok) pass++; else { fail++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] args) {
        ck("top vertical pull intercepts",
                PullRefreshLogic.shouldIntercept(0, 2, 30, 8, false, false));
        ck("not top no intercept",
                !PullRefreshLogic.shouldIntercept(20, 0, 40, 8, false, false));
        ck("horizontal chips no intercept",
                !PullRefreshLogic.shouldIntercept(0, 50, 30, 8, false, false));
        ck("below slop no intercept",
                !PullRefreshLogic.shouldIntercept(0, 0, 8, 8, false, false));
        ck("selecting no intercept",
                !PullRefreshLogic.shouldIntercept(0, 0, 40, 8, true, false));
        ck("refreshing no intercept",
                !PullRefreshLogic.shouldIntercept(0, 0, 40, 8, false, true));
        ck("damped offset", PullRefreshLogic.dampedOffset(100, 96) == 45f);
        ck("damped caps", PullRefreshLogic.dampedOffset(1000, 96) == 96f);
        ck("damped negative zero",
                PullRefreshLogic.dampedOffset(-10, 96) == 0f);
        ck("trigger at threshold",
                PullRefreshLogic.shouldTrigger(56, 56));
        ck("no trigger below threshold",
                !PullRefreshLogic.shouldTrigger(55, 56));
        ck("progress half",
                PullRefreshLogic.progress(28, 56) == 0.5f);
        ck("progress caps", PullRefreshLogic.progress(90, 56) == 1f);
        System.out.println("PullRefreshHarness " + pass + "/" + (pass + fail));
        if (fail > 0) System.exit(1);
    }
}
