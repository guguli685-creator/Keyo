package com.jamie.passvault;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 软件更新检查：只读公开版本信息，不带任何库内数据。
 *  先读官网 version.json（GitHub Pages），失败再读 GitHub API；
 *  api.github.com 在部分网络下连不上，双路互备。 */
final class UpdateCheck {
    static final String VERSION_JSON =
            "https://guguli685-creator.github.io/Keyo/version.json";
    static final String LATEST_API =
            "https://api.github.com/repos/guguli685-creator/Keyo/releases/latest";
    static final String RELEASES_PAGE =
            "https://github.com/guguli685-creator/Keyo/releases";

    static final class Result {
        final String tag;      // 如 v1.73
        final String version;  // 如 1.73
        final String url;
        final boolean newer;
        final String error;
        final String apkUrl;   // 官方 APK 直链，自动下载用
        final String sha256;   // 官网 version.json 给出的校验值
        final String shaUrl;   // GitHub 附件 .sha256 地址，备用校验

        Result(String tag, String version, String url, boolean newer,
                String error) {
            this(tag, version, url, newer, error, "", "", "");
        }

        Result(String tag, String version, String url, boolean newer,
                String error, String apkUrl, String sha256,
                String shaUrl) {
            this.tag = tag;
            this.version = version;
            this.url = url;
            this.newer = newer;
            this.error = error;
            this.apkUrl = apkUrl == null ? "" : apkUrl;
            this.sha256 = sha256 == null ? "" : sha256;
            this.shaUrl = shaUrl == null ? "" : shaUrl;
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
        Result site = fetch(ctx, VERSION_JSON, false);
        if (site.error.isEmpty()) return site;
        Result api = fetch(ctx, LATEST_API, true);
        if (api.error.isEmpty()) return api;
        return new Result("", "", RELEASES_PAGE, false,
                site.error + " / " + api.error);
    }

    private static Result fetch(Context ctx, String address,
            boolean githubApi) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(address).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("Accept", githubApi
                    ? "application/vnd.github+json" : "application/json");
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
            String tag = githubApi
                    ? json.optString("tag_name", "").trim()
                    : json.optString("tag", "").trim();
            String version = githubApi
                    ? (tag.startsWith("v") || tag.startsWith("V")
                            ? tag.substring(1) : tag)
                    : json.optString("version", "").trim();
            if (tag.isEmpty() && !version.isEmpty()) tag = "v" + version;
            String url = json.optString(githubApi ? "html_url" : "url",
                    RELEASES_PAGE).trim();
            if (version.isEmpty())
                return new Result(tag, version, url, false, "no version");
            boolean newer = compare(version, currentVersion(ctx)) > 0;
            String apkUrl = "", sha256 = "", shaUrl = "";
            if (githubApi) {
                JSONArray assets = json.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject asset = assets.optJSONObject(i);
                        if (asset == null) continue;
                        String name = asset.optString("name", "");
                        String dl = asset.optString(
                                "browser_download_url", "").trim();
                        if (name.endsWith(".apk")) apkUrl = dl;
                        else if (name.endsWith(".apk.sha256")) shaUrl = dl;
                    }
                }
            } else {
                apkUrl = json.optString("apk_url", "").trim();
                sha256 = json.optString("sha256", "").trim();
            }
            return new Result(tag, version,
                    url.isEmpty() ? RELEASES_PAGE : url, newer, "",
                    apkUrl, sha256, shaUrl);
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
