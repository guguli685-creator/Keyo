package com.jamie.passvault;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 软件更新检查：只读 GitHub 最新 Release 信息，不带任何库内数据。
 *  手动点「检查更新」或自动推送检查时才联网。 */
final class UpdateCheck {
    static final String LATEST_API =
            "https://api.github.com/repos/guguli685-creator/Keyo/releases/latest";
    static final String RELEASES_PAGE =
            "https://github.com/guguli685-creator/Keyo/releases";

    static final class Result {
        final String tag;      // 如 v1.72
        final String version;  // 如 1.72
        final String url;
        final boolean newer;
        final String error;

        Result(String tag, String version, String url, boolean newer,
                String error) {
            this.tag = tag;
            this.version = version;
            this.url = url;
            this.newer = newer;
            this.error = error;
        }
    }

    private UpdateCheck() {}

    static String currentVersion(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** 同步联网，必须在后台线程调用。 */
    static Result fetchLatest(Context ctx) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(LATEST_API).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent",
                    "Keyo/" + currentVersion(ctx));
            int code = conn.getResponseCode();
            if (code != 200)
                return new Result("", "", RELEASES_PAGE, false,
                        "HTTP " + code);
            String body;
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 512 * 1024)
                        return new Result("", "", RELEASES_PAGE, false,
                                "response too large");
                }
                body = new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
            JSONObject json = new JSONObject(body);
            String tag = json.optString("tag_name", "").trim();
            String url = json.optString("html_url", RELEASES_PAGE).trim();
            String version = tag.startsWith("v") || tag.startsWith("V")
                    ? tag.substring(1) : tag;
            if (version.isEmpty())
                return new Result(tag, version, url, false, "no tag");
            boolean newer = compare(version, currentVersion(ctx)) > 0;
            return new Result(tag, version,
                    url.isEmpty() ? RELEASES_PAGE : url, newer, "");
        } catch (Exception e) {
            String msg = e.getMessage();
            return new Result("", "", RELEASES_PAGE, false,
                    msg == null || msg.trim().isEmpty()
                            ? e.getClass().getSimpleName() : msg);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 点分数字版本比较：a>b 返回正数。非数字段按 0 处理。 */
    static int compare(String a, String b) {
        String[] pa = a == null ? new String[0] : a.split("\\.");
        String[] pb = b == null ? new String[0] : b.split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? parsePart(pa[i]) : 0;
            int vb = i < pb.length ? parsePart(pb[i]) : 0;
            if (va != vb) return va - vb;
        }
        return 0;
    }

    private static int parsePart(String s) {
        int value = 0;
        boolean any = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9') break;
            value = value * 10 + (ch - '0');
            any = true;
        }
        return any ? value : 0;
    }
}
