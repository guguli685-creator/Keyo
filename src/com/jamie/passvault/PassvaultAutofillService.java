package com.jamie.passvault;

import android.app.PendingIntent;
import android.app.assist.AssistStructure;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Build;
import android.os.CancellationSignal;
import android.service.autofill.AutofillService;
import android.service.autofill.Dataset;
import android.service.autofill.FillCallback;
import android.service.autofill.FillContext;
import android.service.autofill.FillRequest;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveCallback;
import android.service.autofill.SaveInfo;
import android.service.autofill.SaveRequest;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.widget.RemoteViews;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** 系统自动填充服务：出现在系统「自动填充服务」列表，可选为首选并真填充。
 *  未解锁时只给鉴权 Dataset（拉起解锁页），明文绝不进未鉴权 Dataset。 */
public class PassvaultAutofillService extends AutofillService {

    /** 拉起当前色档入口组件（真实 activity 子类），使解锁页的系统层
     *  图标（splash/指纹框/最近任务）随图标色，不回落默认青绿；
     *  色档组件异常禁用时回落 MainActivity，绝不拉不起。 */
    Intent mainIntent() {
        try {
            int idx = getSharedPreferences("appearance", MODE_PRIVATE)
                    .getInt("icon_index", 0);
            if (idx < 0 || idx >= MainActivity.ICON_ALIASES.length) idx = 0;
            android.content.ComponentName cn = new android.content.ComponentName(
                    getPackageName(),
                    getPackageName() + "." + MainActivity.ICON_ALIASES[idx]);
            int state = getPackageManager().getComponentEnabledSetting(cn);
            boolean enabled = state
                    == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || (state == android.content.pm.PackageManager
                            .COMPONENT_ENABLED_STATE_DEFAULT && idx == 0);
            if (enabled) return new Intent().setComponent(cn);
        } catch (Throwable ignored) { }
        return new Intent(this, MainActivity.class);
    }

    public static class Fields {
        public AutofillId userId, passId, phoneId;
        public String userValue = "", passValue = "", phoneValue = "";
        public String pkg = "", domain = "";
        public boolean hasAny() {
            return userId != null || passId != null || phoneId != null;
        }
    }

    @Override
    public void onFillRequest(FillRequest request, CancellationSignal cancellation,
                              FillCallback callback) {
        try {
            List<FillContext> contexts = request.getFillContexts();
            AssistStructure structure = contexts.get(contexts.size() - 1).getStructure();
            Fields f = parse(structure);
            // 自己应用内不提供 dataset，绝不弹「打开 Keyo 选择」
            if (getPackageName().equals(f.pkg)) { callback.onSuccess(null); return; }
            if (!f.hasAny()) { callback.onSuccess(null); return; }
            Vault vault = Session.vault(this);
            if (Session.isUnlocked()) {
                List<Integer> matched = AutofillMatch.matchedIndexes(
                        vault.items, f.domain, f.pkg);
                if (!matched.isEmpty()) {
                    callback.onSuccess(buildResponse(this, f, vault, matched));
                    return;
                }
                // 已解锁但无命中：给「打开 Keyo 选择」入口，进选择页挑条目
                callback.onSuccess(authResponse(f, L10n.t(this, "打开 Keyo 选择"), L10n.t(this, "没有匹配的条目，手动挑一个")));
                return;
            }
            // 未解锁：只给鉴权入口，解锁成功才返回真 Dataset
            callback.onSuccess(authResponse(f, "Keyo", L10n.t(this, "解锁后填充")));
        } catch (Exception e) {
            callback.onFailure(L10n.t(this, "Keyo 填充失败"));
        }
    }

    @Override
    public void onSaveRequest(SaveRequest request, SaveCallback callback) {
        try {
            List<FillContext> contexts = request.getFillContexts();
            AssistStructure structure = contexts.get(contexts.size() - 1).getStructure();
            Fields f = parse(structure);
            if (getPackageName().equals(f.pkg)) { callback.onSuccess(); return; }
            if (f.passValue.isEmpty()) { callback.onSuccess(); return; }
            if (Session.isUnlocked()) {
                Vault vault = Session.vault(this);
                if (saveLogin(this, vault, f)) {
                    // 整库加密保存移后台，不卡填充回调
                    new Thread(() -> {
                        try { vault.save(); } catch (Exception ignored) { }
                    }).start();
                    Toast.makeText(this, L10n.t(this, "已保存到 Keyo"), Toast.LENGTH_SHORT).show();
                }
                callback.onSuccess();
                return;
            }
            // 未解锁：拉起 Keyo，解锁后弹保存确认（标题可改）
            Intent it = mainIntent();
            it.putExtra("af_mode", "save");
            it.putExtra("af_user", f.userValue);
            it.putExtra("af_phone", f.phoneValue);
            it.putExtra("af_pass", f.passValue);
            it.putExtra("af_domain", f.domain);
            it.putExtra("af_pkg", f.pkg);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(it);
            callback.onSuccess();
        } catch (Exception e) {
            callback.onFailure(L10n.t(this, "Keyo 保存失败"));
        }
    }

