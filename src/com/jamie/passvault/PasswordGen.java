package com.jamie.passvault;

import java.security.SecureRandom;

/** 随机密码生成唯一逻辑：生成页/随机弹窗/导出密码共用字符池，
 *  随机源由调用方传入（MainActivity 的 SecureRandom 单例）。
 *  字符池避开易混淆字符（l/o/I/O/0/1）。 */
public final class PasswordGen {
    public static final String LOWER = "abcdefghjkmnpqrstuvwxyz";
    public static final String UPPER = "ABCDEFGHJKMNPQRSTUVWXYZ";
    public static final String DIGIT = "23456789";
    public static final String SYMBOL = "!@#$%^&*_-+=";

    private PasswordGen() { }

    /** 按开关拼字符池（生成页/弹窗用）。 */
    public static String pool(boolean upper, boolean digit, boolean symbol) {
        String pool = LOWER;
        if (upper) pool += UPPER;
        if (digit) pool += DIGIT;
        if (symbol) pool += SYMBOL;
        return pool;
    }

    /** 从字符池等概率抽 len 位（生成页/弹窗用）。 */
    public static String generate(SecureRandom r, int len,
            boolean upper, boolean digit, boolean symbol) {
        String pool = pool(upper, digit, symbol);
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++)
            sb.append(pool.charAt(r.nextInt(pool.length())));
        return sb.toString();
    }

    /** 强随机：大小写+数字+符号每类至少一个，其余从全池抽，
     *  最后 Fisher-Yates 打乱，保证类的位置不可预测（导出密码用）。 */
    public static String generateStrong(SecureRandom r, int len) {
        if (len < 4) len = 4;
        String[] classes = {LOWER, UPPER, DIGIT, SYMBOL};
        String pool = pool(true, true, true);
        char[] out = new char[len];
        for (int i = 0; i < classes.length; i++)
            out[i] = classes[i].charAt(r.nextInt(classes[i].length()));
        for (int i = classes.length; i < len; i++)
            out[i] = pool.charAt(r.nextInt(pool.length()));
        for (int i = len - 1; i > 0; i--) {
            int j = r.nextInt(i + 1);
            char tmp = out[i]; out[i] = out[j]; out[j] = tmp;
        }
        return new String(out);
    }
}
