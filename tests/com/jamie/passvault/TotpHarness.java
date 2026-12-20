package com.jamie.passvault;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/** otpauth 全链离线 harness：Google 式标签拆邮箱、空格密钥、
 *  基于时间参数（period/digits/algorithm）真实生成、迁移码往返。 */
public class TotpHarness {
    static int pass = 0, fail = 0;

    static void check(String name, boolean ok) {
        if (ok) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static void varint(ByteArrayOutputStream out, long v) {
        while (true) {
            int b = (int) (v & 0x7F);
            v >>>= 7;
            if (v == 0) { out.write(b); return; }
            out.write(b | 0x80);
        }
    }

    static void bytesField(ByteArrayOutputStream out, int field, byte[] data) {
        varint(out, (field << 3) | 2);
        varint(out, data.length);
        out.write(data, 0, data.length);
    }

    static void intField(ByteArrayOutputStream out, int field, long v) {
        varint(out, field << 3);
        varint(out, v);
    }

    public static void main(String[] args) throws Exception {
        // Google 式：标签 issuer:邮箱、issuer 参数、secret 带空格
        Totp.Parsed g = Totp.parse("otpauth://totp/Google%3Auser%40gmail.com"
                + "?secret=JBSW%20Y3DP%20EHPK%203PXP&issuer=Google");
        check("google label title=issuer", "Google".equals(g.name));
        check("google label account=email", "user@gmail.com".equals(g.account));
        check("google secret spaces stripped",
                "JBSWY3DPEHPK3PXP".equals(g.secret));
        check("google time-based defaults",
                !g.hotp && g.period == 30 && g.digits == 6
                        && "SHA1".equals(g.algorithm));
        Totp.Parsed g2 = Totp.parse(g.storeValue());
        check("store roundtrip keeps account+issuer",
                "user@gmail.com".equals(g2.account)
                        && "Google".equals(g2.issuer)
                        && g.secret.equals(g2.secret));

        // 标签只有邮箱 + issuer 参数
        Totp.Parsed e = Totp.parse("otpauth://totp/user%40gmail.com"
                + "?secret=JBSWY3DPEHPK3PXP&issuer=Google");
        check("email-only label split",
                "Google".equals(e.name) && "user@gmail.com".equals(e.account));

        // 手动空格密钥与无空格同码
        String spaced = Totp.code("jbsw y3dp ehpk 3pxp", 59);
        String plain = Totp.code("JBSWY3DPEHPK3PXP", 59);
        check("manual spaced secret same code",
                spaced.equals(plain) && !"------".equals(spaced));

        // RFC 6238 向量（8 位）：SHA1/SHA256/SHA512
        String s1 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        check("rfc6238 sha1 t=59", "94287082".equals(Totp.code(
                "otpauth://totp/x?secret=" + s1 + "&digits=8", 59)));
        String s256 = Totp.base32Encode(
                "12345678901234567890123456789012"
                        .getBytes(StandardCharsets.UTF_8));
        check("rfc6238 sha256 t=59", "46119246".equals(Totp.code(
                "otpauth://totp/x?secret=" + s256
                        + "&digits=8&algorithm=SHA-256", 59)));
        StringBuilder seed512 = new StringBuilder();
        for (int i = 0; i < 6; i++) seed512.append("1234567890");
        seed512.append("1234"); // RFC 6238 SHA512 种子共 64 字节
        String s512 = Totp.base32Encode(
                seed512.toString().getBytes(StandardCharsets.UTF_8));
        check("rfc6238 sha512 t=59", "90693936".equals(Totp.code(
                "otpauth://totp/x?secret=" + s512
                        + "&digits=8&algorithm=SHA512", 59)));

        // 非默认 period 真实参与时间步：period=60 时 t=59 与 t=0 同码，
        // period=30 时不同周期
        Totp.Parsed p60 = Totp.parse("otpauth://totp/x?secret=" + s1
                + "&period=60&digits=8");
        check("period parsed+stored", p60.period == 60
                && Totp.parse(p60.storeValue()).period == 60);
        check("period60 same step", Totp.code(p60, 0).equals(Totp.code(p60, 59)));
        check("period60 next step differs",
                !Totp.code(p60, 59).equals(Totp.code(p60, 60)));

        // hotp 明确标记（上层拒绝，不假装 totp）
        check("hotp flagged", Totp.parse(
                "otpauth://hotp/x?secret=" + s1 + "&counter=1").hotp);

        // 谷歌迁移码：name=邮箱 issuer=Google digits=8 type=TOTP algo=SHA256
        ByteArrayOutputStream otp = new ByteArrayOutputStream();
        bytesField(otp, 1, "12345678901234567890123456789012"
                .getBytes(StandardCharsets.UTF_8));
        bytesField(otp, 2, "user@gmail.com".getBytes(StandardCharsets.UTF_8));
        bytesField(otp, 3, "Google".getBytes(StandardCharsets.UTF_8));
        intField(otp, 4, 2); // SHA256
        intField(otp, 5, 2); // 8 digits
        intField(otp, 6, 2); // TOTP
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        bytesField(payload, 1, otp.toByteArray());
        String mig = "otpauth-migration://offline?data="
                + Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(payload.toByteArray());
        List<Totp.Parsed> list = Totp.parseMigration(mig);
        check("migration one entry", list.size() == 1);
        if (list.size() == 1) {
            Totp.Parsed m = list.get(0);
            check("migration split account",
                    "Google".equals(m.name)
                            && "user@gmail.com".equals(m.account));
            check("migration params", m.digits == 8
                    && "SHA256".equals(m.algorithm) && !m.hotp);
            check("migration code matches rfc",
                    "46119246".equals(Totp.code(m, 59)));
            Totp.Parsed m2 = Totp.parse(m.storeValue());
            check("migration store roundtrip",
                    "user@gmail.com".equals(m2.account) && m2.digits == 8
                            && "SHA256".equals(m2.algorithm));
        }

        // v1.61 点链接导入判定：只认两种验证器协议，
        // https 网址与纯密钥都不是导入链接
        check("otp link otpauth", Totp.isOtpLink(
                "otpauth://totp/Google:user@gmail.com?secret=" + s1));
        check("otp link migration", Totp.isOtpLink(mig));
        check("otp link case+spaces", Totp.isOtpLink(
                "  OTPAUTH://totp/x?secret=" + s1 + "  "));
        check("otp link rejects https", !Totp.isOtpLink(
                "https://accounts.google.com/"));
        check("otp link rejects plain secret", !Totp.isOtpLink(s1));
        check("otp link rejects empty/null",
                !Totp.isOtpLink("") && !Totp.isOtpLink(null));

        // 纯密钥没有 URL：认不出服务名/账号，只能按默认参数出码；
        // 与同密钥默认 otpauth 链接出码一致，身份必须手填
        Totp.Parsed bare = Totp.parse(s1);
        check("bare secret no identity",
                bare.name.isEmpty() && bare.account.isEmpty()
                        && bare.issuer.isEmpty());
        check("bare secret default params",
                !bare.hotp && bare.period == 30 && bare.digits == 6
                        && "SHA1".equals(bare.algorithm));
        check("bare secret same code as link", Totp.code(bare, 59).equals(
                Totp.code("otpauth://totp/x?secret=" + s1, 59)));

        // v1.62 身份认领：来源顺序取第一个非空，网址主机名兜底，
        // 绝不按密钥本身猜；网址只认 http/https，otpauth 不是网址
        check("claim first non-empty", "Google".equals(
                Totp.claimIdentity("", "  ", " Google ", "GitHub")));
        check("claim all empty", Totp.claimIdentity(
                null, "", " ").isEmpty());
        check("host identity https www path", "accounts.google.com".equals(
                Totp.hostIdentity(
                        "https://www.accounts.google.com/signin?x=1")));
        check("host identity bare domain port", "github.com".equals(
                Totp.hostIdentity("github.com:443/login")));
        check("host identity rejects no-dot",
                Totp.hostIdentity("localhost").isEmpty());
        check("website bare domain adds https",
                "https://accounts.google.com".equals(
                        Totp.normalizeWebsiteUrl("accounts.google.com")));
        check("website https kept", "https://github.com/login".equals(
                Totp.normalizeWebsiteUrl(" https://github.com/login ")));
        check("website empty optional",
                "".equals(Totp.normalizeWebsiteUrl("  ")));
        check("website rejects otpauth",
                Totp.normalizeWebsiteUrl(
                        "otpauth://totp/x?secret=" + s1) == null);
        check("website rejects spaces/other scheme",
                Totp.normalizeWebsiteUrl("https://exa mple.com") == null
                        && Totp.normalizeWebsiteUrl(
                                "javascript://example.com") == null);

        System.out.println("TotpHarness " + pass + "/" + (pass + fail));
        if (fail > 0) System.exit(1);
    }
}
