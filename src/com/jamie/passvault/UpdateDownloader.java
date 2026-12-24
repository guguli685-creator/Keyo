package com.jamie.passvault;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * 应用内自动下载更新：后台查到新版后自动把 APK 下载到缓存，
 * 校验 SHA-256、包名、版本与签名都对才算下好，再发通知，
 * 点通知拉起系统安装界面（最后一下确认是系统强制的）。
 * 只下载官网 version.json / GitHub Release 给出的官方地址。
 */
final class UpdateDownloader {
    interface Progress { void onProgress(int percent); }

    static final class Outcome {
        final File file;      // 下好且校验通过的 APK，失败为 null
        final String error;   // 失败原因，成功为空
        Outcome(File file, String error) { this.file = file; this.error = error; }
    }

    private UpdateDownloader() {}

    /** 自动下载开关：默认开，设置→关于可关；与设置预设同一份状态。 */
    static boolean autoDownloadOn(Context ctx) {
        return ctx.getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getBoolean("auto_download_update", true);
    }

    static File updateDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    static File apkFile(Context ctx, String tag) {
        String safe = tag == null ? "latest"
                : tag.replaceAll("[^A-Za-z0-9._-]", "_");
        return new File(updateDir(ctx), "Keyo-" + safe + ".apk");
    }

    /** 已下好且校验通过的安装包，没有返回 null。 */
    static File readyFile(Context ctx, UpdateCheck.Result result) {
        File f = apkFile(ctx, result.tag);
        if (!f.isFile() || f.length() == 0) return null;
        if (!result.sha256.isEmpty()
                && !result.sha256.equalsIgnoreCase(sha256Of(f))) return null;
        return verifyArchive(ctx, f, result) ? f : null;
    }

    /** 同步下载，必须在后台线程调用。已下好的直接复用。 */
    static Outcome download(Context ctx, UpdateCheck.Result result,
            Progress progress) {
        File ready = readyFile(ctx, result);
        if (ready != null) return new Outcome(ready, "");
        if (result.apkUrl.isEmpty())
            return new Outcome(null, "no apk url");
        String expected = result.sha256;
        if (expected.isEmpty() && !result.shaUrl.isEmpty()) {
            expected = fetchSha256(result.shaUrl);
            if (expected.isEmpty())
                return new Outcome(null, "sha256 fetch failed");
        }
        File target = apkFile(ctx, result.tag);
        File part = new File(target.getParentFile(),
                target.getName() + ".part");
        HttpURLConnection conn = null;
        try {
            conn = open(result.apkUrl);
            int code = conn.getResponseCode();
            if (code != 200) return new Outcome(null, "HTTP " + code);
            long total = conn.getContentLengthLong();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long done = 0;
            int lastPercent = -1;
            try (InputStream in = conn.getInputStream();
                    FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    digest.update(buf, 0, n);
                    done += n;
                    if (done > 64L * 1024 * 1024)
                        return new Outcome(null, "file too large");
                    if (progress != null && total > 0) {
                        int percent = (int) (done * 100 / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            progress.onProgress(percent);
                        }
                    }
                }
            }
            if (done == 0) return new Outcome(null, "empty file");
            String actual = hex(digest.digest());
            if (!expected.isEmpty() && !expected.equalsIgnoreCase(actual)) {
                part.delete();
                return new Outcome(null, "sha256 mismatch");
            }
            if (target.exists()) target.delete();
            if (!part.renameTo(target))
                return new Outcome(null, "rename failed");
            if (!verifyArchive(ctx, target, result)) {
                target.delete();
                return new Outcome(null, "package verify failed");
            }
            cleanOld(ctx, target);
            return new Outcome(target, "");
        } catch (Exception e) {
            String msg = e.getMessage();
            return new Outcome(null, msg == null || msg.trim().isEmpty()
                    ? e.getClass().getSimpleName() : msg);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void cleanOld(Context ctx, File keep) {
        File[] files = updateDir(ctx).listFiles();
        if (files == null) return;
        for (File f : files)
            if (!f.equals(keep)) f.delete();
    }

    private static HttpURLConnection open(String address) throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(address).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "Keyo");
        conn.setInstanceFollowRedirects(true);
        return conn;
    }

    private static String fetchSha256(String address) {
        HttpURLConnection conn = null;
        try {
            conn = open(address);
            if (conn.getResponseCode() != 200) return "";
            try (InputStream in = conn.getInputStream()) {
                byte[] buf = new byte[4096];
                int n = in.read(buf);
                if (n <= 0) return "";
                String text = new String(buf, 0, n, StandardCharsets.UTF_8)
                        .trim();
                String first = text.split("\\s+")[0].trim();
                return first.matches("[0-9a-fA-F]{64}") ? first : "";
            }
        } catch (Exception e) {
            return "";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static String sha256Of(File f) {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) digest.update(buf, 0, n);
            return hex(digest.digest());
        } catch (Exception e) {
            return "";
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** 包名、版本、签名三重核对：不是 Keyo 本人签的新版一律不装。 */
    static boolean verifyArchive(Context ctx, File apk,
            UpdateCheck.Result result) {
        try {
            PackageManager pm = ctx.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo archive = pm.getPackageArchiveInfo(
                    apk.getAbsolutePath(), flags);
            if (archive == null) return false;
            if (!ctx.getPackageName().equals(archive.packageName))
                return false;
            if (archive.versionName == null
                    || UpdateCheck.compare(archive.versionName,
                            UpdateCheck.currentVersion(ctx)) <= 0)
                return false;
            if (!result.version.isEmpty()
                    && UpdateCheck.compare(archive.versionName,
                            result.version) != 0)
                return false;
            PackageInfo current = pm.getPackageInfo(
                    ctx.getPackageName(), flags);
            byte[] a = firstCert(archive);
            byte[] b = firstCert(current);
            return a != null && b != null && Arrays.equals(a, b);
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] firstCert(PackageInfo info) {
        try {
            if (Build.VERSION.SDK_INT >= 28
                    && info.signingInfo != null) {
                Signature[] sigs = info.signingInfo
                        .getApkContentsSigners();
                if (sigs != null && sigs.length > 0)
                    return sigs[0].toByteArray();
                return null;
            }
            if (info.signatures != null && info.signatures.length > 0)
                return info.signatures[0].toByteArray();
        } catch (Exception ignored) {
        }
        return null;
    }

    static boolean canInstall(Context ctx) {
        return Build.VERSION.SDK_INT < 26
                || ctx.getPackageManager().canRequestPackageInstalls();
    }

    static Intent installSettingsIntent(Context ctx) {
        Intent it = new Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + ctx.getPackageName()));
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return it;
    }

    static Intent installIntent(Context ctx, File apk) {
        Uri uri = new Uri.Builder()
                .scheme("content")
                .authority(ctx.getPackageName() + ".fileprovider")
                .appendPath("updates")
                .appendPath(apk.getName())
                .build();
        Intent it = new Intent(Intent.ACTION_VIEW);
        it.setDataAndType(uri,
                "application/vnd.android.package-archive");
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return it;
    }
}
