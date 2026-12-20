package com.jamie.passvault;

/** 图标有效色派生解锁页整套配色（纯 Java，可桌面测）。
 *  单一来源：桌面图标实际色档色 → 色相跟随，深浅档按对比度自动调整，
 *  主按钮白字、标志与底色、次级文字都保证可读。 */
public final class IconPalette {
    public static final class Palette {
        public int bg, card2, surface, soft, ink, sub;
        public int accent, accentText, mark, outline;
    }

    private IconPalette() {}

    public static Palette lockPalette(int iconColor, boolean dark) {
        float[] hsv = rgbToHsv(iconColor);
        float h = hsv[0], s = hsv[1];
        Palette p = new Palette();
        if (!dark) {
            p.bg = hsv(h, Math.min(s, 0.05f), 0.985f);
            p.card2 = hsv(h, 0.07f, 0.95f);
            p.surface = 0xFFFFFFFF;
            p.soft = hsv(h, 0.22f, 0.91f);
            p.ink = ensure(hsv(h, 0.20f, 0.14f),
                    new int[]{p.bg, p.surface}, 7.0, true);
            p.sub = ensure(hsv(h, 0.12f, 0.38f),
                    new int[]{p.bg, p.surface, p.card2}, 4.5, true);
            p.accent = ensure(iconColor, new int[]{0xFFFFFFFF}, 4.6, true);
            p.accentText = ensure(iconColor,
                    new int[]{p.card2, p.surface}, 4.5, true);
            p.mark = ensure(iconColor, new int[]{p.soft}, 4.5, true);
            p.outline = hsv(h, 0.12f, 0.70f);
        } else {
            p.bg = hsv(h, 0.18f, 0.10f);
            p.card2 = hsv(h, 0.15f, 0.20f);
            p.surface = hsv(h, 0.13f, 0.23f);
            p.soft = hsv(h, 0.38f, 0.30f);
            p.ink = ensure(hsv(h, 0.08f, 0.94f),
                    new int[]{p.bg, p.surface}, 7.0, false);
            p.sub = ensure(hsv(h, 0.10f, 0.70f),
                    new int[]{p.bg, p.surface, p.card2}, 4.5, false);
            // 深色下主按钮仍是饱和深色块 + 白字，与图标同色相
            p.accent = ensure(iconColor, new int[]{0xFFFFFFFF}, 4.6, true);
            p.accentText = ensure(hsv(h, clamp(s, 0.45f, 0.70f), 0.80f),
                    new int[]{p.card2, p.surface}, 4.5, false);
            p.mark = ensure(hsv(h, clamp(s, 0.40f, 0.65f), 0.88f),
                    new int[]{p.soft}, 4.5, false);
            p.outline = hsv(h, 0.14f, 0.40f);
        }
        return p;
    }

    /** 主按钮色（白字达标版图标色），指纹框 overlay 与解锁按钮共用。 */
    public static int buttonColor(int iconColor) {
        return ensure(iconColor, new int[]{0xFFFFFFFF}, 4.6, true);
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** 按方向调明度直到对所有底色对比度达标（步进 0.92/1.08，最多 60 步）。 */
    static int ensure(int color, int[] backgrounds, double min, boolean darken) {
        int c = color;
        for (int i = 0; i < 80; i++) {
            boolean ok = true;
            for (int bg : backgrounds) if (contrast(c, bg) < min) { ok = false; break; }
            if (ok) return c;
            float[] hsv = rgbToHsv(c);
            if (darken) {
                float v = hsv[2] * 0.92f;
                if (v < 0.02f) return hsv(hsv[0], hsv[1], 0.02f);
                c = hsv(hsv[0], hsv[1], v);
            } else {
                // 提亮同时降饱和：纯蓝/紫明度拉满亮度仍低，必须往粉彩走才达标
                float v = hsv[2] + (1f - hsv[2]) * 0.12f;
                c = hsv(hsv[0], hsv[1] * 0.93f, Math.min(v, 0.995f));
            }
        }
        return c;
    }

    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        double hi = Math.max(la, lb), lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    static double luminance(int c) {
        return 0.2126 * lin((c >> 16) & 0xFF)
                + 0.7152 * lin((c >> 8) & 0xFF)
                + 0.0722 * lin(c & 0xFF);
    }

    static double lin(int v) {
        double x = v / 255.0;
        return x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
    }

    static int hsv(float h, float s, float v) {
        h = ((h % 360f) + 360f) % 360f;
        s = clamp(s, 0f, 1f); v = clamp(v, 0f, 1f);
        float c = v * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = v - c;
        float r, g, b;
        if (h < 60) { r = c; g = x; b = 0; }
        else if (h < 120) { r = x; g = c; b = 0; }
        else if (h < 180) { r = 0; g = c; b = x; }
        else if (h < 240) { r = 0; g = x; b = c; }
        else if (h < 300) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        return 0xFF000000
                | (Math.round((r + m) * 255f) << 16)
                | (Math.round((g + m) * 255f) << 8)
                | Math.round((b + m) * 255f);
    }

    static float[] rgbToHsv(int color) {
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float d = max - min;
        float h;
        if (d == 0) h = 0;
        else if (max == r) h = 60f * (((g - b) / d) % 6f);
        else if (max == g) h = 60f * ((b - r) / d + 2f);
        else h = 60f * ((r - g) / d + 4f);
        if (h < 0) h += 360f;
        float s = max == 0 ? 0 : d / max;
        return new float[]{h, s, max};
    }
}
