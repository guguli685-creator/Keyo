package com.jamie.passvault;

import android.content.Context;

import java.io.File;

/** 进程内解锁会话：MainActivity 与自动填充服务共用同一份保险箱。
 *  未解锁时 items 为空、unlocked=false，填充服务绝不给出明文。 */
public class Session {
    private static Vault vault;
    private static boolean unlocked = false;
    // 自动填充先行时暂存的验证器链接：只在进程内存，含密钥不落盘；
    // 下次普通打开 Keyo 取走走确认导入，锁定即清。
    private static String pendingOtpLink = "";

    public static synchronized Vault vault(Context ctx) {
        if (vault == null)
            vault = new Vault(new File(ctx.getApplicationContext().getFilesDir(), "vault.pv"));
        return vault;
    }

    public static synchronized boolean isUnlocked() { return unlocked; }

    /** 本机设备 id：首次生成随机 UUID 存私有偏好，离线同步 origin 用，
     *  不进配对二维码明文、不跨机同步。 */
    public static String deviceId(Context ctx) {
        android.content.SharedPreferences prefs = ctx.getApplicationContext()
                .getSharedPreferences("sync", Context.MODE_PRIVATE);
        String id = prefs.getString("device_id", "");
        if (id == null || id.isEmpty()) {
            id = java.util.UUID.randomUUID().toString();
            prefs.edit().putString("device_id", id).apply();
        }
        return id;
    }

    public static synchronized void markUnlocked() { unlocked = true; }

    public static synchronized void stashOtpLink(String link) {
        pendingOtpLink = link == null ? "" : link;
    }

    public static synchronized String takeOtpLink() {
        String link = pendingOtpLink;
        pendingOtpLink = "";
        return link;
    }

    public static synchronized void lock() {
        unlocked = false;
        pendingOtpLink = "";
        if (vault != null) vault.lock();
    }
}
