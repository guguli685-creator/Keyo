package com.jamie.passvault;

import android.app.PendingIntent;
import android.app.slice.Slice;
import android.app.slice.SliceSpec;
import android.content.Context;
import android.content.Intent;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.service.credentials.Action;
import android.service.credentials.BeginGetCredentialOption;
import android.service.credentials.BeginGetCredentialResponse;
import android.service.credentials.CallingAppInfo;
import android.service.credentials.CreateEntry;
import android.service.credentials.CredentialEntry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Android 14+ 通行密钥提供方共用逻辑：Slice 编码、调用方校验。
 *  Slice spec/hint 必须与 AndroidX credentials 编码一致，
 *  否则系统选择器会静默丢弃条目。 */
final class PasskeyProviderSupport {
    private PasskeyProviderSupport() {}

    static final String EXTRA_MODE = "keyo_passkey_mode";
    static final String EXTRA_CREDENTIAL_ID = "keyo_passkey_credential_id";
    static final String EXTRA_OPTION_ID = "keyo_passkey_option_id";
    static final String EXTRA_CALLING_PACKAGE = "keyo_passkey_package";
    static final String EXTRA_CALLING_FINGERPRINTS = "keyo_passkey_fingerprints";
    static final String EXTRA_ORIGIN = "keyo_passkey_origin";
    static final String MODE_CREATE = "create";
    static final String MODE_GET = "get";
    static final String MODE_UNLOCK_GET = "unlock_get";

    private static final String CREATE_HINT_ACCOUNT =
            "androidx.credentials.provider.createEntry.SLICE_HINT_USER_PROVIDER_ACCOUNT_NAME";
    private static final String CREATE_HINT_NOTE =
            "androidx.credentials.provider.createEntry.SLICE_HINT_NOTE";
    private static final String CREATE_HINT_ICON =
            "androidx.credentials.provider.createEntry.SLICE_HINT_PROFILE_ICON";
    private static final String CREATE_HINT_PENDING =
            "androidx.credentials.provider.createEntry.SLICE_HINT_PENDING_INTENT";
    private static final String CREATE_HINT_AUTO =
            "androidx.credentials.provider.createEntry.SLICE_HINT_AUTO_SELECT_ALLOWED";
    private static final String ENTRY_HINT_OPTION =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_OPTION_ID";
    private static final String ENTRY_HINT_DEDUPE =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_DEDUPLICATION_ID";
    private static final String ENTRY_HINT_DEFAULT_ICON =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_IS_DEFAULT_ICON_PREFERRED";
    private static final String ENTRY_HINT_DOMAIN =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_AFFILIATED_DOMAIN";
    private static final String ENTRY_HINT_TYPE =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_TYPE_DISPLAY_NAME";
    private static final String ENTRY_HINT_USER =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_USER_NAME";
    private static final String ENTRY_HINT_CREDENTIAL_TYPE =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_CREDENTIAL_TYPE_DISPLAY_NAME";
    private static final String ENTRY_HINT_AUTO =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_AUTO_ALLOWED";
    private static final String ENTRY_HINT_ICON =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_PROFILE_ICON";
    private static final String ENTRY_HINT_PENDING =
            "androidx.credentials.provider.credentialEntry.SLICE_HINT_PENDING_INTENT";
    private static final String ACTION_HINT_TITLE =
            "androidx.credentials.provider.action.HINT_ACTION_TITLE";
    private static final String ACTION_HINT_SUBTEXT =
            "androidx.credentials.provider.action.HINT_ACTION_SUBTEXT";
    private static final String ACTION_HINT_PENDING =
            "androidx.credentials.provider.action.SLICE_HINT_PENDING_INTENT";

    private static Set<String> privilegedCache;
    private static final Set<String> DAL_OK = new HashSet<>();

