package com.jamie.passvault;

import java.security.SecureRandom;

/** 随机生成离线 harness：长度/字符类齐全/两次不同/开关池口径。
 *  导出页随机模式把同一生成结果填入两框并锁定，填入一致由
 *  同一变量赋值保证，此处断言生成物本身满足导出校验（≥8）。 */
public class PasswordGenHarness {
    static int pass = 0, fail = 0;

    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static boolean hasAny(String s, String pool) {
        for (int i = 0; i < s.length(); i++)
            if (pool.indexOf(s.charAt(i)) >= 0) return true;
        return false;
    }

    public static void main(String[] args) {
        SecureRandom r = new SecureRandom();
        boolean lenOk = true, classesOk = true, poolOk = true;
        String prev = null;
        boolean differ = true;
        String all = PasswordGen.pool(true, true, true);
        for (int i = 0; i < 200; i++) {
            String g = PasswordGen.generateStrong(r, 20);
            if (g.length() != 20) lenOk = false;
            if (!hasAny(g, PasswordGen.LOWER)
                    || !hasAny(g, PasswordGen.UPPER)
                    || !hasAny(g, PasswordGen.DIGIT)
                    || !hasAny(g, PasswordGen.SYMBOL)) classesOk = false;
            for (int j = 0; j < g.length(); j++)
                if (all.indexOf(g.charAt(j)) < 0) poolOk = false;
            if (g.equals(prev)) differ = false;
            prev = g;
        }
        check("strong length 20 (200 samples)", lenOk);
        check("strong all classes present", classesOk);
        check("strong chars within pool", poolOk);
        check("consecutive generations differ", differ);
        check("strong passes export min length",
                PasswordGen.generateStrong(r, 20).length() >= 8);

        // 生成页池口径：关掉的类不出现
        boolean lowerOnly = true;
        for (int i = 0; i < 50; i++) {
            String g = PasswordGen.generate(r, 16, false, false, false);
            if (g.length() != 16 || hasAny(g, PasswordGen.UPPER)
                    || hasAny(g, PasswordGen.DIGIT)
                    || hasAny(g, PasswordGen.SYMBOL)) lowerOnly = false;
        }
        check("pool toggles respected", lowerOnly);

        System.out.println(pass + "/" + (pass + fail) + " passed");
        if (fail > 0) System.exit(1);
    }
}
