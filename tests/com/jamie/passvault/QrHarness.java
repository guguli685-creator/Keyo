package com.jamie.passvault;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** 配对码渲染解码实测：与扫码页同口径（只认 QR、无 TRY_HARDER）。
 *  运行：javac -cp libs/zxing-core-3.5.3.jar 编译 QrRender + 本文件后
 *  java -cp ... com.jamie.passvault.QrHarness */
public class QrHarness {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }

    static String decode(int[] px, int size) {
        MultiFormatReader reader = new MultiFormatReader();
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        List<BarcodeFormat> fmts = new ArrayList<>();
        fmts.add(BarcodeFormat.QR_CODE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, fmts);
        reader.setHints(hints);
        try {
            return reader.decodeWithState(new BinaryBitmap(
                    new HybridBinarizer(
                            new RGBLuminanceSource(size, size, px))))
                    .getText();
        } catch (Exception e) {
            return null;
        } finally {
            reader.reset();
        }
    }

    static int[] downscale(int[] px, int size, int out) {
        int[] r = new int[out * out];
        for (int y = 0; y < out; y++)
            for (int x = 0; x < out; x++) {
                int sx = x * size / out, sy = y * size / out;
                r[y * out + x] = px[sy * size + sx];
            }
        return r;
    }

    static int[] blur(int[] px, int size) {
        int[] r = new int[px.length];
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                long sr = 0, sg = 0, sb = 0;
                int cnt = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < 0 || yy < 0 || xx >= size || yy >= size)
                            continue;
                        int c = px[yy * size + xx];
                        sr += (c >> 16) & 0xFF;
                        sg += (c >> 8) & 0xFF;
                        sb += c & 0xFF;
                        cnt++;
                    }
                r[y * size + x] = 0xFF000000
                        | ((int) (sr / cnt) << 16)
                        | ((int) (sg / cnt) << 8)
                        | (int) (sb / cnt);
            }
        return r;
    }

    static int[] noise(int[] px, int amp, long seed) {
        Random rnd = new Random(seed);
        int[] r = new int[px.length];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int d = rnd.nextInt(amp * 2 + 1) - amp;
            int rr = clamp(((c >> 16) & 0xFF) + d);
            int gg = clamp(((c >> 8) & 0xFF) + d);
            int bb = clamp((c & 0xFF) + d);
            r[i] = 0xFF000000 | (rr << 16) | (gg << 8) | bb;
        }
        return r;
    }

    static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    public static void main(String[] args) throws Exception {
        // 真实长度配对码：KEYOSYNC1. + 约 215 字符 base64url
        StringBuilder sb = new StringBuilder("KEYOSYNC1.");
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
                + "0123456789-_";
        Random rnd = new Random(42);
        for (int i = 0; i < 215; i++)
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        String payload = sb.toString();
        BitMatrix m = QrRender.encode(payload);
        System.out.println("payload len=" + payload.length()
                + " modules=" + m.getWidth());

        // 配色：粉色主题（截图同款）/ 默认青绿 / 深色模式浅卡
        int[][] palettes = {
            {0xFF5C2434, 0xFFF6E3EA}, // 粉：深酒红模块 / 柔粉卡面
            {0xFF0A5243, 0xFFD3E8DC}, // 青绿：ACCENT_DARK / ACCENT_SOFT
            {0xFF243B53, 0xFFE3EAF2}, // 深色模式：深蓝模块 / 浅蓝灰卡面
            {0xFF4A2C14, 0xFFF3E8D8}, // 橙棕主题
        };
        String[] names = {"粉色", "青绿", "深色浅卡", "橙棕"};
        for (int i = 0; i < palettes.length; i++) {
            int fg = palettes[i][0], bg = palettes[i][1];
            double cr = QrRender.contrast(fg, bg);
            check(names[i] + " 对比度>=7 (" + String.format("%.2f", cr) + ")",
                    cr >= 7);
            int[] px = QrRender.renderPixels(m, 900, fg, bg);
            check(names[i] + " 原尺寸900解码", payload.equals(decode(px, 900)));
            int[] half = downscale(px, 900, 450);
            check(names[i] + " 缩小50%解码", payload.equals(decode(half, 450)));
            int[] small = QrRender.renderPixels(m, 360, fg, bg);
            check(names[i] + " 小尺寸360解码", payload.equals(decode(small, 360)));
            int[] blurred = blur(downscale(px, 900, 450), 450);
            check(names[i] + " 450+模糊解码", payload.equals(decode(blurred, 450)));
            int[] noisy = noise(downscale(px, 900, 450), 18, 7);
            check(names[i] + " 450+噪声解码", payload.equals(decode(noisy, 450)));
        }

        // 短载荷（少 IP 候选时）与超长载荷（多候选 IPv6）
        String shortPayload = "KEYOSYNC1." + payload.substring(10, 130);
        BitMatrix sm = QrRender.encode(shortPayload);
        int[] spx = QrRender.renderPixels(sm, 720, 0xFF5C2434, 0xFFF6E3EA);
        check("短载荷720解码 modules=" + sm.getWidth(),
                shortPayload.equals(decode(spx, 720)));
        String longPayload = payload + payload.substring(10, 90);
        BitMatrix lm = QrRender.encode(longPayload);
        int[] lpx = QrRender.renderPixels(lm, 900, 0xFF5C2434, 0xFFF6E3EA);
        check("长载荷900解码 modules=" + lm.getWidth(),
                longPayload.equals(decode(lpx, 900)));
        int[] lhalf = downscale(lpx, 900, 450);
        check("长载荷450解码", longPayload.equals(decode(lhalf, 450)));

        System.out.println("TOTAL passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
