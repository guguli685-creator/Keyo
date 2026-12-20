package com.jamie.passvault;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 离线同步页：一台显示配对码，另一台扫码；两台核对 6 位确认码后
 * 本地直连加密合并。不经服务器；个人资料、设置、外观、主密码、
 * 指纹不跨机同步。页面退出/锁定/取消都干净中止，不半写。
 */
final class SyncPage {
    private final MainActivity a;
    private SyncEngine engine;
    private Thread thread;
    private volatile boolean active;
    private CountDownLatch confirmLatch;
    private volatile boolean confirmDecision;

    /** 界面状态机：任一时刻元素与状态一致，不残留上一轮状态。 */
    private enum UiState {
        IDLE, HOST_WAITING, CONNECTING, CONFIRM, SYNCING,
        DONE, FAILED, CANCELLED
    }
    private UiState uiState = UiState.IDLE;

    private TextView status;
    private TextView result;
    private TextView countdown;
    private TextView codeView;
    private QrView qrView;
    private View qrCard;
    private View confirmCard;
    private TextView showBtn;
    private TextView scanBtn;
    private TextView cancelBtn;
    private long qrExpiresAt;
    private Runnable countdownTick;

    SyncPage(MainActivity activity) { this.a = activity; }

    void show() {
        a.overlayBackAction = () -> { cancelForExit(); a.showMain(); };
        LinearLayout c = a.col();
        c.setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(20));
        LinearLayout header = a.overlayHeader(a.t("离线同步"));
        // 返回先取消同步再回主页，不留后台连接
        header.getChildAt(0).setOnClickListener(v -> {
            cancelForExit();
            a.showMain();
        });
        c.addView(header);
        TextView intro = a.tv(a.t(
                "两台手机连同一 Wi-Fi，扫码配对，本地直连同步，不经服务器。"
                        + "个人资料和设置不同步。"),
                14, MainActivity.SUB, false);
        intro.setLineSpacing(0, 1.25f);
        c.addView(intro, a.lpM(-1, -2, 4, 0, 4, 18));

        showBtn = a.pillButton(a.t("显示配对码"),
                MainActivity.ACCENT, MainActivity.WHITE);
        showBtn.setOnClickListener(v -> startHost());
        c.addView(showBtn, a.lpM(-1, a.dp(56), 0, 0, 0, 12));
        scanBtn = a.pillButton(a.t("扫码连接"),
                MainActivity.ACCENT_SOFT, MainActivity.ACCENT_DARK);
        scanBtn.setOnClickListener(v -> {
            if (!active) a.startScan(null, "sync");
        });
        c.addView(scanBtn, a.lpM(-1, a.dp(56), 0, 0, 0, 18));

        // 配对码卡：整张卡就是码的底，静区与卡面同色，无白色方底
        qrCard = cardBox();
        LinearLayout qrCol = (LinearLayout) qrCard;
        qrView = new QrView(a);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        qrLp.gravity = Gravity.CENTER_HORIZONTAL;
        qrCol.addView(qrView, qrLp);
        countdown = a.tv("", 13, MainActivity.SUB, false);
        countdown.setGravity(Gravity.CENTER);
        qrCol.addView(countdown, a.lpM(-1, -2, 0, 12, 0, 2));
        applyQrColors();
        qrCard.setVisibility(View.GONE);
        c.addView(qrCard, a.lpM(-1, -2, 0, 0, 0, 14));

