package com.jamie.passvault;

/** 失效绑定重新绑定口径：失效判定、替换旧 id、扫码新增自动绑定。 */
public class BindHarness {
    static int pass, fail;
    static void ck(String name, boolean ok) {
        if (ok) pass++; else { fail++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] args) {
        // 失效判定
        ck("未绑不是失效", !BindLogic.isDead("", false, false));
        ck("null 未绑不是失效", !BindLogic.isDead(null, false, false));
        ck("目标被删失效", BindLogic.isDead("old", false, false));
        ck("目标密钥空失效", BindLogic.isDead("old", true, true));
        ck("目标正常不失效", !BindLogic.isDead("old", true, false));
        // 重新绑定替换旧 id
        ck("新 id 替换旧 id", "new".equals(BindLogic.rebind("old", "new")));
        ck("新 id 空保持旧值", "old".equals(BindLogic.rebind("old", "")));
        ck("新 id null 保持旧值", "old".equals(BindLogic.rebind("old", null)));
        // 扫码/手动新增自动绑定：已有优先，否则新建
        ck("密钥已存在绑已有", "exist".equals(
                BindLogic.autoBindTarget("exist", "created")));
        ck("无已有绑新建", "created".equals(
                BindLogic.autoBindTarget("", "created")));
        ck("都无返回空", "".equals(BindLogic.autoBindTarget("", "")));
        // 组合：失效 -> 扫码新增 -> 绑回新条目
        String bind = "dead-id";
        ck("组合前失效", BindLogic.isDead(bind, false, false));
        bind = BindLogic.rebind(bind, BindLogic.autoBindTarget("", "scan-new"));
        ck("组合后绑新条目", "scan-new".equals(bind));
        ck("组合后不失效", !BindLogic.isDead(bind, true, false));
        System.out.println("BindHarness " + pass + "/" + (pass + fail));
        if (fail > 0) System.exit(1);
    }
}