    static Intent actionIntent(Context ctx, String mode,
            CallingAppInfo calling, String credentialId, String optionId) {
        Intent intent = new Intent(ctx, PasskeyActionActivity.class);
        intent.setAction("com.jamie.passvault.PASSKEY_"
                + mode.toUpperCase());
        intent.putExtra(EXTRA_MODE, mode);
        if (credentialId != null)
            intent.putExtra(EXTRA_CREDENTIAL_ID, credentialId);
        if (optionId != null) intent.putExtra(EXTRA_OPTION_ID, optionId);
        if (calling != null) {
            intent.putExtra(EXTRA_CALLING_PACKAGE,
                    calling.getPackageName());
            intent.putExtra(EXTRA_CALLING_FINGERPRINTS,
                    fingerprints(calling.getSigningInfo())
                            .toArray(new String[0]));
            intent.putExtra(EXTRA_ORIGIN, calling.getOrigin());
        }
        return intent;
    }

    private static PendingIntent pending(Context ctx, Intent intent) {
        String identity = intent.getAction() + "|"
                + intent.getStringExtra(EXTRA_CREDENTIAL_ID) + "|"
                + intent.getStringExtra(EXTRA_OPTION_ID) + "|"
                + intent.getStringExtra(EXTRA_CALLING_PACKAGE);
        int requestCode = identity.hashCode();
        return PendingIntent.getActivity(ctx, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_MUTABLE);
    }

