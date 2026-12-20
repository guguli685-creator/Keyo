package com.jamie.passvault;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.credentials.CreateCredentialException;
import android.credentials.CreateCredentialResponse;
import android.credentials.Credential;
import android.credentials.CredentialOption;
import android.credentials.CreateCredentialRequest;
import android.credentials.GetCredentialException;
import android.credentials.GetCredentialRequest;
import android.credentials.GetCredentialResponse;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.credentials.BeginGetCredentialRequest;
import android.service.credentials.BeginGetCredentialResponse;
import android.service.credentials.CallingAppInfo;
import android.service.credentials.CredentialProviderService;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.List;

/** 通行密钥确认页：先解锁/验证用户，再创建或签名。
 *  私钥不显示；取消与失败都把异常交回系统，不悬空。 */
public final class PasskeyActionActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String mode = "";
    private String requestJson = "";
    private byte[] clientDataHash;
    private String origin = "";
    private String credentialId = "";
    private BeginGetCredentialRequest beginGetRequest;
    private EditText passwordInput;
    private TextView errorText;
    private TextView confirmButton;
    private boolean finished;
    private boolean busy;

    private String t(String zh) { return L10n.t(this, zh); }
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
    private boolean dark() {
        return (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        mode = getIntent().getStringExtra(PasskeyProviderSupport.EXTRA_MODE);
        if (mode == null) mode = "";
        credentialId = getIntent().getStringExtra(
                PasskeyProviderSupport.EXTRA_CREDENTIAL_ID);
        if (credentialId == null) credentialId = "";
        origin = getIntent().getStringExtra(
                PasskeyProviderSupport.EXTRA_ORIGIN);
        if (origin == null) origin = "";
        try {
            parseSystemRequest();
        } catch (Exception e) {
            fail(false);
            return;
        }
        if (!Session.vault(this).exists()) {
            fail(false);
            return;
        }
        showVerifyPage();
        if (bioAvailable()) passwordInput.post(this::promptBio);
    }

    @SuppressWarnings("deprecation")
    private void parseSystemRequest() {
        if (PasskeyProviderSupport.MODE_CREATE.equals(mode)) {
            CreateCredentialRequest request = getIntent()
                    .getParcelableExtra(CredentialProviderService
                            .EXTRA_CREATE_CREDENTIAL_REQUEST);
            if (request == null) throw new IllegalArgumentException();
            Bundle data = request.getCredentialData();
            Bundle candidate = request.getCandidateQueryData();
            requestJson = data == null ? ""
                    : data.getString(Passkey.KEY_REQUEST_JSON, "");
            if (requestJson.isEmpty() && candidate != null)
                requestJson = candidate.getString(
                        Passkey.KEY_REQUEST_JSON, "");
            clientDataHash = data == null ? null
                    : data.getByteArray(Passkey.KEY_CLIENT_DATA_HASH);
            if (clientDataHash == null && candidate != null)
                clientDataHash = candidate.getByteArray(
                        Passkey.KEY_CLIENT_DATA_HASH);
            if (request.getOrigin() != null) origin = request.getOrigin();
        } else if (PasskeyProviderSupport.MODE_GET.equals(mode)) {
            GetCredentialRequest request = getIntent()
                    .getParcelableExtra(CredentialProviderService
                            .EXTRA_GET_CREDENTIAL_REQUEST);
            if (request == null) throw new IllegalArgumentException();
            String optionId = getIntent().getStringExtra(
                    PasskeyProviderSupport.EXTRA_OPTION_ID);
            CredentialOption chosen = null;
            for (CredentialOption option : request.getCredentialOptions()) {
                if (!Passkey.isPublicKeyType(option.getType())) continue;
                chosen = option;
                // 平台选项 id 与 begin 阶段 option id 对应关系不公开，
                // 单个 public-key 选项时直接用它；多个时取第一个。
                if (optionId == null || optionId.isEmpty()) break;
            }
            if (chosen == null) throw new IllegalArgumentException();
            Bundle data = chosen.getCredentialRetrievalData();
            Bundle candidate = chosen.getCandidateQueryData();
            requestJson = data == null ? ""
                    : data.getString(Passkey.KEY_REQUEST_JSON, "");
            if (requestJson.isEmpty() && candidate != null)
                requestJson = candidate.getString(
                        Passkey.KEY_REQUEST_JSON, "");
            clientDataHash = data == null ? null
                    : data.getByteArray(Passkey.KEY_CLIENT_DATA_HASH);
            if (clientDataHash == null && candidate != null)
                clientDataHash = candidate.getByteArray(
                        Passkey.KEY_CLIENT_DATA_HASH);
            if (request.getOrigin() != null) origin = request.getOrigin();
        } else if (PasskeyProviderSupport.MODE_UNLOCK_GET.equals(mode)) {
            beginGetRequest = getIntent().getParcelableExtra(
                    CredentialProviderService
                            .EXTRA_BEGIN_GET_CREDENTIAL_REQUEST);
            if (beginGetRequest == null)
                throw new IllegalArgumentException();
        } else {
            throw new IllegalArgumentException();
        }
    }

    private String rpId() {
        try {
            JSONObject root = Passkey.parseRequest(requestJson);
            return Passkey.rpId(root,
                    PasskeyProviderSupport.MODE_CREATE.equals(mode));
        } catch (Exception e) {
            return "";
        }
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setIncludeFontPadding(true);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private TextView button(String label, int bg, int fg) {
        TextView v = text(label, 16, fg, true);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(56));
        v.setPadding(dp(18), dp(14), dp(18), dp(14));
        v.setBackground(round(bg, 28));
        return v;
    }

    private void showVerifyPage() {
        boolean dark = dark();
        int bg = dark ? 0xFF101414 : 0xFFF4F7F7;
        int card = dark ? 0xFF1C2424 : Color.WHITE;
        int ink = dark ? 0xFFF2F5F5 : 0xFF172121;
        int sub = dark ? 0xFFA8B5B5 : 0xFF647272;
        int accent = 0xFF00897B;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(24), dp(32), dp(24), dp(32));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(24), dp(26), dp(24), dp(24));
        panel.setBackground(round(card, 32));
        root.addView(panel, new LinearLayout.LayoutParams(-1, -2));

        String title = PasskeyProviderSupport.MODE_CREATE.equals(mode)
                ? t("创建通行密钥") : t("使用通行密钥");
        panel.addView(text(title, 24, ink, true));
        String rp = rpId();
        String subtitle = rp.isEmpty() ? "Keyo" : rp;
        TextView subView = text(subtitle, 15, sub, false);
        LinearLayout.LayoutParams subLp =
                new LinearLayout.LayoutParams(-1, -2);
        subLp.setMargins(0, dp(8), 0, 0);
        panel.addView(subView, subLp);

        passwordInput = new EditText(this);
        passwordInput.setHint(Session.isUnlocked()
                ? t("主密码") : t("输入主密码解锁"));
        passwordInput.setSingleLine(true);
        passwordInput.setTextSize(16);
        passwordInput.setTextColor(ink);
        passwordInput.setHintTextColor(sub);
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setMinHeight(dp(58));
        passwordInput.setPadding(dp(18), dp(14), dp(18), dp(14));
        passwordInput.setBackground(round(dark ? 0xFF263030 : 0xFFEEF3F3, 20));
        LinearLayout.LayoutParams inputLp =
                new LinearLayout.LayoutParams(-1, -2);
        inputLp.setMargins(0, dp(24), 0, 0);
        panel.addView(passwordInput, inputLp);

        errorText = text("", 14, 0xFFD32F2F, false);
        errorText.setVisibility(View.GONE);
        LinearLayout.LayoutParams errorLp =
                new LinearLayout.LayoutParams(-1, -2);
        errorLp.setMargins(0, dp(10), 0, 0);
        panel.addView(errorText, errorLp);

        if (bioAvailable()) {
            TextView bio = button(t("用指纹验证"),
                    dark ? 0xFF263030 : 0xFFE7F2F1, accent);
            LinearLayout.LayoutParams bioLp =
                    new LinearLayout.LayoutParams(-1, -2);
            bioLp.setMargins(0, dp(18), 0, 0);
            panel.addView(bio, bioLp);
            bio.setOnClickListener(v -> promptBio());
        }

        confirmButton = button(t("确认"), accent, Color.WHITE);
        LinearLayout.LayoutParams confirmLp =
                new LinearLayout.LayoutParams(-1, -2);
        confirmLp.setMargins(0, dp(14), 0, 0);
        panel.addView(confirmButton, confirmLp);
        confirmButton.setOnClickListener(v -> verifyPassword());

        TextView cancel = button(t("取消"),
                dark ? 0xFF263030 : 0xFFEEF3F3, sub);
        LinearLayout.LayoutParams cancelLp =
                new LinearLayout.LayoutParams(-1, -2);
        cancelLp.setMargins(0, dp(12), 0, 0);
        panel.addView(cancel, cancelLp);
        cancel.setOnClickListener(v -> fail(true));
        setContentView(scroll);
    }

    private SharedPreferences unlockPrefs() {
        return getSharedPreferences("unlock", MODE_PRIVATE);
    }

    private boolean bioAvailable() {
        return Build.VERSION.SDK_INT >= 28
                && unlockPrefs().getBoolean("bio", false)
                && !unlockPrefs().getString("bio_ct", "").isEmpty();
    }

    private void promptBio() {
        if (busy || finished || !bioAvailable()) return;
        String iv = unlockPrefs().getString("bio_iv", "");
        String ct = unlockPrefs().getString("bio_ct", "");
        Bio.unlock(this, iv, ct, 0, null, new Bio.Callback() {
            @Override public void onSuccess(String master) {
                verifyMaster(master.toCharArray());
            }
            @Override public void onError(String msg, boolean cancelled) {
                if (!cancelled) showError(t("指纹验证失败"));
            }
        });
    }

    private void verifyPassword() {
        String password = passwordInput.getText().toString();
        if (password.isEmpty()) {
            showError(t("先输主密码"));
            return;
        }
        verifyMaster(password.toCharArray());
    }

    private void verifyMaster(char[] password) {
        if (busy || finished) return;
        busy = true;
        confirmButton.setEnabled(false);
        confirmButton.setText(t("验证中…"));
        new Thread(() -> {
            try {
                Vault vault = Session.vault(this);
                if (Session.isUnlocked()) {
                    if (!vault.verifyMaster(password))
                        throw new SecurityException("bad password");
                } else {
                    vault.unlock(password);
                    Session.markUnlocked();
                }
                handler.post(this::completeVerified);
            } catch (Exception e) {
                handler.post(() -> {
                    busy = false;
                    confirmButton.setEnabled(true);
                    confirmButton.setText(t("确认"));
                    showError(t("主密码不对"));
                });
            } finally {
                Arrays.fill(password, '\0');
            }
        }).start();
    }

    private void showError(String message) {
        errorText.setText(message);
        errorText.setVisibility(View.VISIBLE);
    }

    private CallingAppInfo callingInfoForBeginGet() {
        return beginGetRequest == null ? null
                : beginGetRequest.getCallingAppInfo();
    }

    private void completeVerified() {
        if (finished) return;
        if (PasskeyProviderSupport.MODE_UNLOCK_GET.equals(mode)) {
            BeginGetCredentialResponse response =
                    PasskeyProviderSupport.beginGetResponse(this,
                            beginGetRequest.getBeginGetCredentialOptions(),
                            callingInfoForBeginGet());
            Intent result = new Intent();
            result.putExtra(CredentialProviderService
                    .EXTRA_BEGIN_GET_CREDENTIAL_RESPONSE, response);
            finishWith(RESULT_OK, result);
            return;
        }
        new Thread(() -> {
            try {
                if (PasskeyProviderSupport.MODE_CREATE.equals(mode))
                    completeCreate();
                else completeGet();
            } catch (Exception e) {
                handler.post(() -> fail(false));
            }
        }).start();
    }

    private String validatedOrigin(String rpId) throws Exception {
        String pkg = getIntent().getStringExtra(
                PasskeyProviderSupport.EXTRA_CALLING_PACKAGE);
        String[] fps = getIntent().getStringArrayExtra(
                PasskeyProviderSupport.EXTRA_CALLING_FINGERPRINTS);
        List<String> fingerprints = fps == null
                ? Arrays.asList() : Arrays.asList(fps);
        return PasskeyProviderSupport.validateCalling(this, pkg,
                fingerprints, origin, rpId);
    }

    private void completeCreate() throws Exception {
        Vault vault = Session.vault(this);
        JSONObject root = Passkey.parseRequest(requestJson);
        String rpId = Passkey.rpId(root, true);
        String verifiedOrigin = validatedOrigin(rpId);
        for (Vault.Item item : vault.items) {
            if (!item.deleted && "passkey".equals(item.type)
                    && Passkey.credentialListed(
                            root.optJSONArray("excludeCredentials"),
                            item.passkeyCredentialId))
                throw new SecurityException("already exists");
        }
        Vault.Item item = Passkey.createItem(requestJson);
        long now = System.currentTimeMillis();
        item.rev = 1;
        item.updatedAt = now;
        item.origin = Session.deviceId(this);
        vault.items.add(item);
        try {
            vault.save();
        } catch (Exception e) {
            vault.items.remove(item);
            throw e;
        }
        String responseJson = Passkey.registrationJson(item, requestJson,
                verifiedOrigin, clientDataHash, true);
        Bundle data = new Bundle();
        data.putString(Passkey.KEY_REG_RESPONSE_JSON, responseJson);
        Intent result = new Intent();
        result.putExtra(CredentialProviderService
                .EXTRA_CREATE_CREDENTIAL_RESPONSE,
                new CreateCredentialResponse(data));
        handler.post(() -> finishWith(RESULT_OK, result));
    }

    private void completeGet() throws Exception {
        Vault vault = Session.vault(this);
        JSONObject root = Passkey.parseRequest(requestJson);
        String rpId = Passkey.rpId(root, false);
        Vault.Item chosen = null;
        for (Vault.Item item : vault.items) {
            if (!item.deleted && "passkey".equals(item.type)
                    && Passkey.normalizeCredentialId(credentialId)
                            .equals(Passkey.normalizeCredentialId(
                                    item.passkeyCredentialId))) {
                chosen = item;
                break;
            }
        }
        if (chosen == null) throw new SecurityException("not found");
        if (rpId.isEmpty()) rpId = chosen.passkeyRpId;
        String verifiedOrigin = validatedOrigin(rpId);
        chosen.passkeyCounter++;
        chosen.rev++;
        chosen.updatedAt = System.currentTimeMillis();
        chosen.origin = Session.deviceId(this);
        vault.save();
        String responseJson = Passkey
                .authenticationJsonAfterCounterPersisted(chosen,
                        requestJson, verifiedOrigin, clientDataHash, true);
        Bundle data = new Bundle();
        data.putString(Passkey.KEY_AUTH_RESPONSE_JSON, responseJson);
        data.putString(Passkey.KEY_SUBTYPE, "public-key");
        Intent result = new Intent();
        result.putExtra(CredentialProviderService
                .EXTRA_GET_CREDENTIAL_RESPONSE,
                new GetCredentialResponse(new Credential(
                        Passkey.TYPE, data)));
        handler.post(() -> finishWith(RESULT_OK, result));
    }

    private void fail(boolean cancelled) {
        if (finished) return;
        Intent result = new Intent();
        if (PasskeyProviderSupport.MODE_CREATE.equals(mode)) {
            result.putExtra(CredentialProviderService
                    .EXTRA_CREATE_CREDENTIAL_EXCEPTION,
                    new CreateCredentialException(cancelled
                            ? CreateCredentialException.TYPE_USER_CANCELED
                            : CreateCredentialException.TYPE_UNKNOWN,
                            cancelled ? "cancelled" : "failed"));
        } else {
            result.putExtra(CredentialProviderService
                    .EXTRA_GET_CREDENTIAL_EXCEPTION,
                    new GetCredentialException(cancelled
                            ? GetCredentialException.TYPE_USER_CANCELED
                            : GetCredentialException.TYPE_NO_CREDENTIAL,
                            cancelled ? "cancelled" : "failed"));
        }
        finishWith(RESULT_CANCELED, result);
    }

    private void finishWith(int code, Intent result) {
        if (finished) return;
        finished = true;
        setResult(code, result);
        finish();
    }

    @Override public void onBackPressed() {
        fail(true);
    }
}
