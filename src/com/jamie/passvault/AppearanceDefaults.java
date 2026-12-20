package com.jamie.passvault;

/** 首次外观默认落定口径（纯逻辑，桌面 harness 可测）。
 *
 *  只认「全新安装」：无保险箱，且 icon_mode / dynamic_color /
 *  seed_color 三个外观键全缺失，才落动态跟随默认。
 *  已有保险箱（老用户）哪怕三键全缺失也不写——他可能一直用
 *  旧默认青绿，覆盖安装不擅自换色；任一键已存在（已选色）
 *  同样不写，已存选择一律尊重。 */
final class AppearanceDefaults {
    private AppearanceDefaults() {}

    static boolean shouldSeedDynamicDefaults(boolean vaultExists,
            boolean hasIconMode, boolean hasDynamicColor,
            boolean hasSeedColor) {
        return !vaultExists && !hasIconMode && !hasDynamicColor
                && !hasSeedColor;
    }
}
