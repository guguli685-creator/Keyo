package com.jamie.passvault;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.Settings;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 扫码页：Camera2 实时预览 + ZXing 解码，只认 otpauth / otpauth-migration。
 *  相机只用于扫码，不存照片。扫到验证器码以 RESULT_OK 返回文本。 */
public class ScanActivity extends Activity {
    static final int REQ_CAMERA = 31;
    static final int WHITE = 0xFFFFFFFF;

    TextureView texture;
    TextView hint, torchBtn;
    FrameLayout root;
    HandlerThread bgThread;
    Handler bgHandler;
    CameraDevice camera;
    CameraCaptureSession session;
    ImageReader reader;
    Size previewSize;
    String cameraId;
    boolean hasFlash = false, torchOn = false;
    volatile boolean decoding = false, finished = false;
    boolean cardMode = false;
    boolean syncMode = false;
    long lastBadHint = 0;
    final MultiFormatReader zxing = new MultiFormatReader();

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(r));
        return g;
    }

    String t(String zh) { return L10n.t(this, zh); }
    void fontSize(TextView v, float sp) {
        boolean follow = getSharedPreferences("appearance", MODE_PRIVATE)
                .getBoolean("follow_system_font", true);
        v.setTextSize(follow ? android.util.TypedValue.COMPLEX_UNIT_SP
                : android.util.TypedValue.COMPLEX_UNIT_DIP, sp);
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cardMode = "card".equals(getIntent().getStringExtra("mode"));
        syncMode = "sync".equals(getIntent().getStringExtra("mode"));
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        List<BarcodeFormat> fmts = new ArrayList<>();
        fmts.add(BarcodeFormat.QR_CODE);
        if (cardMode) {
            // 卡包扫码同时认常见条码
            fmts.add(BarcodeFormat.CODE_128);
            fmts.add(BarcodeFormat.CODE_39);
            fmts.add(BarcodeFormat.EAN_13);
            fmts.add(BarcodeFormat.UPC_A);
            fmts.add(BarcodeFormat.ITF);
        }
        hints.put(DecodeHintType.POSSIBLE_FORMATS, fmts);
        zxing.setHints(hints);

        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        texture = new TextureView(this);
        root.addView(texture, new FrameLayout.LayoutParams(-1, -1));

        // 取景框
        View frame = new View(this);
        GradientDrawable fd = new GradientDrawable();
        fd.setColor(0x00000000);
        fd.setCornerRadius(dp(28));
        fd.setStroke(dp(3), MainActivity.ACCENT_SOFT);
        frame.setBackground(fd);
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(dp(260), dp(260));
        fp.gravity = Gravity.CENTER;
        root.addView(frame, fp);

        // 顶部：返回 + 标题
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(20), dp(48), dp(20), dp(12));
        TextView back = pill("←", MainActivity.CARD2, MainActivity.INK);
        back.setContentDescription(t("返回"));
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = new TextView(this);
        title.setText(syncMode ? t("扫码连接")
                : cardMode ? t("扫码填充") : t("扫码添加"));
        fontSize(title, 22); title.setTextColor(WHITE);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(dp(16), 0, 0, 0);
        top.addView(title);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2);
        tp.gravity = Gravity.TOP;
        root.addView(top, tp);

        // 底部：提示 + 手电筒
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(32), dp(12), dp(32), dp(56));
        hint = new TextView(this);
        hint.setText(syncMode ? t("把另一台的配对码放进框内")
                : cardMode ? t("把含卡信息的二维码/条码放进框内")
                : t("把验证器二维码放进框内"));
        fontSize(hint, 15); hint.setTextColor(WHITE);
        hint.setGravity(Gravity.CENTER);
        bottom.addView(hint);
        torchBtn = pill(t("手电筒"), MainActivity.CARD2, MainActivity.ACCENT);
        fontSize(torchBtn, 15);
        torchBtn.setOnClickListener(v -> toggleTorch());
        LinearLayout.LayoutParams tbp =
                new LinearLayout.LayoutParams(dp(120), dp(48));
        tbp.setMargins(0, dp(18), 0, 0);
        bottom.addView(torchBtn, tbp);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2);
        bp.gravity = Gravity.BOTTOM;
        root.addView(bottom, bp);

        root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        setContentView(root);

        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) {
                if (hasPermission()) openCamera();
            }
            public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
                transformPreview(w, h);
            }
            public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
            public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });

        if (!hasPermission()) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    TextView pill(String s, int bg, int fg) {
        TextView t = new TextView(this);
        t.setText(s); fontSize(t, 18); t.setTextColor(fg);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(bg, 24));
        return t;
    }

    boolean hasPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req != REQ_CAMERA) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            if (texture.isAvailable()) openCamera();
        } else {
            // 拒绝不卡死：明确提示去设置开启，并给入口
            hint.setText(syncMode
                    ? t("没有相机权限，扫不了码。去系统设置开启相机权限。")
                    : t("没有相机权限，扫不了码。去系统设置开启相机权限，或返回手动添加。"));
            torchBtn.setText(t("去设置"));
            torchBtn.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    Toast.makeText(this, t("打不开系统设置"), Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    @Override protected void onResume() {
        super.onResume();
        bgThread = new HandlerThread("scan");
        bgThread.start();
        bgHandler = new Handler(bgThread.getLooper());
        if (hasPermission() && texture.isAvailable() && camera == null) openCamera();
    }

    @Override protected void onPause() {
        closeCamera();
        if (bgThread != null) { bgThread.quitSafely(); bgThread = null; }
        super.onPause();
    }

    void openCamera() {
        if (camera != null || bgHandler == null) return;
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            String chosen = null;
            CameraCharacteristics chosenChars = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    chosen = id; chosenChars = ch; break;
                }
                if (chosen == null) { chosen = id; chosenChars = ch; }
            }
            if (chosen == null) { hint.setText(t("这台设备没有可用相机")); return; }
            cameraId = chosen;
            Boolean flash = chosenChars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            hasFlash = flash != null && flash;
            if (!hasFlash) torchBtn.setVisibility(View.GONE);
            StreamConfigurationMap map = chosenChars.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
            previewSize = chooseSize(sizes, 1920, 1080);
            Size readerSize = chooseSize(map.getOutputSizes(ImageFormat.YUV_420_888),
                    1280, 720);
            reader = ImageReader.newInstance(readerSize.getWidth(), readerSize.getHeight(),
                    ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(this::onFrame, bgHandler);
            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                public void onOpened(CameraDevice dev) {
                    camera = dev;
                    createSession();
                }
                public void onDisconnected(CameraDevice dev) { dev.close(); camera = null; }
                public void onError(CameraDevice dev, int err) {
                    dev.close(); camera = null;
                    runOnUiThread(() -> hint.setText(t("相机打开失败，返回手动添加")));
                }
            }, bgHandler);
        } catch (Exception e) {
            hint.setText(t("相机打开失败，返回手动添加"));
        }
    }

    Size chooseSize(Size[] sizes, int maxW, int maxH) {
        Size best = sizes[0];
        long bestArea = 0;
        for (Size s : sizes) {
            if (s.getWidth() <= maxW && s.getHeight() <= maxH) {
                long area = (long) s.getWidth() * s.getHeight();
                if (area > bestArea) { bestArea = area; best = s; }
            }
        }
        return best;
    }

    void createSession() {
        try {
            SurfaceTexture st = texture.getSurfaceTexture();
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            Surface previewSurface = new Surface(st);
            List<Surface> surfaces = new ArrayList<>();
            surfaces.add(previewSurface);
            surfaces.add(reader.getSurface());
            camera.createCaptureSession(surfaces,
                    new CameraCaptureSession.StateCallback() {
                        public void onConfigured(CameraCaptureSession s) {
                            session = s;
                            runOnUiThread(() ->
                                    transformPreview(texture.getWidth(), texture.getHeight()));
                            startPreview(previewSurface);
                        }
                        public void onConfigureFailed(CameraCaptureSession s) {
                            runOnUiThread(() -> hint.setText(t("相机预览失败，返回手动添加")));
                        }
                    }, bgHandler);
        } catch (Exception e) {
            runOnUiThread(() -> hint.setText(t("相机预览失败，返回手动添加")));
        }
    }

    void startPreview(Surface previewSurface) {
        try {
            CaptureRequest.Builder b =
                    camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(previewSurface);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            if (torchOn && hasFlash)
                b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH);
            session.setRepeatingRequest(b.build(), null, bgHandler);
            // 保存 builder 供手电筒切换重发
            previewBuilder = b;
            previewSurfaceRef = previewSurface;
        } catch (Exception ignored) {}
    }

    CaptureRequest.Builder previewBuilder;
    Surface previewSurfaceRef;

    void toggleTorch() {
        if (!hasFlash || session == null || previewBuilder == null) {
            if (!hasFlash) Toast.makeText(this, t("这台设备没有闪光灯"), Toast.LENGTH_SHORT).show();
            return;
        }
        torchOn = !torchOn;
        torchBtn.setText(torchOn ? t("关手电筒") : t("手电筒"));
        torchBtn.setBackground(round(torchOn ? MainActivity.ACCENT : MainActivity.CARD2, 24));
        torchBtn.setTextColor(torchOn ? WHITE : MainActivity.ACCENT);
        try {
            previewBuilder.set(CaptureRequest.FLASH_MODE,
                    torchOn ? CaptureRequest.FLASH_MODE_TORCH
                            : CaptureRequest.FLASH_MODE_OFF);
            session.setRepeatingRequest(previewBuilder.build(), null, bgHandler);
        } catch (Exception ignored) {}
    }

    /** 预览中心裁切填满屏幕，不拉伸。 */
    void transformPreview(int viewW, int viewH) {
        if (previewSize == null || viewW == 0 || viewH == 0) return;
        Matrix m = new Matrix();
        RectF viewRect = new RectF(0, 0, viewW, viewH);
        // 竖屏时预览缓冲是横的，宽高互换算比例
        float pw = previewSize.getHeight(), ph = previewSize.getWidth();
        RectF bufferRect = new RectF(0, 0, pw, ph);
        float cx = viewRect.centerX(), cy = viewRect.centerY();
        bufferRect.offset(cx - bufferRect.centerX(), cy - bufferRect.centerY());
        m.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);
        float scale = Math.max((float) viewH / ph, (float) viewW / pw);
        m.postScale(scale, scale, cx, cy);
        texture.setTransform(m);
    }

    void onFrame(ImageReader r) {
        Image image = null;
        try {
            image = r.acquireLatestImage();
            if (image == null || decoding || finished) return;
            decoding = true;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            int w = image.getWidth(), h = image.getHeight();
            int rowStride = plane.getRowStride();
            byte[] data = new byte[w * h];
            if (rowStride == w) {
                buf.get(data, 0, Math.min(data.length, buf.remaining()));
            } else {
                byte[] row = new byte[rowStride];
                for (int y = 0; y < h; y++) {
                    int len = Math.min(rowStride, buf.remaining());
                    if (len <= 0) break;
                    buf.get(row, 0, len);
                    System.arraycopy(row, 0, data, y * w, Math.min(w, len));
                }
            }
            PlanarYUVLuminanceSource source =
                    new PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false);
            Result result = null;
            try {
                result = zxing.decodeWithState(
                        new BinaryBitmap(new HybridBinarizer(source)));
            } catch (Exception ignored) {
            } finally {
                zxing.reset();
            }
            if (result != null) onDecoded(result.getText());
        } catch (Exception ignored) {
        } finally {
            if (image != null) image.close();
            decoding = false;
        }
    }

    void onDecoded(String text) {
        if (text == null) return;
        String t = text.trim();
        String low = t.toLowerCase();
        boolean accept = syncMode ? t.startsWith(SyncCrypto.QR_PREFIX)
                : cardMode ? looksLikeCard(t)
                : low.startsWith("otpauth://") || low.startsWith("otpauth-migration://");
        if (accept) {
            finished = true;
            Intent data = new Intent();
            data.putExtra("qr_text", t);
            setResult(RESULT_OK, data);
            runOnUiThread(this::finish);
        } else {
            long now = System.currentTimeMillis();
            if (now - lastBadHint > 2000) {
                lastBadHint = now;
                runOnUiThread(() -> hint.setText(syncMode
                        ? t("不是 Keyo 配对码，继续扫")
                        : cardMode ? t("不是卡信息二维码/条码，继续扫")
                        : t("不是验证器二维码，继续扫")));
            }
        }
    }

    /** 卡包模式只认像卡信息的内容：12–19 位卡号串或带卡字段标签的文本。 */
    static boolean looksLikeCard(String t) {
        String digits = t.replaceAll("[^0-9]", "");
        // 纯卡号/条码数字串
        if (t.replaceAll("[\\s-]", "").matches("[0-9]{12,19}")) return true;
        String low = t.toLowerCase();
        boolean labeled = low.contains("卡号") || low.contains("card")
                || low.contains("有效期") || low.contains("expiry")
                || low.contains("持卡人") || low.contains("cvv");
        return labeled && digits.length() >= 12;
    }

    void closeCamera() {
        try { if (session != null) { session.close(); session = null; } }
        catch (Exception ignored) {}
        try { if (camera != null) { camera.close(); camera = null; } }
        catch (Exception ignored) {}
        try { if (reader != null) { reader.close(); reader = null; } }
        catch (Exception ignored) {}
        previewBuilder = null;
        torchOn = false;
    }
}