        confirmCard = cardBox();
        LinearLayout confirmCol = (LinearLayout) confirmCard;
        TextView confirmTitle = a.tv(a.t("核对确认码"), 15,
                MainActivity.INK, true);
        confirmTitle.setGravity(Gravity.CENTER);
        confirmCol.addView(confirmTitle);
        codeView = a.tv("", 40, MainActivity.ACCENT_DARK, true);
        codeView.setGravity(Gravity.CENTER);
        codeView.setLetterSpacing(0.18f);
        confirmCol.addView(codeView, a.lpM(-1, -2, 0, 6, 0, 2));
        TextView confirmHint = a.tv(a.t("两台显示一致再确认"), 13,
                MainActivity.SUB, false);
        confirmHint.setGravity(Gravity.CENTER);
        confirmCol.addView(confirmHint, a.lpM(-1, -2, 0, 0, 0, 14));
        TextView confirmBtn = a.pillButton(a.t("确认同步"),
                MainActivity.ACCENT, MainActivity.WHITE);
        confirmBtn.setOnClickListener(v -> decideConfirm(true));
        confirmCol.addView(confirmBtn, a.lp(-1, a.dp(54)));
        confirmCard.setVisibility(View.GONE);
        c.addView(confirmCard, a.lpM(-1, -2, 0, 0, 0, 14));

        status = a.tv("", 15, MainActivity.INK, false);
        status.setGravity(Gravity.CENTER);
        status.setLineSpacing(0, 1.25f);
        c.addView(status, a.lpM(-1, -2, 8, 2, 8, 8));
        result = a.tv("", 14, MainActivity.SUB, false);
        result.setGravity(Gravity.CENTER);
        result.setLineSpacing(0, 1.3f);
        c.addView(result, a.lpM(-1, -2, 8, 0, 8, 16));

        cancelBtn = a.pillButton(a.t("取消"),
                MainActivity.CARD2, MainActivity.INK);
        cancelBtn.setVisibility(View.GONE);
        cancelBtn.setOnClickListener(v -> cancelByUser());
        c.addView(cancelBtn, a.lp(-1, a.dp(54)));