    private static Icon icon(Context ctx) {
        // Slice 图标用位图，不依赖自适应图标资源解析；系统选择器
        // 解析不了图标时会整条丢弃条目，表现为点了继续一直加载。
        try {
            Drawable drawable = ctx.getDrawable(R.drawable.ic_keyo_mark);
            if (drawable != null) {
                int size = Math.round(96
                        * ctx.getResources().getDisplayMetrics().density);
                Bitmap bitmap = Bitmap.createBitmap(size, size,
                        Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(bitmap);
                drawable.setBounds(0, 0, size, size);
                drawable.draw(canvas);
                return Icon.createWithBitmap(bitmap);
            }
        } catch (Exception ignored) {}
        return Icon.createWithResource(ctx, R.mipmap.ic_keyo_teal);
    }

    static CreateEntry createEntry(Context ctx, CallingAppInfo calling) {
        Slice.Builder slice = new Slice.Builder(Uri.EMPTY,
                new SliceSpec("CreateEntry", 1));
        slice.addText("Keyo", null, Arrays.asList(CREATE_HINT_ACCOUNT));
        slice.addText(L10n.t(ctx, "保存在 Keyo 加密库"), null,
                Arrays.asList(CREATE_HINT_NOTE));
        slice.addIcon(icon(ctx), null, Arrays.asList(CREATE_HINT_ICON));
        PendingIntent pi = pending(ctx,
                actionIntent(ctx, MODE_CREATE, calling, null, null));
        slice.addAction(pi, new Slice.Builder(slice)
                .addHints(Collections.singletonList(CREATE_HINT_PENDING))
                .build(), null);
        slice.addText("false", null, Arrays.asList(CREATE_HINT_AUTO));
        return new CreateEntry(slice.build());
    }

    static CredentialEntry credentialEntry(Context ctx,
            BeginGetCredentialOption option, Vault.Item item,
            CallingAppInfo calling) {
        String username = item.user == null || item.user.isEmpty()
                ? (item.passkeyDisplayName == null
                        || item.passkeyDisplayName.isEmpty()
                        ? item.passkeyRpId : item.passkeyDisplayName)
                : item.user;
        String subtitle = item.passkeyDisplayName == null
                || item.passkeyDisplayName.isEmpty()
                || item.passkeyDisplayName.equals(username)
                ? item.passkeyRpId : item.passkeyDisplayName;
        Slice.Builder slice = new Slice.Builder(Uri.EMPTY,
                new SliceSpec(option.getType(), 1));
        slice.addText(option.getId(), null, Arrays.asList(ENTRY_HINT_OPTION));
        slice.addText(item.passkeyCredentialId, null,
                Arrays.asList(ENTRY_HINT_DEDUPE));
        slice.addText("false", null, Arrays.asList(ENTRY_HINT_DEFAULT_ICON));
        slice.addText(item.passkeyRpId, null, Arrays.asList(ENTRY_HINT_DOMAIN));
        slice.addText(L10n.t(ctx, "通行密钥"), null,
                Arrays.asList(ENTRY_HINT_TYPE));
        slice.addText(username, null, Arrays.asList(ENTRY_HINT_USER));
        slice.addText(subtitle, null,
                Arrays.asList(ENTRY_HINT_CREDENTIAL_TYPE));
        slice.addText("false", null, Arrays.asList(ENTRY_HINT_AUTO));
        slice.addIcon(icon(ctx), null, Arrays.asList(ENTRY_HINT_ICON));
        PendingIntent pi = pending(ctx, actionIntent(ctx, MODE_GET,
                calling, item.passkeyCredentialId, option.getId()));
        slice.addAction(pi, new Slice.Builder(slice)
                .addHints(Collections.singletonList(ENTRY_HINT_PENDING))
                .build(), null);
        return new CredentialEntry(option, slice.build());
    }

    static Action unlockAction(Context ctx, CallingAppInfo calling) {
        Slice.Builder slice = new Slice.Builder(Uri.EMPTY,
                new SliceSpec("Action", 0));
        slice.addText(L10n.t(ctx, "解锁 Keyo"), null,
                Arrays.asList(ACTION_HINT_TITLE));
        slice.addText(L10n.t(ctx, "查看通行密钥"), null,
                Arrays.asList(ACTION_HINT_SUBTEXT));
        PendingIntent pi = pending(ctx, actionIntent(ctx,
                MODE_UNLOCK_GET, calling, null, null));
        slice.addAction(pi, new Slice.Builder(slice)
                .addHints(Collections.singletonList(ACTION_HINT_PENDING))
                .build(), null);
        return new Action(slice.build());
    }

    static BeginGetCredentialResponse beginGetResponse(Context ctx,
            List<BeginGetCredentialOption> options,
            CallingAppInfo calling) {
        BeginGetCredentialResponse.Builder response =
                new BeginGetCredentialResponse.Builder();
        if (!Session.isUnlocked()) {
            response.addAuthenticationAction(unlockAction(ctx, calling));
            return response.build();
        }
        Vault vault = Session.vault(ctx);
        for (BeginGetCredentialOption option : options) {
            if (!Passkey.isPublicKeyType(option.getType())) continue;
            String requestJson = option.getCandidateQueryData() == null
                    ? "" : option.getCandidateQueryData()
                            .getString(Passkey.KEY_REQUEST_JSON, "");
            JSONObject root;
            try {
                root = Passkey.parseRequest(requestJson);
            } catch (Exception e) {
                continue;
            }
            String rpId = Passkey.rpId(root, false);
            for (Vault.Item item : vault.items) {
                if (item.deleted || !"passkey".equals(item.type)) continue;
                if (item.passkeyPrivateKey == null
                        || item.passkeyPrivateKey.isEmpty()) continue;
                if (!rpId.isEmpty() && !rpId.equals(item.passkeyRpId))
                    continue;
                if (!Passkey.allowsCredential(root,
                        item.passkeyCredentialId)) continue;
                response.addCredentialEntry(
                        credentialEntry(ctx, option, item, calling));
            }
        }
        return response.build();
    }

    static List<String> fingerprints(SigningInfo info) {
        List<String> out = new ArrayList<>();
        if (info == null) return out;
        Signature[] signatures = Build.VERSION.SDK_INT >= 28
                ? info.getSigningCertificateHistory() : null;
        if (signatures == null || signatures.length == 0)
            signatures = info.getApkContentsSigners();
        if (signatures == null) return out;
        for (Signature signature : signatures) {
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256")
                        .digest(signature.toByteArray());
                StringBuilder sb = new StringBuilder();
                for (byte b : digest) {
                    if (sb.length() > 0) sb.append(':');
                    sb.append(String.format("%02X", b & 0xff));
                }
                if (!out.contains(sb.toString())) out.add(sb.toString());
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static synchronized Set<String> privilegedApps(Context ctx) {
        if (privilegedCache != null) return privilegedCache;
        Set<String> out = new HashSet<>();
        try (InputStream in = ctx.getAssets()
                .open("passkey_privileged_apps.json")) {
            String text = new String(readLimited(in, 1024 * 1024),
                    StandardCharsets.UTF_8);
            JSONArray apps = new JSONObject(text).optJSONArray("apps");
            if (apps != null) for (int i = 0; i < apps.length(); i++) {
                JSONObject app = apps.getJSONObject(i);
                JSONObject info = app.optJSONObject("info");
                if (info == null) continue;
                String pkg = info.optString("package_name");
                JSONArray sigs = info.optJSONArray("signatures");
                if (sigs == null) continue;
                for (int j = 0; j < sigs.length(); j++) {
                    JSONObject sig = sigs.optJSONObject(j);
                    if (sig == null) continue;
                    out.add(pkg + "|" + sig.optString(
                            "cert_fingerprint_sha256").toUpperCase());
                }
            }
        } catch (Exception ignored) {}
        privilegedCache = out;
        return out;
    }

    static boolean isPrivileged(Context ctx, String pkg,
            List<String> fingerprints) {
        if (pkg == null || fingerprints == null) return false;
        Set<String> allowed = privilegedApps(ctx);
        for (String fp : fingerprints)
            if (allowed.contains(pkg + "|" + fp.toUpperCase()))
                return true;
        return false;
    }

    /** 调用方校验：特权浏览器才信任 https origin；原生 App 必须
     *  过 Digital Asset Links。失败抛错，绝不直接创建/签名。 */
    static String validateCalling(Context ctx, String pkg,
            List<String> fingerprints, String origin, String rpId)
            throws Exception {
        if (!Passkey.validRpId(rpId))
            throw new SecurityException("bad rpId");
        if (origin != null && origin.startsWith("https://")) {
            if (!isPrivileged(ctx, pkg, fingerprints))
                throw new SecurityException("unprivileged origin");
            if (!Passkey.originMatchesRp(origin, rpId))
                throw new SecurityException("origin mismatch");
            return origin;
        }
        if (pkg == null || pkg.isEmpty() || fingerprints == null
                || fingerprints.isEmpty())
            throw new SecurityException("missing calling app");
        String cacheKey = rpId + "|" + pkg + "|" + fingerprints;
        synchronized (DAL_OK) {
            if (DAL_OK.contains(cacheKey))
                return nativeOrigin(fingerprints.get(0));
        }
        if (!checkDigitalAssetLinks(rpId, pkg, fingerprints))
            throw new SecurityException("asset links mismatch");
        synchronized (DAL_OK) { DAL_OK.add(cacheKey); }
        return nativeOrigin(fingerprints.get(0));
    }

    static String nativeOrigin(String fingerprint) {
        String hex = fingerprint.replace(":", "");
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++)
            bytes[i] = (byte) Integer.parseInt(
                    hex.substring(i * 2, i * 2 + 2), 16);
        return "android:apk-key-hash:" + Passkey.b64url(bytes);
    }

    private static boolean checkDigitalAssetLinks(String rpId, String pkg,
            List<String> fingerprints) throws Exception {
        URL url = new URL("https://" + rpId
                + "/.well-known/assetlinks.json");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("Accept", "application/json");
        try {
            if (conn.getResponseCode() != 200) return false;
            String text = new String(readLimited(conn.getInputStream(),
                    256 * 1024), StandardCharsets.UTF_8);
            JSONArray statements = new JSONArray(text);
            for (int i = 0; i < statements.length(); i++) {
                JSONObject statement = statements.optJSONObject(i);
                if (statement == null) continue;
                JSONArray relations = statement.optJSONArray("relation");
                boolean relationOk = false;
                if (relations != null)
                    for (int j = 0; j < relations.length(); j++)
                        if ("delegate_permission/common.get_login_creds"
                                .equals(relations.optString(j)))
                            relationOk = true;
                if (!relationOk) continue;
                JSONObject target = statement.optJSONObject("target");
                if (target == null
                        || !"android_app".equals(target.optString("namespace"))
                        || !pkg.equals(target.optString("package_name")))
                    continue;
                JSONArray fps = target.optJSONArray(
                        "sha256_cert_fingerprints");
                if (fps == null) continue;
                for (int j = 0; j < fps.length(); j++)
                    for (String fp : fingerprints)
                        if (fp.equalsIgnoreCase(fps.optString(j)))
                            return true;
            }
            return false;
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] readLimited(InputStream in, int limit)
            throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) {
            if (out.size() + n > limit)
                throw new SecurityException("response too large");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
