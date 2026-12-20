package com.jamie.passvault;

import java.io.ByteArrayOutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** 标准 TOTP（RFC 6238），otpauth:// 与谷歌验证器迁移码解析。 */
public class Totp {
    /** 只认验证器协议链接；纯密钥、https 网址都不是导入链接。
     *  纯密钥本身不带服务名/账号，只能按默认参数出码，身份靠手填。 */
    public static boolean isOtpLink(String s) {
        if (s == null) return false;
        String low = s.trim().toLowerCase();
        return low.startsWith("otpauth://")
                || low.startsWith("otpauth-migration://");
    }

    /** 身份认领：纯密钥不带服务名/账号，按来源顺序取第一个非空身份，
     *  链接身份、绑定记录、文件字段依次兜底，绝不按密钥本身猜。 */
    public static String claimIdentity(String... candidates) {
        if (candidates == null) return "";
        for (String s : candidates)
            if (s != null && !s.trim().isEmpty()) return s.trim();
        return "";
    }

    /** 文件里只有网址时用主机名认领标题（上下文，不是猜密钥）。 */
    public static String hostIdentity(String url) {
        if (url == null) return "";
        String s = url.trim();
        if (s.isEmpty()) return "";
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int at = s.lastIndexOf('@');
        if (at >= 0) s = s.substring(at + 1);
        int end = s.length();
        for (char c : new char[]{'/', '?', '#', ':'}) {
            int i = s.indexOf(c);
            if (i >= 0 && i < end) end = i;
        }
        s = s.substring(0, end).trim().toLowerCase();
        if (s.startsWith("www.")) s = s.substring(4);
        return s.contains(".") ? s : "";
    }

    /** 验证器网址只存 http/https 网站；裸域名补 https。
     *  otpauth 链接不是网址，返回 null 让上层明示填错框。空串可空。 */
    public static String normalizeWebsiteUrl(String url) {
        if (url == null || url.trim().isEmpty()) return "";
        String s = url.trim();
        if (s.contains(" ") || s.contains("\n") || s.contains("\t"))
            return null;
        String low = s.toLowerCase();
        if (low.startsWith("https://") || low.startsWith("http://"))
            return hostIdentity(s).isEmpty() ? null : s;
        if (s.contains("://")) return null;
        return hostIdentity(s).isEmpty() ? null : "https://" + s;
    }

    public static class Parsed {
        public String name = "", secret = "", issuer = "", account = "", algorithm = "SHA1";
        public int digits = 6, period = 30;
        public boolean hotp = false;
        /** 有 issuer/账号或非默认参数时存完整 otpauth 链接，
         *  基于时间参数与邮箱账号一并保留；纯默认只存密钥兼容旧数据。 */
        public String storeValue() {
            if (secret.isEmpty()) return "";
            if (digits == 6 && period == 30 && "SHA1".equals(algorithm)
                    && !hotp && issuer.isEmpty() && account.isEmpty())
                return secret;
            try {
                String label = !issuer.isEmpty() && !account.isEmpty()
                        ? issuer + ":" + account
                        : !account.isEmpty() ? account : name;
                return "otpauth://totp/"
                        + java.net.URLEncoder.encode(label, "UTF-8")
                        + "?secret=" + secret + "&digits=" + digits
                        + "&period=" + period + "&algorithm=" + algorithm
                        + (issuer.isEmpty() ? "" : "&issuer="
                                + java.net.URLEncoder.encode(issuer, "UTF-8"));
            } catch (Exception e) {
                return secret;
            }
        }
    }

