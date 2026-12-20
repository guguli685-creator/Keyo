package com.jamie.passvault;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.ContextThemeWrapper;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** 指纹解锁：Keystore 生物识别绑定 AES 密钥加密主密码。
 *  仅在 API 28+ 时被 MainActivity 调用（框架 BiometricPrompt），低版本不加载本类。
 *  指纹只是本机便利；保险箱仍是主密码整库加密，换机/清数据指纹失效、主密码照常。 */
public class Bio {
    static final String ALIAS = "passvault_bio_key";

    public interface Callback {
        void onSuccess(String master);
        void onError(String msg, boolean cancelled);
    }

    public interface EnrollCallback {
        void onSuccess(String ivB64, String ctB64);
        void onError(String msg, boolean cancelled);
    }

    private static SecretKey getKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return (SecretKey) ks.getKey(ALIAS, null);
    }

    public static boolean hasKey() {
        try { return getKey() != null; } catch (Exception e) { return false; }
    }

    public static void deleteKey() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS);
        } catch (Exception ignored) {}
    }

    private static void generateKey() throws Exception {
        deleteKey();
        KeyGenerator kg = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                // 指纹录入变更（新增/删除指纹）后密钥自动失效，防他人指纹解锁
                .setInvalidatedByBiometricEnrollment(true)
                .build());
        kg.generateKey();
    }

    /** 指纹框主题：按图标色档 overlay 包装上下文，系统框强调色尽量跟图标走；
     *  只包 Builder 用的上下文，不污染主界面主题。 */
    private static Context themed(Context ctx, int themeResId) {
        return themeResId != 0 ? new ContextThemeWrapper(ctx, themeResId) : ctx;
    }

    /** 指纹框 logo 无害尝试：反射 setLogoBitmap 传当前色档图标。
     *  该 API 需 SET_BIOMETRIC_DIALOG_ADVANCED 特权权限（系统应用专用），
     *  本应用不声明该权限；HyperOS 若接受则框内图标精确跟色档，
     *  若拒绝/忽略则回落 application 图标（已改走系统动态色）。
     *  authenticate 同步抛错时由 authenticateWithRetry 去 logo 重试，
     *  绝不因 logo 尝试让指纹用不了。 */
    private static BiometricPrompt.Builder withLogo(
            BiometricPrompt.Builder b, Bitmap logo, boolean tryLogo) {
        if (tryLogo && logo != null) {
            try {
                b.getClass().getMethod("setLogoBitmap", Bitmap.class)
                        .invoke(b, logo);
            } catch (Throwable ignored) { }
        }
        return b;
    }

    private interface PromptFactory {
        BiometricPrompt build(boolean withLogo);
    }

    private static void authenticateWithRetry(PromptFactory factory,
            Cipher cipher, Context themed,
            BiometricPrompt.AuthenticationCallback cb) {
        try {
            factory.build(true).authenticate(
                    new BiometricPrompt.CryptoObject(cipher),
                    new CancellationSignal(), themed.getMainExecutor(), cb);
        } catch (Throwable logoRejected) {
            // 带 logo 被系统同步拒绝：去 logo 原样重试一次
            factory.build(false).authenticate(
                    new BiometricPrompt.CryptoObject(cipher),
                    new CancellationSignal(), themed.getMainExecutor(), cb);
        }
    }

    /** 开启/更新指纹：生成新密钥，弹指纹框，成功后加密主密码返回 iv/ct。 */
    public static void enroll(Context ctx, String master, int themeResId,
                              Bitmap logo, EnrollCallback ecb) {
        try {
            generateKey();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getKey());
            Context themed = themed(ctx, themeResId);
            authenticateWithRetry(withLogo -> withLogo(
                    new BiometricPrompt.Builder(themed)
                    .setTitle(L10n.t(ctx, "开启指纹解锁"))
                    .setSubtitle(L10n.t(ctx, "验证指纹后开启"))
                    .setNegativeButton(L10n.t(ctx, "取消"), themed.getMainExecutor(),
                            (dialog, which) -> ecb.onError(L10n.t(ctx, "已取消"), true)),
                    logo, withLogo).build(),
                    cipher, themed,
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(
                                BiometricPrompt.AuthenticationResult result) {
                            try {
                                Cipher c = result.getCryptoObject().getCipher();
                                byte[] iv = c.getIV();
                                byte[] ct = c.doFinal(master.getBytes(
                                        StandardCharsets.UTF_8));
                                ecb.onSuccess(
                                        Base64.encodeToString(iv, Base64.NO_WRAP),
                                        Base64.encodeToString(ct, Base64.NO_WRAP));
                            } catch (Exception e) {
                                ecb.onError(L10n.t(ctx, "指纹开启失败"), false);
                            }
                        }
                        @Override public void onAuthenticationError(
                                int code, CharSequence msg) {
                            boolean cancelled =
                                    code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                    || code == 13 /* NEGATIVE_BUTTON */
                                    || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED;
                            ecb.onError(msg == null ? L10n.t(ctx, "指纹验证失败") : msg.toString(),
                                    cancelled);
                        }
                    });
        } catch (Exception e) {
            deleteKey();
            ecb.onError(L10n.t(ctx, "指纹开启失败：") + e.getMessage(), false);
        }
    }

    /** 指纹解锁：弹框验证，成功解密出主密码。密钥失效抛给调用方处理。 */
    public static void unlock(Context ctx, String ivB64, String ctB64,
                              int themeResId, Bitmap logo, Callback cb) {
        final Cipher cipher;
        try {
            SecretKey key = getKey();
            if (key == null) { cb.onError(L10n.t(ctx, "指纹已失效"), false); return; }
            cipher = Cipher.getInstance("AES/GCM/NoPadding");
            byte[] iv = Base64.decode(ivB64, Base64.NO_WRAP);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        } catch (KeyPermanentlyInvalidatedException e) {
            cb.onError(L10n.t(ctx, "指纹已失效"), false);
            return;
        } catch (Exception e) {
            cb.onError(L10n.t(ctx, "指纹解锁失败"), false);
            return;
        }
        final byte[] ct = Base64.decode(ctB64, Base64.NO_WRAP);
        Context themed = themed(ctx, themeResId);
        authenticateWithRetry(withLogo -> withLogo(
                new BiometricPrompt.Builder(themed)
                .setTitle(L10n.t(ctx, "指纹解锁"))
                .setSubtitle(L10n.t(ctx, "验证指纹解锁 Keyo"))
                .setNegativeButton(L10n.t(ctx, "取消"), themed.getMainExecutor(),
                        (dialog, which) -> cb.onError(L10n.t(ctx, "已取消"), true)),
                logo, withLogo).build(),
                cipher, themed,
                new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(
                            BiometricPrompt.AuthenticationResult result) {
                        try {
                            Cipher c = result.getCryptoObject().getCipher();
                            byte[] plain = c.doFinal(ct);
                            cb.onSuccess(new String(plain, StandardCharsets.UTF_8));
                        } catch (Exception e) {
                            cb.onError(L10n.t(ctx, "指纹已失效"), false);
                        }
                    }
                    @Override public void onAuthenticationError(int code, CharSequence msg) {
                        boolean cancelled =
                                code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                || code == 13 /* NEGATIVE_BUTTON */
                                || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED;
                        cb.onError(msg == null ? L10n.t(ctx, "指纹验证失败") : msg.toString(), cancelled);
                    }
                });
    }
}