    /** 保存登录条目并去重（同标题/网址+账号视为已存，只更新密码）。返回是否写入。 */
    public static boolean saveLogin(android.content.Context ctx, Vault vault, Fields f) {
        return saveLogin(ctx, vault, f, null);
    }

    public static boolean saveLogin(android.content.Context ctx, Vault vault,
                                    Fields f, String titleOverride) {
        String title = titleOverride != null && !titleOverride.trim().isEmpty()
                ? titleOverride.trim() : defaultTitle(ctx, f);
        String url = f.domain.isEmpty() ? "" : "https://" + f.domain;
        for (Vault.Item i : vault.items) {
            if (i.deleted || !"login".equals(i.type)) continue;
            if (ExportRecord.isHiddenCredential(i)) continue;
            boolean sameSite = AutofillMatch.sameSite(
                    AutofillMatch.hostOf(i.url), AutofillMatch.hostOf(f.domain))
                    || (!f.pkg.isEmpty() && i.title.equalsIgnoreCase(title));
            // 同站且账号相同、或账号为空但手机号相同，视为同一条目更新；
            // 手机号单独存 phone，不覆盖账号邮箱
            String capPhone = PhoneCheck.normalize(f.phoneValue);
            boolean sameUser = i.user.equals(f.userValue)
                    || (f.userValue.isEmpty() && !capPhone.isEmpty()
                            && capPhone.equals(i.phone == null ? "" : i.phone));
            if (sameSite && sameUser) {
                boolean changed = !i.pass.equals(f.passValue)
                        || (!capPhone.isEmpty()
                                && !capPhone.equals(i.phone == null ? "" : i.phone))
                        || (titleOverride != null
                                && !titleOverride.trim().isEmpty()
                                && !i.title.equals(title));
                if (!changed) return false;
                i.pass = f.passValue;
                if (!capPhone.isEmpty()) i.phone = capPhone;
                i.title = title;
                SyncCore.touch(i, Session.deviceId(ctx),
                        System.currentTimeMillis());
                return true;
            }
        }
        Vault.Item i = new Vault.Item();
        i.type = "login"; i.title = title; i.user = f.userValue;
        i.phone = PhoneCheck.normalize(f.phoneValue);
        i.pass = f.passValue; i.url = url;
        SyncCore.touchNew(i, Session.deviceId(ctx), System.currentTimeMillis());
        vault.items.add(i);
        return true;
    }

    public static String defaultTitle(android.content.Context ctx, Fields f) {
        if (!f.domain.isEmpty()) return f.domain;
        if (!f.pkg.isEmpty()) {
            List<String> toks = AutofillMatch.packageTokens(f.pkg);
            if (!toks.isEmpty()) return toks.get(toks.size() - 1);
            return f.pkg;
        }
        return L10n.t(ctx, "新登录");
    }

    // ---------- Dataset / Response 构建（MainActivity 鉴权返回共用） ----------