    public static Parsed parse(String s) {
        Parsed p = new Parsed();
        if (s == null) return p;
        s = s.trim();
        if (s.toLowerCase().startsWith("otpauth://")) {
            try {
                String rest = s.substring("otpauth://".length());
                int q = rest.indexOf('?');
                String label = q >= 0 ? rest.substring(0, q) : rest;
                int slash = label.indexOf('/');
                String type = slash >= 0 ? label.substring(0, slash) : "";
                p.hotp = "hotp".equalsIgnoreCase(type);
                if (slash >= 0) label = label.substring(slash + 1);
                String decodedLabel = URLDecoder.decode(label, "UTF-8");
                Map<String, String> m = new HashMap<>();
                if (q >= 0) for (String kv : rest.substring(q + 1).split("&")) {
                    int eq = kv.indexOf('=');
                    if (eq > 0) m.put(kv.substring(0, eq).toLowerCase(),
                            URLDecoder.decode(kv.substring(eq + 1), "UTF-8"));
                }
                p.secret = m.getOrDefault("secret", "");
                p.issuer = m.getOrDefault("issuer", "");
                String algo = m.getOrDefault("algorithm", "SHA1")
                        .toUpperCase().replace("-", "");
                if (algo.equals("SHA256") || algo.equals("SHA512") || algo.equals("SHA1"))
                    p.algorithm = algo;
                try { p.digits = Integer.parseInt(m.getOrDefault("digits", "6")); }
                catch (Exception ignored) {}
                if (p.digits < 4 || p.digits > 10) p.digits = 6;
                try { p.period = Integer.parseInt(m.getOrDefault("period", "30")); }
                catch (Exception ignored) {}
                if (p.period <= 0 || p.period > 3600) p.period = 30;
                // 标签标准形 issuer:账号（邮箱）：拆开自动填，
                // 标题=issuer/服务名，账号=邮箱，不让用户补填
                int colon = decodedLabel.indexOf(':');
                if (colon > 0 && colon < decodedLabel.length() - 1) {
                    String labelIssuer = decodedLabel.substring(0, colon).trim();
                    p.account = decodedLabel.substring(colon + 1).trim();
                    if (p.issuer.isEmpty()) p.issuer = labelIssuer;
                    p.name = p.issuer.isEmpty() ? labelIssuer : p.issuer;
                } else if (!p.issuer.isEmpty()
                        && !decodedLabel.equals(p.issuer)) {
                    p.account = decodedLabel.trim();
                    p.name = p.issuer;
                } else {
                    p.name = decodedLabel.trim();
                }
                if (p.name.isEmpty()) p.name = p.issuer;
            } catch (Exception ignored) {}
        } else {
            p.secret = s;
        }
        p.secret = p.secret.replaceAll("[\\s-]", "").toUpperCase();
        return p;
    }

    static byte[] base32(String s) {
        String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int bits = 0, val = 0;
        for (char ch : s.toCharArray()) {
            int idx = alpha.indexOf(ch);
            if (idx < 0) continue;
            val = (val << 5) | idx; bits += 5;
            if (bits >= 8) { out.write((val >>> (bits - 8)) & 0xFF); bits -= 8; }
        }
        return out.toByteArray();
    }

    static String base32Encode(byte[] data) {
        String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        StringBuilder sb = new StringBuilder();
        int bits = 0, val = 0;
        for (byte b : data) {
            val = (val << 8) | (b & 0xFF); bits += 8;
            while (bits >= 5) {
                sb.append(alpha.charAt((val >>> (bits - 5)) & 0x1F));
                bits -= 5;
            }
        }
        if (bits > 0) sb.append(alpha.charAt((val << (5 - bits)) & 0x1F));
        return sb.toString();
    }

    /** field 可为纯密钥或完整 otpauth 链接（非默认参数）。 */
    public static String code(String field, long epochSec) {
        Parsed p = parse(field);
        return code(p, epochSec);
    }