        a.overlay(c);
    }

    private LinearLayout cardBox() {
        LinearLayout box = a.col();
        box.setBackground(a.round(MainActivity.CARD, 24));
        box.setPadding(a.dp(18), a.dp(18), a.dp(18), a.dp(18));
        return box;
    }

    /** 扫码页返回的配对码文本。 */
    void onScanResult(String text) {
        if (text == null || !text.startsWith(SyncCrypto.QR_PREFIX)) {
            setStatus(a.t("不是 Keyo 配对码"));
            return;
        }
        startGuest(text.trim());
    }

    private void startHost() {
        if (active) return;
        begin();
        setStatus(a.t("准备中…"));
        engine = new SyncEngine(listener(), localData());
        final SyncEngine e = engine;
        thread = new Thread(e::runHost, "keyo-sync-host");
        thread.setDaemon(true);
        thread.start();
    }

    private void startGuest(String qr) {
        if (active) return;
        begin();
        setStatus(a.t("连接中…"));
        engine = new SyncEngine(listener(), localData());
        final SyncEngine e = engine;
        thread = new Thread(() -> e.runGuest(qr), "keyo-sync-guest");
        thread.setDaemon(true);
        thread.start();
    }

    private void begin() {
        result.setText("");
        status.setText("");
        transition(UiState.CONNECTING);
    }

    private boolean isTerminal() {
        return uiState == UiState.IDLE || uiState == UiState.DONE
                || uiState == UiState.FAILED
                || uiState == UiState.CANCELLED;
    }

    /** 状态机收口：所有可见性只在这里决定。 */
    private void transition(UiState s) {
        uiState = s;
        active = !isTerminal();
        if (isTerminal()) stopCountdown();
        boolean idleLike = isTerminal();
        showBtn.setVisibility(idleLike ? View.VISIBLE : View.GONE);
        scanBtn.setVisibility(idleLike ? View.VISIBLE : View.GONE);
        showBtn.setEnabled(idleLike);
        scanBtn.setEnabled(idleLike);
        qrCard.setVisibility(s == UiState.HOST_WAITING
                ? View.VISIBLE : View.GONE);
        confirmCard.setVisibility(s == UiState.CONFIRM
                ? View.VISIBLE : View.GONE);
        cancelBtn.setVisibility(idleLike ? View.GONE : View.VISIBLE);
    }

    private void setStatus(String s) {
        a.handler.post(() -> { if (status != null) status.setText(s); });
    }

    private void decideConfirm(boolean ok) {
        confirmDecision = ok;
        CountDownLatch latch = confirmLatch;
        if (latch != null) latch.countDown();
        if (ok) {
            transition(UiState.SYNCING);
            setStatus(a.t("同步中…"));
        } else {
            transition(UiState.CANCELLED);
            setStatus(a.t("已取消"));
        }
    }

    private void cancelByUser() {
        if (uiState == UiState.CONFIRM && confirmLatch != null) {
            // 先回对方「未确认」，对方收到明确取消而不是断连
            decideConfirm(false);
            return;
        }
        // 先收界面（配对码立即隐藏、倒计时停），再关连接
        transition(UiState.CANCELLED);
        setStatus(a.t("已取消"));
        if (engine != null) engine.cancel();
    }

    /** 页面退出/锁定/销毁：确认等待先释放，再关连接。 */
    void cancelForExit() {
        stopCountdown();
        uiState = UiState.IDLE;
        if (confirmLatch != null) {
            confirmDecision = false;
            confirmLatch.countDown();
        }
        if (engine != null) engine.cancel();
        active = false;
    }

    private SyncEngine.Listener listener() {
        return new SyncEngine.Listener() {
            @Override public void onQrReady(String payload, long expiresAt) {
                qrExpiresAt = expiresAt;
                a.handler.post(() -> {
                    if (isTerminal()) return; // 已取消不复活配对码
                    applyQrColors();
                    qrView.setPayload(payload);
                    transition(UiState.HOST_WAITING);
                    status.setText("");
                    startCountdown();
                });
            }

            @Override public void onState(String state) {
                a.handler.post(() -> {
                    if (isTerminal()) return;
                    if (SyncEngine.STATE_CONNECTING.equals(state)) {
                        transition(UiState.CONNECTING);
                        setStatus(a.t("连接中…"));
                    } else if (SyncEngine.STATE_SYNCING.equals(state)) {
                        transition(UiState.SYNCING);
                        setStatus(a.t("同步中…"));
                    }
                    // WAITING 由 onQrReady 驱动，不在这里切
                });
            }

            @Override public boolean awaitConfirm(String code) {
                confirmDecision = false;
                confirmLatch = new CountDownLatch(1);
                a.handler.post(() -> {
                    if (isTerminal()) return;
                    codeView.setText(code);
                    transition(UiState.CONFIRM);
                    status.setText("");
                });
                try {
                    boolean inTime = confirmLatch.await(60, TimeUnit.SECONDS);
                    return inTime && confirmDecision;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                } finally {
                    confirmLatch = null;
                }
            }

            @Override public void onComplete(SyncCore.MergeResult r) {
                a.handler.post(() -> {
                    transition(UiState.DONE);
                    setStatus(a.t("同步完成"));
                    result.setText(a.t("新增 ") + r.added
                            + a.t(" · 更新 ") + r.updated
                            + a.t(" · 删除 ") + r.deleted
                            + a.t(" · 冲突 ") + r.conflicts);
                });
            }

            @Override public void onError(String code, String detail) {
                a.handler.post(() -> {
                    boolean cancelled = SyncEngine.ERR_CANCELLED.equals(code)
                            || SyncEngine.ERR_PEER_CANCEL.equals(code);
                    transition(cancelled ? UiState.CANCELLED
                            : UiState.FAILED);
                    setStatus(errorText(code));
                    result.setText("");
                });
            }
        };
    }

    private String errorText(String code) {
        if (SyncEngine.ERR_EXPIRED.equals(code))
            return a.t("配对码已过期，重新生成");
        if (SyncEngine.ERR_BAD_QR.equals(code))
            return a.t("不是 Keyo 配对码");
        if (SyncEngine.ERR_NOT_PRIVATE.equals(code)
                || SyncEngine.ERR_CONNECT.equals(code))
            return a.t("不在同一 Wi-Fi 或连接失败");
        if (SyncEngine.ERR_PEER_CANCEL.equals(code))
            return a.t("对方已取消");
        if (SyncEngine.ERR_CANCELLED.equals(code))
            return a.t("已取消");
        if (SyncEngine.ERR_TIMEOUT.equals(code))
            return a.t("连接超时，检查同一 Wi-Fi 后重试");
        if (SyncEngine.ERR_TOO_LARGE.equals(code))
            return a.t("数据太大，无法同步");
        if (SyncEngine.ERR_APPLY.equals(code))
            return a.t("本机保存失败，已恢复原数据");
        return a.t("同步失败，数据未改动");
    }

    private void startCountdown() {
        stopCountdown();
        countdownTick = new Runnable() {
            @Override public void run() {
                if (uiState != UiState.HOST_WAITING) return;
                long left = (qrExpiresAt - System.currentTimeMillis()) / 1000;
                if (left <= 0) {
                    countdown.setText(a.t("配对码已过期，重新生成"));
                    return;
                }
                countdown.setText(a.t("等待扫码") + " · "
                        + a.t("配对码有效期 ") + left + a.t(" 秒"));
                a.handler.postDelayed(this, 500);
            }
        };
        a.handler.post(countdownTick);
    }

    private void stopCountdown() {
        if (countdownTick != null) {
            a.handler.removeCallbacks(countdownTick);
            countdownTick = null;
        }
    }

    /**
     * 配对码配色：浅底深码永远成立。浅色用柔色卡面+主题深色模块；
     * 深色模式换浅色卡面配深色模块，绝不反白。对比度不足自动加深模块。
     */
    private void applyQrColors() {
        int bg, fg;
        if (a.isDarkTheme()) {
            float[] hsv = new float[3];
            Color.colorToHSV(MainActivity.ACCENT, hsv);
            bg = Color.HSVToColor(new float[]{hsv[0], 0.16f, 0.93f});
            fg = Color.HSVToColor(new float[]{hsv[0],
                    Math.max(0.55f, hsv[1]), 0.30f});
        } else {
            bg = MainActivity.ACCENT_SOFT;
            fg = MainActivity.ACCENT_DARK;
        }
        float[] fh = new float[3];
        Color.colorToHSV(fg, fh);
        while (QrRender.contrast(fg, bg) < 7.0 && fh[2] > 0.10f) {
            fh[2] -= 0.04f;
            fg = Color.HSVToColor(fh);
        }
        qrCard.setBackground(a.round(bg, 28));
        qrView.setColors(fg, bg);
        countdown.setTextColor(mix(fg, bg, 0.30f));
    }

    private static int mix(int c1, int c2, float t) {
        int r = Math.round(((c1 >> 16) & 0xFF) * (1 - t)
                + ((c2 >> 16) & 0xFF) * t);
        int g = Math.round(((c1 >> 8) & 0xFF) * (1 - t)
                + ((c2 >> 8) & 0xFF) * t);
        int b = Math.round((c1 & 0xFF) * (1 - t) + (c2 & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** 配对码视图：按实际宽度动态渲染，宽度变化重算模块大小。 */
    private final class QrView extends View {
        private String payload;
        private int fg = Color.BLACK, bg = Color.WHITE;
        private Bitmap bitmap;
        private int renderedSize;

        QrView(Context ctx) { super(ctx); }

        void setColors(int fg, int bg) {
            this.fg = fg;
            this.bg = bg;
            bitmap = null;
            invalidate();
        }

        void setPayload(String payload) {
            this.payload = payload;
            bitmap = null;
            invalidate();
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            int cap = a.dp(340);
            if (w <= 0 || w > cap) w = cap;
            setMeasuredDimension(w, w);
        }

        @Override protected void onSizeChanged(int w, int h,
                                               int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (w != renderedSize) bitmap = null;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int size = Math.min(getWidth(), getHeight());
            if (size <= 0) return;
            if (bitmap == null || renderedSize != size) {
                renderedSize = size;
                bitmap = null;
                if (payload != null) {
                    try {
                        int[] px = QrRender.renderPixels(
                                QrRender.encode(payload), size, fg, bg);
                        bitmap = Bitmap.createBitmap(px, size, size,
                                Bitmap.Config.ARGB_8888);
                    } catch (Exception ignored) {
                    }
                }
            }
            if (bitmap != null) canvas.drawBitmap(bitmap, 0, 0, null);
            else canvas.drawColor(bg);
        }
    }

    // ---------- 本机数据：快照 / 合并落库（备份、失败恢复） ----------

    private SyncEngine.LocalData localData() {
        return new SyncEngine.LocalData() {
            @Override public SyncCore.Snapshot snapshot() {
                synchronized (a.vault) {
                    SyncCore.Snapshot snap = new SyncCore.Snapshot();
                    for (Vault.Item i : a.vault.items) {
                        snap.items.add(SyncCore.cloneItem(i));
                        if (i.avatar != null
                                && SyncCore.isSafeAvatarName(i.avatar)
                                && !snap.avatars.containsKey(i.avatar)) {
                            File f = new File(new File(a.getFilesDir(),
                                    "avatars"), i.avatar);
                            byte[] bytes = readFile(f,
                                    SyncCore.MAX_AVATAR_BYTES);
                            if (bytes != null) snap.avatars.put(i.avatar, bytes);
                        }
                    }
                    for (Vault.Folder f : a.vault.folders)
                        snap.folders.add(SyncCore.cloneFolder(f));
                    snap.exportRecordId = a.vault.exportRecordId;
                    snap.exportRecordSource = a.vault.exportRecordSource;
                    snap.exportRecordRev = a.vault.exportRecordRev;
                    snap.exportRecordUpdatedAt =
                            a.vault.exportRecordUpdatedAt;
                    snap.exportRecordOrigin = a.vault.exportRecordOrigin;
                    return snap;
                }
            }

            @Override public void apply(SyncCore.MergeResult merged,
                                        SyncCore.Snapshot localUsed,
                                        SyncCore.Snapshot remote)
                    throws Exception {
                applyMerge(merged, localUsed, remote);
            }
        };
    }

    private void applyMerge(SyncCore.MergeResult merged,
                            SyncCore.Snapshot localUsed,
                            SyncCore.Snapshot remote) throws Exception {
        synchronized (a.vault) {
            // 同步期间本机若被自动填充等改动，宁可失败重试也不覆盖
            String nowHash = SyncCore.recordsHash(
                    a.vault.items, a.vault.folders)
                    + "|" + a.vault.exportRecordId
                    + "|" + a.vault.exportRecordRev;
            String usedHash = SyncCore.recordsHash(
                    localUsed.items, localUsed.folders)
                    + "|" + localUsed.exportRecordId
                    + "|" + localUsed.exportRecordRev;
            if (!nowHash.equals(usedHash))
                throw new IOException("local changed during sync");
            File vaultFile = new File(a.getFilesDir(), "vault.pv");
            File backup = new File(a.getFilesDir(), "vault-sync-backup.pv");
            copyFile(vaultFile, backup); // 只留最近一份
            List<Vault.Item> oldItems = new ArrayList<>();
            for (Vault.Item i : a.vault.items)
                oldItems.add(SyncCore.cloneItem(i));
            List<Vault.Folder> oldFolders = new ArrayList<>();
            for (Vault.Folder f : a.vault.folders)
                oldFolders.add(SyncCore.cloneFolder(f));
            String oldRecId = a.vault.exportRecordId;
            String oldRecSource = a.vault.exportRecordSource;
            long oldRecRev = a.vault.exportRecordRev;
            long oldRecUpdated = a.vault.exportRecordUpdatedAt;
            String oldRecOrigin = a.vault.exportRecordOrigin;
            try {
                writeMissingAvatars(remote);
                a.vault.items.clear();
                a.vault.items.addAll(merged.items);
                a.vault.folders.clear();
                a.vault.folders.addAll(merged.folders);
                a.vault.exportRecordId = merged.exportRecordId;
                a.vault.exportRecordSource = merged.exportRecordSource;
                a.vault.exportRecordRev = merged.exportRecordRev;
                a.vault.exportRecordUpdatedAt =
                        merged.exportRecordUpdatedAt;
                a.vault.exportRecordOrigin = merged.exportRecordOrigin;
                // 旧版对端选中已有记录：迁移为隐藏凭证再落库
                if (ExportRecord.SOURCE_PICKED
                        .equals(a.vault.exportRecordSource)) {
                    Vault.Item cred = ExportRecord
                            .migratePickedCredential(a.vault.items,
                                    a.vault.exportRecordId);
                    if (cred != null) {
                        a.vault.exportRecordId = cred.id;
                        a.vault.exportRecordSource =
                                ExportRecord.SOURCE_RANDOM;
                        a.vault.exportRecordRev++;
                        a.vault.exportRecordUpdatedAt =
                                System.currentTimeMillis();
                        a.vault.exportRecordOrigin =
                                Session.deviceId(a);
                    } else {
                        a.vault.exportRecordId = "";
                        a.vault.exportRecordSource = "";
                    }
                }
                a.vault.save();
            } catch (Exception e) {
                a.vault.items.clear();
                a.vault.items.addAll(oldItems);
                a.vault.folders.clear();
                a.vault.folders.addAll(oldFolders);
                a.vault.exportRecordId = oldRecId;
                a.vault.exportRecordSource = oldRecSource;
                a.vault.exportRecordRev = oldRecRev;
                a.vault.exportRecordUpdatedAt = oldRecUpdated;
                a.vault.exportRecordOrigin = oldRecOrigin;
                try { copyFile(backup, vaultFile); } catch (Exception ignored) {}
                throw e;
            }
        }
        a.handler.post(() -> {
            a.entryAvatarCache.clear();
            a.entryAvatarStamps.clear();
            java.util.Arrays.fill(a.pageCache, null);
        });
    }

    private void writeMissingAvatars(SyncCore.Snapshot remote)
            throws IOException {
        File dir = new File(a.getFilesDir(), "avatars");
        if (!remote.avatars.isEmpty() && !dir.exists()) dir.mkdirs();
        for (java.util.Map.Entry<String, byte[]> e
                : remote.avatars.entrySet()) {
            if (!SyncCore.isSafeAvatarName(e.getKey())) continue;
            if (e.getValue().length > SyncCore.MAX_AVATAR_BYTES) continue;
            File dest = new File(dir, e.getKey());
            if (dest.exists()) continue; // 缺失才写
            File tmp = new File(dir, e.getKey() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(e.getValue());
                out.getFD().sync();
            } finally {
                out.close();
            }
            if (!tmp.renameTo(dest)) {
                tmp.delete();
                throw new IOException("avatar write failed");
            }
        }
    }

    private static byte[] readFile(File f, int maxBytes) {
        if (!f.exists() || f.length() > maxBytes) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[(int) f.length()];
                int off = 0;
                while (off < buf.length) {
                    int n = in.read(buf, off, buf.length - off);
                    if (n < 0) break;
                    off += n;
                }
                if (off != buf.length) return null;
                return buf;
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return null;
        }
    }

    private static void copyFile(File src, File dest) throws IOException {
        File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
        FileInputStream in = new FileInputStream(src);
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.getFD().sync();
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
        if (!tmp.renameTo(dest)) {
            tmp.delete();
            throw new IOException("copy failed");
        }
    }
}