    public static RemoteViews presentation(android.content.Context ctx, String title, String sub) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.autofill_dataset);
        // 数据集图标读当前色档，与桌面/解锁页同形同色
        int idx = ctx.getSharedPreferences("appearance",
                android.content.Context.MODE_PRIVATE).getInt("icon_index", 0);
        if (idx < 0 || idx >= MainActivity.ICON_MIPMAPS.length) idx = 0;
        rv.setImageViewResource(R.id.af_icon, MainActivity.ICON_MIPMAPS[idx]);
        rv.setTextViewText(R.id.af_title, title);
        rv.setTextViewText(R.id.af_sub, sub);
        return rv;
    }

    public static Dataset datasetFor(android.content.Context ctx, Fields f, Vault.Item item) {
        String title = item.title.isEmpty() ? "Keyo" : item.title;
        String sub = !item.user.isEmpty() ? item.user
                : (item.phone == null ? "" : item.phone);
        Dataset.Builder b = new Dataset.Builder(presentation(ctx, title, sub));
        if (f.userId != null) b.setValue(f.userId, AutofillValue.forText(item.user));
        // 手机号框只填 phone，没有就不填，绝不把邮箱硬塞进去
        if (f.phoneId != null && item.phone != null && !item.phone.isEmpty())
            b.setValue(f.phoneId, AutofillValue.forText(item.phone));
        if (f.passId != null) b.setValue(f.passId, AutofillValue.forText(item.pass));
        return b.build();
    }

    public static FillResponse buildResponse(android.content.Context ctx, Fields f,
                                             Vault vault, List<Integer> indexes) {
        FillResponse.Builder b = new FillResponse.Builder();
        for (int idx : indexes) b.addDataset(datasetFor(ctx, f, vault.items.get(idx)));
        addSaveInfo(b, f);
        return b.build();
    }

    public static FillResponse singleResponse(android.content.Context ctx, Fields f,
                                              Vault.Item item) {
        FillResponse.Builder b = new FillResponse.Builder();
        b.addDataset(datasetFor(ctx, f, item));
        addSaveInfo(b, f);
        return b.build();
    }

    static void addSaveInfo(FillResponse.Builder b, Fields f) {
        List<AutofillId> required = new ArrayList<>();
        List<AutofillId> optional = new ArrayList<>();
        if (f.passId != null) required.add(f.passId);
        if (f.userId != null) {
            if (required.isEmpty()) required.add(f.userId);
            else optional.add(f.userId);
        }
        if (f.phoneId != null) optional.add(f.phoneId);
        if (required.isEmpty()) return;
        int type = SaveInfo.SAVE_DATA_TYPE_USERNAME | SaveInfo.SAVE_DATA_TYPE_PASSWORD;
        SaveInfo.Builder sb = new SaveInfo.Builder(type,
                required.toArray(new AutofillId[0]));
        if (!optional.isEmpty()) sb.setOptionalIds(optional.toArray(new AutofillId[0]));
        b.setSaveInfo(sb.build());
    }

    /** 鉴权/选择入口 Dataset：不含任何明文，点按拉起 MainActivity。 */
    FillResponse authResponse(Fields f, String title, String sub) {
        Intent it = mainIntent();
        it.putExtra("af_mode", "auth");
        if (f.userId != null) it.putExtra("af_user_id", f.userId);
        if (f.passId != null) it.putExtra("af_pass_id", f.passId);
        if (f.phoneId != null) it.putExtra("af_phone_id", f.phoneId);
        it.putExtra("af_domain", f.domain);
        it.putExtra("af_pkg", f.pkg);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(this, 1001, it, flags);
        IntentSender sender = pi.getIntentSender();
        Dataset.Builder b = new Dataset.Builder(presentation(this, title, sub));
        if (f.userId != null) b.setValue(f.userId, null);
        if (f.passId != null) b.setValue(f.passId, null);
        if (f.phoneId != null) b.setValue(f.phoneId, null);
        b.setAuthentication(sender);
        FillResponse.Builder rb = new FillResponse.Builder();
        rb.addDataset(b.build());
        addSaveInfo(rb, f);
        return rb.build();
    }

    // ---------- AssistStructure 解析 ----------

    public static Fields parse(AssistStructure structure) {
        Fields f = new Fields();
        if (structure.getActivityComponent() != null)
            f.pkg = structure.getActivityComponent().getPackageName();
        List<AssistStructure.ViewNode> nodes = new ArrayList<>();
        for (int i = 0; i < structure.getWindowNodeCount(); i++)
            collect(structure.getWindowNodeAt(i).getRootViewNode(), nodes);
        AssistStructure.ViewNode firstText = null;
        for (AssistStructure.ViewNode n : nodes) {
            if (f.domain.isEmpty() && n.getWebDomain() != null && !n.getWebDomain().isEmpty())
                f.domain = n.getWebDomain();
            if (n.getAutofillId() == null) continue;
            if (n.getAutofillType() != android.view.View.AUTOFILL_TYPE_TEXT
                    && n.getAutofillType() != android.view.View.AUTOFILL_TYPE_NONE) continue;
            String text = join(n.getHint(), n.getIdEntry(),
                    n.getText() == null ? null : n.getText().toString());
            int kind = AutofillMatch.classify(n.getAutofillHints(), n.getInputType(), text);
            boolean editable = n.getClassName() != null
                    && n.getClassName().contains("EditText");
            if (kind == 2 && f.passId == null) {
                f.passId = n.getAutofillId();
                f.passValue = valueOf(n);
            } else if (kind == 3 && f.phoneId == null) {
                f.phoneId = n.getAutofillId();
                f.phoneValue = valueOf(n);
            } else if (kind == 1 && f.userId == null) {
                f.userId = n.getAutofillId();
                f.userValue = valueOf(n);
            } else if (kind == 0 && editable && firstText == null) {
                firstText = n;
            }
        }
        // 没识别出账号框时，密码框之前的第一个普通输入框兜底当账号
        // （手机号框已单独识别，不会被兜底吞掉）
        if (f.userId == null && f.passId != null && firstText != null
                && !firstText.getAutofillId().equals(f.passId)
                && (f.phoneId == null
                        || !firstText.getAutofillId().equals(f.phoneId))) {
            f.userId = firstText.getAutofillId();
            f.userValue = valueOf(firstText);
        }
        return f;
    }

    static void collect(AssistStructure.ViewNode n, List<AssistStructure.ViewNode> out) {
        if (n == null) return;
        out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChildAt(i), out);
    }

    static String valueOf(AssistStructure.ViewNode n) {
        AutofillValue v = n.getAutofillValue();
        if (v != null && v.isText() && v.getTextValue() != null)
            return v.getTextValue().toString();
        return "";
    }

    static String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) if (p != null) sb.append(p).append(' ');
        return sb.toString();
    }
}
