package com.jamie.passvault;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.util.EnumMap;
import java.util.Map;

/**
 * 配对码渲染：整张卡片作底色，静区与卡面同色，不再嵌白色方底。
 * 普通模块圆角小方块，定位角圆角环+圆心，中心小号猫耳钥匙标志。
 * 纯像素渲染（无 Android 依赖），桌面 harness 用同一份代码实测解码。
 * 纠错等级 Q，标志遮挡后仍可扫；深底浅码绝不使用，永远浅底深码。
 */
final class QrRender {
    static final int QUIET = 4; // 静区模块数

    private QrRender() {}

    static BitMatrix encode(String payload) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.Q);
        hints.put(EncodeHintType.MARGIN, 0); // 静区自己画，与卡面同色
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        return new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE,
                0, 0, hints);
    }

    /**
     * 渲染成 ARGB 像素阵列。fg 深色模块、bg 卡面色（静区同色）。
     * size 为输出边长像素；模块大小随 size 动态缩放。
     */
    static int[] renderPixels(BitMatrix m, int size, int fg, int bg) {
        int n = m.getWidth();
        int total = n + QUIET * 2;
        double cell = (double) size / total;
        int[] px = new int[size * size];
        java.util.Arrays.fill(px, bg);

        // 中心标志光晕半径（模块单位）：克制，不抢码
        double cx = total / 2.0, cy = total / 2.0;
        double haloR = 4.1;

        // 普通模块：圆角小方块，模块间留细缝
        double inset = 0.07, radius = 0.30;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (!m.get(x, y)) continue;
                if (inFinder(x, y, n)) continue;
                double mx = x + QUIET, my = y + QUIET;
                // 光晕区内模块让位给标志（纠错 Q 兜底）
                double dx = mx + 0.5 - cx, dy = my + 0.5 - cy;
                if (dx * dx + dy * dy < haloR * haloR) continue;
                fillRoundRect(px, size, cell,
                        mx + inset, my + inset,
                        mx + 1 - inset, my + 1 - inset, radius, fg, bg);
            }
        }

        // 三个定位角：圆角环 + 圆心方块
        drawFinder(px, size, cell, QUIET, QUIET, fg, bg);
        drawFinder(px, size, cell, QUIET + n - 7, QUIET, fg, bg);
        drawFinder(px, size, cell, QUIET, QUIET + n - 7, fg, bg);

        // 中心猫耳钥匙标志：先铺卡面色光晕圆，再画线条标志
        fillCircle(px, size, cell, cx, cy, haloR, bg, bg);
        drawCatKey(px, size, cell, cx, cy, fg, bg);
        return px;
    }

    private static boolean inFinder(int x, int y, int n) {
        return (x < 7 && y < 7) || (x >= n - 7 && y < 7)
                || (x < 7 && y >= n - 7);
    }

    private static void drawFinder(int[] px, int size, double cell,
                                   double ox, double oy, int fg, int bg) {
        fillRoundRect(px, size, cell, ox, oy, ox + 7, oy + 7, 1.7, fg, bg);
        fillRoundRect(px, size, cell, ox + 1, oy + 1, ox + 6, oy + 6,
                1.25, bg, fg);
        fillRoundRect(px, size, cell, ox + 2, oy + 2, ox + 5, oy + 5,
                0.95, fg, bg);
    }

    /** 猫耳钥匙：圆环钥匙头 + 两只三角耳 + 钥匙杆两齿，线条风。 */
    private static void drawCatKey(int[] px, int size, double cell,
                                   double cx, double cy, int fg, int bg) {
        double ringCy = cy - 1.05, ringR = 1.55, w = 0.46;
        // 钥匙环
        strokeCircle(px, size, cell, cx, ringCy, ringR, w, fg, bg);
        // 猫耳：环顶左右两只三角
        double earTop = ringCy - ringR - 0.85;
        strokeSeg(px, size, cell, cx - 1.25, ringCy - 0.95,
                cx - 1.05, earTop, w, fg, bg);
        strokeSeg(px, size, cell, cx - 1.05, earTop,
                cx - 0.25, ringCy - 1.35, w, fg, bg);
        strokeSeg(px, size, cell, cx + 1.25, ringCy - 0.95,
                cx + 1.05, earTop, w, fg, bg);
        strokeSeg(px, size, cell, cx + 1.05, earTop,
                cx + 0.25, ringCy - 1.35, w, fg, bg);
        // 钥匙杆 + 两齿
        double stemTop = ringCy + ringR - 0.15, stemBot = cy + 3.15;
        strokeSeg(px, size, cell, cx, stemTop, cx, stemBot, w, fg, bg);
        strokeSeg(px, size, cell, cx, cy + 2.15, cx + 1.05, cy + 2.15,
                w, fg, bg);
        strokeSeg(px, size, cell, cx, stemBot, cx + 1.25, stemBot,
                w, fg, bg);
    }

    // ---------- 形状光栅化（4x4 超采样抗锯齿） ----------

    private interface Shape { boolean inside(double u, double v); }

    private static void raster(int[] px, int size, double cell,
                               double x0, double y0, double x1, double y1,
                               int color, Shape shape) {
        int px0 = Math.max(0, (int) Math.floor(x0 * cell));
        int py0 = Math.max(0, (int) Math.floor(y0 * cell));
        int px1 = Math.min(size - 1, (int) Math.ceil(x1 * cell));
        int py1 = Math.min(size - 1, (int) Math.ceil(y1 * cell));
        final int ss = 4;
        for (int y = py0; y <= py1; y++) {
            for (int x = px0; x <= px1; x++) {
                int hit = 0;
                for (int sy = 0; sy < ss; sy++)
                    for (int sx = 0; sx < ss; sx++) {
                        double u = (x + (sx + 0.5) / ss) / cell;
                        double v = (y + (sy + 0.5) / ss) / cell;
                        if (shape.inside(u, v)) hit++;
                    }
                if (hit == 0) continue;
                int idx = y * size + x;
                px[idx] = blend(px[idx], color, hit / (double) (ss * ss));
            }
        }
    }

    private static int blend(int dst, int src, double a) {
        if (a >= 1) return src;
        int r = (int) Math.round(((dst >> 16) & 0xFF) * (1 - a)
                + ((src >> 16) & 0xFF) * a);
        int g = (int) Math.round(((dst >> 8) & 0xFF) * (1 - a)
                + ((src >> 8) & 0xFF) * a);
        int b = (int) Math.round((dst & 0xFF) * (1 - a)
                + (src & 0xFF) * a);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static void fillRoundRect(int[] px, int size, double cell,
                                      double x0, double y0,
                                      double x1, double y1,
                                      double r, int color, int under) {
        raster(px, size, cell, x0, y0, x1, y1, color, (u, v) -> {
            double qx = Math.max(x0 + r - u, u - (x1 - r));
            double qy = Math.max(y0 + r - v, v - (y1 - r));
            if (qx <= 0 && qy <= 0) return true;
            double dx = Math.max(qx, 0), dy = Math.max(qy, 0);
            return dx * dx + dy * dy <= r * r;
        });
    }

    private static void fillCircle(int[] px, int size, double cell,
                                   double cx, double cy, double r,
                                   int color, int under) {
        raster(px, size, cell, cx - r, cy - r, cx + r, cy + r, color,
                (u, v) -> {
                    double dx = u - cx, dy = v - cy;
                    return dx * dx + dy * dy <= r * r;
                });
    }

    private static void strokeCircle(int[] px, int size, double cell,
                                     double cx, double cy, double r,
                                     double w, int color, int under) {
        double ext = r + w;
        raster(px, size, cell, cx - ext, cy - ext, cx + ext, cy + ext,
                color, (u, v) -> {
                    double dx = u - cx, dy = v - cy;
                    return Math.abs(Math.sqrt(dx * dx + dy * dy) - r)
                            <= w / 2;
                });
    }

    private static void strokeSeg(int[] px, int size, double cell,
                                  double x0, double y0, double x1, double y1,
                                  double w, int color, int under) {
        double pad = w;
        raster(px, size, cell,
                Math.min(x0, x1) - pad, Math.min(y0, y1) - pad,
                Math.max(x0, x1) + pad, Math.max(y0, y1) + pad,
                color, (u, v) -> {
                    double dx = x1 - x0, dy = y1 - y0;
                    double len2 = dx * dx + dy * dy;
                    double t = len2 == 0 ? 0
                            : ((u - x0) * dx + (v - y0) * dy) / len2;
                    t = Math.max(0, Math.min(1, t));
                    double ex = x0 + t * dx - u, ey = y0 + t * dy - v;
                    return ex * ex + ey * ey <= (w / 2) * (w / 2);
                });
    }

    /** WCAG 对比度，SyncPage 选色时保证可扫。 */
    static double contrast(int c1, int c2) {
        double l1 = luminance(c1), l2 = luminance(c2);
        double hi = Math.max(l1, l2), lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double luminance(int c) {
        return 0.2126 * lin((c >> 16) & 0xFF)
                + 0.7152 * lin((c >> 8) & 0xFF)
                + 0.0722 * lin(c & 0xFF);
    }

    private static double lin(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92
                : Math.pow((s + 0.055) / 1.055, 2.4);
    }
}