    public static String code(Parsed p, long epochSec) {
        String dashes = "------";
        try {
            byte[] key = base32(p.secret);
            if (key.length == 0) return dashes;
            long counter = epochSec / p.period;
            byte[] msg = new byte[8];
            for (int i = 7; i >= 0; i--) { msg[i] = (byte) (counter & 0xFF); counter >>>= 8; }
            String macAlgo = "Hmac" + p.algorithm;
            Mac mac = Mac.getInstance(macAlgo);
            mac.init(new SecretKeySpec(key, macAlgo));
            byte[] hash = mac.doFinal(msg);
            int off = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[off] & 0x7F) << 24) | ((hash[off + 1] & 0xFF) << 16)
                    | ((hash[off + 2] & 0xFF) << 8) | (hash[off + 3] & 0xFF);
            int mod = 1;
            for (int i = 0; i < p.digits; i++) mod *= 10;
            return String.format("%0" + p.digits + "d", binary % mod);
        } catch (Exception e) {
            return dashes;
        }
    }

    // ---------- 谷歌身份验证器迁移码 otpauth-migration://offline?data=... ----------
    // Payload protobuf: field1 repeated OtpParameters
    //   {1 secret bytes, 2 name, 3 issuer, 4 algorithm enum, 5 digits enum,
    //    6 type enum, 7 counter}
    // algorithm: 0未指定 1 SHA1 2 SHA256 3 SHA512 4 MD5
    // digits: 0未指定 1 六位 2 八位；type: 0未指定 1 HOTP 2 TOTP

    public static List<Parsed> parseMigration(String url) {
        List<Parsed> out = new ArrayList<>();
        try {
            int idx = url.indexOf("data=");
            if (idx < 0) return out;
            String data = url.substring(idx + 5);
            int amp = data.indexOf('&');
            if (amp >= 0) data = data.substring(0, amp);
            data = URLDecoder.decode(data, "UTF-8");
            byte[] payload = Base64.getUrlDecoder().decode(data);
            int[] pos = {0};
            while (pos[0] < payload.length) {
                long tag = readVarint(payload, pos);
                int field = (int) (tag >>> 3), wire = (int) (tag & 7);
                if (wire == 2) {
                    int len = (int) readVarint(payload, pos);
                    byte[] chunk = new byte[len];
                    System.arraycopy(payload, pos[0], chunk, 0, len);
                    pos[0] += len;
                    if (field == 1) {
                        Parsed p = parseOtpParameters(chunk);
                        if (p != null && !p.secret.isEmpty()) out.add(p);
                    }
                } else {
                    skipField(payload, pos, wire);
                }
            }
        } catch (Exception ignored) {
            out.clear();
        }
        return out;
    }

    static Parsed parseOtpParameters(byte[] buf) {
        Parsed p = new Parsed();
        String name = "", issuer = "";
        int[] pos = {0};
        try {
            while (pos[0] < buf.length) {
                long tag = readVarint(buf, pos);
                int field = (int) (tag >>> 3), wire = (int) (tag & 7);
                if (wire == 2) {
                    int len = (int) readVarint(buf, pos);
                    byte[] chunk = new byte[len];
                    System.arraycopy(buf, pos[0], chunk, 0, len);
                    pos[0] += len;
                    if (field == 1) p.secret = base32Encode(chunk);
                    else if (field == 2) name = new String(chunk, StandardCharsets.UTF_8);
                    else if (field == 3) issuer = new String(chunk, StandardCharsets.UTF_8);
                } else if (wire == 0) {
                    long v = readVarint(buf, pos);
                    if (field == 4) {
                        p.algorithm = v == 2 ? "SHA256" : v == 3 ? "SHA512" : "SHA1";
                    } else if (field == 5) {
                        p.digits = v == 2 ? 8 : 6;
                    } else if (field == 6) {
                        p.hotp = v == 1;
                    }
                } else {
                    skipField(buf, pos, wire);
                }
            }
        } catch (Exception e) {
            return null;
        }
        p.issuer = issuer;
        // 迁移码 name 多为账号邮箱、issuer 为服务名，同样拆开填
        int colon = name.indexOf(':');
        if (colon > 0 && colon < name.length() - 1
                && (issuer.isEmpty()
                        || name.substring(0, colon).trim().equals(issuer))) {
            if (p.issuer.isEmpty())
                p.issuer = name.substring(0, colon).trim();
            p.account = name.substring(colon + 1).trim();
            p.name = p.issuer;
        } else if (!issuer.isEmpty() && !name.equals(issuer)) {
            p.account = name.trim();
            p.name = issuer;
        } else {
            p.name = name.trim();
        }
        if (p.name.isEmpty()) p.name = issuer;
        return p;
    }

    static long readVarint(byte[] buf, int[] pos) {
        long result = 0;
        int shift = 0;
        while (pos[0] < buf.length) {
            byte b = buf[pos[0]++];
            result |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) break;
            shift += 7;
        }
        return result;
    }

    static void skipField(byte[] buf, int[] pos, int wire) {
        if (wire == 0) readVarint(buf, pos);
        else if (wire == 1) pos[0] += 8;
        else if (wire == 5) pos[0] += 4;
        else if (wire == 2) {
            int len = (int) readVarint(buf, pos);
            pos[0] += len;
        }
    }
}
