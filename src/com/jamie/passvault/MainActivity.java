package com.jamie.passvault;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.hardware.fingerprint.FingerprintManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.method.KeyListener;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.autofill.AutofillManager;
import android.service.autofill.AutofillService;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import com.airbnb.lottie.LottieComposition;
import com.airbnb.lottie.LottieCompositionFactory;
import com.airbnb.lottie.LottieDrawable;
import com.airbnb.lottie.LottieProperty;
import com.airbnb.lottie.SimpleColorFilter;
import com.airbnb.lottie.model.KeyPath;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Keyo 极简密码库 v1.76，作者 Su Wanqing。
 *  M3 Expressive：大圆角 tonal 卡片 + 底部悬浮栏。 */
public class MainActivity extends Activity {
    // M3E tonal palette（深青绿，区别于 Monica 的灰绿卡）
    // 主题色：种子色派生整套 tonal（外观页动态色彩/调色盘，同一份状态全 app 生效）
    static int BG = 0xFFF9FAF7, CARD = 0xFFDFEAE3, CARD2 = 0xFFEBF1ED;
    static int INK = 0xFF1B2420, SUB = 0xFF5B6660, ACCENT = 0xFF0E6B57;
    static int ACCENT_SOFT = 0xFFD3E8DC, BAR = 0xFFEEF3F0;
    static final int WHITE = 0xFFFFFFFF;
    static int SURFACE = WHITE;
    static int DANGER = 0xFFA33B32, DANGER_SOFT = 0xFFF6E3DF;
    static int ACCENT_DARK = 0xFF0A5243, OUTLINE = 0xFFB7C6BC;
    static final int DEFAULT_SEED = 0xFF0E6B57;
    // 预设种子：深青绿（默认）/ 紫 / 蓝 / 绿 / 红棕（搬 m3 外观页色板）
    static final int[] SEED_PRESETS = {
            DEFAULT_SEED, 0xFF6750A4, 0xFF0B57D0, 0xFF386A20, 0xFF984061};
    // 桌面图标预置色档（activity-alias）：5 预设 + 动态色常见色相，任意色取最接近档
    static final int[] ICON_COLORS = {
            0xFF0A5A48, 0xFF6750A4, 0xFF0B57D0, 0xFF386A20, 0xFF984061,
            0xFFE65100, 0xFFC2185B, 0xFFB3261E, 0xFF00838F, 0xFF3949AB,
            0xFF6D4C41, 0xFF455A64};
    static final String[] ICON_ALIASES = {
            "MainAliasTeal", "MainAliasPurple", "MainAliasBlue", "MainAliasGreen",
            "MainAliasRose", "MainAliasOrange", "MainAliasPink", "MainAliasRed",
            "MainAliasCyan", "MainAliasIndigo", "MainAliasBrown", "MainAliasSlate"};
    static final int[] ICON_MIPMAPS = {
            R.mipmap.ic_keyo_teal, R.mipmap.ic_keyo_purple,
            R.mipmap.ic_keyo_blue, R.mipmap.ic_keyo_green,
            R.mipmap.ic_keyo_rose, R.mipmap.ic_keyo_orange,
            R.mipmap.ic_keyo_pink, R.mipmap.ic_keyo_red,
            R.mipmap.ic_keyo_cyan, R.mipmap.ic_keyo_indigo,
            R.mipmap.ic_keyo_brown, R.mipmap.ic_keyo_slate};
    static final String[] ICON_COLOR_NAMES = {
            "青绿", "紫", "蓝", "绿", "红棕", "橙", "粉", "红", "青", "靛", "棕", "灰蓝"};
    float densityCache = 0;
    final java.util.Map<Long, android.graphics.drawable.Drawable.ConstantState>
            roundCache = new java.util.HashMap<>();
    final java.util.Map<Integer, android.graphics.drawable.Drawable.ConstantState>
            iconCache = new java.util.HashMap<>();
    // 切页缓存：密码/验证/通行密钥/卡包页视图复用，切页只显隐不整页重建
    final View[] pageCache = new View[6];
    final boolean[] pageCacheSelecting = new boolean[6];
    Runnable searchRefresh;
    final java.util.concurrent.ExecutorService saveExec =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    Vault vault;
    FrameLayout root;
    LinearLayout pageHost;
    LinearLayout[] navCells;
    TextView[] navLabels;
    ImageView[] navIcons;
    LinearLayout navRow;
    // 当前菜单栏动态几何：建栏时按屏宽/语言/字体/文字模式实测落定，
    // 指示器宽度与中心只读这份几何和实际 View 尺寸，不写死槽宽。
    int navIconCurrentDp = 24;
    int navCellPadDp = 14;
    int navLabelSlotCurrentDp = 38;
    int navSlideTarget = -1;
    float navSlideTargetX = Float.NaN;
    ValueAnimator navAnim;
    // DynamicAnimation 弹簧：菜单滑块中心/标签撑开/指示器缩放，同一 holder 可打断续接
    SpringAnimation navSpring;
    final FloatValueHolder navCenterHolder = new FloatValueHolder(0f);
    final SpringAnimation[] labelSprings = new SpringAnimation[6];
    final FloatValueHolder[] labelHolders = new FloatValueHolder[6];
    SpringAnimation indicatorScaleSpring;
    final FloatValueHolder indicatorScaleHolder = new FloatValueHolder(1f);
    // Lottie 成功勾选 composition 缓存（解析一次，失败静默回落 toast）
    static LottieComposition lottieCheckComp;
    static boolean lottieCheckFailed;
    View lottieOverlay;
    // 悬浮栏长按滑动切换（苹果式）
    FrameLayout navBar;
    FrameLayout mainFrame;
    View multiView;
    View navIndicator;
    ValueAnimator navSlideAnim;
    boolean navDown = false, navDragging = false;
    float navDownX, navDownY, navCenterX;
    int navHover = 0;
    Runnable navLongPress;
    int tab = 0; // 0密码 1验证 2通行密钥 3卡包 4生成 5设置
    String query = "";
    boolean favOnly = false;
    /** 分类文件夹过滤：""=全部，"none"=未分类，其余为文件夹 id。
     *  与收藏 favOnly 正交；搜索时全局搜（见 filtered）。 */
    String folderFilter = "";
    /** 验证页分类文件夹过滤：与密码页同一份文件夹数据、同一套 chips 逻辑，
     *  筛选状态各页独立；文件夹增删改两页同步（清对方页缓存）。 */
    String totpFolderFilter = "";
    String totpQuery = "";
    Runnable totpSearchRefresh;
    /** 通行密钥页独立筛选：与密码/验证页同一文件夹数据、同一 chips 逻辑。 */
    String passkeyFolderFilter = "";
    String passkeyQuery = "";
    boolean passkeyFavOnly = false;
    Runnable passkeySearchRefresh;
    /** 新建密码预归入的文件夹（文件夹内头部 + 带入，编辑页消费）。 */
    String presetFolderId = null;
    /** 头部 + 新建时标题聚焦并弹出键盘（编辑页消费）。 */
    boolean focusTitleOnOpen = false;
    final Set<String> selected = new HashSet<>();
    boolean selecting = false;
    Handler handler = new Handler(Looper.getMainLooper());
    Runnable totpTick;
    /** 弹窗内验证码 tick（选择验证器/迁移确认），关弹窗必停不漏。 */
    Runnable dialogTick;
    int genLen = 16;
    boolean genUpper = true, genDigit = true, genSymbol = true;
    String genResult = "";
    final SecureRandom secureRandom = new SecureRandom();
    static final int REQ_EXPORT = 11, REQ_IMPORT = 12;
    static final int REQ_SCAN = 13, REQ_SCAN_FIELD = 14, REQ_IMAGE = 15;
    static final int REQ_AVATAR = 16, REQ_ENTRY_AVATAR = 17;
    static final int REQ_PRESET_IMPORT = 18;
    boolean updateAutoStarted = false; // 本进程已安排自动检查更新
    EditText pendingScanField;
    String pendingScanMode = "totp";
    // 外部点开的 otpauth:// / otpauth-migration:// 链接：未解锁先存着，
    // 解锁成功才走与扫码同一条确认导入链，绝不静默落库；用完即清，
    // 链接含密钥不落盘、不进日志。
    String pendingOtpLink = "";
    // 失效绑定重新绑定：扫码回来自动绑回当前登录记录编辑页
    LinearLayout pendingRebindBox;
    String[] pendingRebindId;
    Vault.Item pendingRebindSelf;
    EditText cardTitleF, cardNumF, cardExpF, cardNoteF;
    boolean pasteOnOpen = false;
    String pendingExport = "";
    byte[] pendingExportData; // 导出加密开启时待落盘的容器字节
    int lastImportTotal, lastImportDuplicates, lastImportUpdated; // 导入条数明示
    int lastImportAvatars; // 本次导入实际恢复的头像数
    int pendingExportCount; // 本次导出打包条数，成功提示带条数
    int pendingExportAvatarCount; // 本次导出打包头像数
    java.util.Map<String, File> importAvatarFiles; // v4 解包头像 hash->文件，导入期间有效
    boolean permissionsPageOpen; // 权限子页开着时回前台刷新状态
    LinearLayout settingsGroupsContainer;
    boolean bioPrompting = false, lockShowing = false;
    // 解锁页图标色状态：已应用的图标色/底色 + 重建时保留的主密码输入
    int lockBgColor = 0, lockIconColorApplied = 0;
    EditText lockPwInput, lockPw2Input;
    String lockDraftPw, lockDraftPw2;
    int lockDraftSel = -1;
    boolean lockDraftFocus = false;
    // 指纹框 overlay 与图标色档一一对应（styles.xml BioOverlay*）
    static final int[] BIO_OVERLAYS = {
            R.style.BioOverlayTeal, R.style.BioOverlayPurple, R.style.BioOverlayBlue,
            R.style.BioOverlayGreen, R.style.BioOverlayRose, R.style.BioOverlayOrange,
            R.style.BioOverlayPink, R.style.BioOverlayRed, R.style.BioOverlayCyan,
            R.style.BioOverlayIndigo, R.style.BioOverlayBrown, R.style.BioOverlaySlate};
    TextView unlockPwSub, unlockBioSub;
    M3Switch unlockPwSwitch, unlockBioSwitch;
    View confirmView;
    Runnable overlayBackAction;
    boolean overlayShowing;
    // 设置页滚动位置：进子页前记下，返回时恢复（切走设置页签则清零）
    ScrollView settingsScroll;
    int settingsScrollY = 0;
    String settingsQuery = "";
    Runnable settingsSearchRefresh;
    Bitmap avatarCache;
    long avatarCacheStamp = -1;
    // 条目头像草稿：编辑页选图先存内存，保存才写文件，取消不留垃圾
    Bitmap entryAvatarDraft;
    boolean entryAvatarRemoved = false;
    Runnable entryAvatarRefresh;
    final java.util.Map<String, Bitmap> entryAvatarCache =
            new java.util.HashMap<>();
    final java.util.Map<String, Long> entryAvatarStamps =
            new java.util.HashMap<>();
    EditText profileNameField;
    String profileDraftName;
    // 外观页预览/开关引用：切换即时刷新预览，不重建整页丢滚动
    View appearancePreviewView;
    // 外观图标板块原地刷新引用（点选即应用不重建整页丢滚动）
    ImageView iconPreviewImage;
    TextView iconStatusText;
    final View[] iconModeRows = new View[3];
    final TextView[] iconModeChecks = new TextView[3];
    final FrameLayout[] iconDotViews = new FrameLayout[ICON_COLORS.length];
    final java.util.List<View> navPreviewViews = new java.util.ArrayList<>();
    M3Switch navExpandSwitch;
    TextView navExpandSub;
    View navExpandRow;
    // 系统自动填充鉴权/保存模式
    String afMode = "";
    // edge-to-edge 系统栏 inset（px）：状态栏高 / 手势导航高 / 键盘高
    int statusInset = 0, navInset = 0, imeInset = 0;
    PassvaultAutofillService.Fields afFields;
    SyncPage syncPage;

    int dp(float v) {
        if (densityCache == 0)
            densityCache = getResources().getDisplayMetrics().density;
        return Math.round(v * densityCache);
    }

    /** 圆角背景走 ConstantState 克隆缓存，不再每张卡新建/重解析。 */
    GradientDrawable round(int color, float radiusDp) {
        return roundStroke(color, radiusDp, 0);
    }

    GradientDrawable roundStroke(int color, float radiusDp, int strokeColor) {
        long key = ((long) color << 32) | ((long) strokeColor << 8)
                | (int) (radiusDp * 2);
        android.graphics.drawable.Drawable.ConstantState cs = roundCache.get(key);
        if (cs == null) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(color);
            g.setCornerRadius(dp(radiusDp));
            if (strokeColor != 0) g.setStroke(dp(2), strokeColor);
            cs = g.getConstantState();
            roundCache.put(key, cs);
        }
        return (GradientDrawable) cs.newDrawable().mutate();
    }

    /** 多选勾圆统一模板：选中主题青绿底白勾，未选同色系描边空圆。
     *  onDark=深色卡面（卡包）时选中白底青绿勾、未选浅描边。 */
    TextView checkCircle(boolean sel, boolean onDark) {
        TextView check = tv(sel ? "✓" : "", 16,
                onDark && sel ? ACCENT : WHITE, true);
        check.setGravity(Gravity.CENTER);
        if (sel) check.setBackground(round(onDark ? WHITE : ACCENT, 14));
        else check.setBackground(roundStroke(0x00000000, 14,
                onDark ? ACCENT_SOFT : OUTLINE));
        return check;
    }

    /** 跟随系统字体开关（默认开）：开=sp 跟随系统 fontScale 与字体族；
     *  关=同数值改 dp 固定标准字号，不受系统字体大小影响。 */
    boolean followSystemFont() {
        return appearancePrefs().getBoolean("follow_system_font", true);
    }
    void fontSize(TextView t, float sp) {
        t.setTextSize(followSystemFont()
                ? android.util.TypedValue.COMPLEX_UNIT_SP
                : android.util.TypedValue.COMPLEX_UNIT_DIP, sp);
    }
    TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        // 字体上下度量完整保留，文字下半部分不许被容器截断
        t.setIncludeFontPadding(true);
        t.setText(s); fontSize(t, sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** 动态排版：一行文本按可用宽度自动缩放字号，长语言/大字体不换行不截断。
     *  只用于宽度受限的控件（标题/菜单文字/chips/胶囊按钮），minSdk 26 支持。 */
    void fitOneLine(TextView t, int maxSp, int minSp) {
        t.setSingleLine(true);
        t.setEllipsize(null);
        t.setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1,
                followSystemFont()
                        ? android.util.TypedValue.COMPLEX_UNIT_SP
                        : android.util.TypedValue.COMPLEX_UNIT_DIP);
    }
    float fontScaleFactor() {
        return followSystemFont()
                ? getResources().getConfiguration().fontScale : 1f;
    }
    /** 量文本宽（dp）：含 fontScale，头部让位/菜单槽宽按真实语言动态算。 */
    float measureTextDp(String text, float sp, boolean bold, float factor) {
        Paint p = new Paint();
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        float density = getResources().getDisplayMetrics().density;
        p.setTextSize(sp * density * factor);
        return p.measureText(text) / density;
    }
    float screenWidthDp() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return dm.widthPixels / dm.density;
    }
    /** 悬浮栏展开标签槽宽：按当前可见项最长标签实测，长语言自动变宽，
     *  上限保证整栏不超屏，窄屏先收单元格留白再靠 fitOneLine 缩字。 */
    int navLabelSlotDp() {
        float factor = Math.min(1.15f, Math.max(1f, fontScaleFactor()));
        String[] allNames = {t("密码"), t("验证"), t("通行密钥"),
                t("卡包"), t("生成"), t("设置")};
        float max = 38f;
        for (int page : visibleTabs())
            max = Math.max(max,
                    measureTextDp(allNames[page], 14, true, factor) + 8);
        float cap = Math.max(38f,
                screenWidthDp() - (44f * navCount() + 36f));
        return Math.round(Math.min(max, cap));
    }
    /** 单项标签槽宽：按本项文字实测，不按最长项预留——
     *  旧版选中两字项也占四字槽，色块右边空出一大截。 */
    int navLabelSlotDpFor(int page) {
        if (!navExpandEffective()) return 0;
        float factor = Math.min(1.15f, Math.max(1f, fontScaleFactor()));
        String[] allNames = {t("密码"), t("验证"), t("通行密钥"),
                t("卡包"), t("生成"), t("设置")};
        float w = measureTextDp(allNames[page], 14, true, factor) + 8;
        return Math.round(Math.min(w, navLabelSlotCurrentDp));
    }

    LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    LinearLayout.LayoutParams lpM(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    ImageView icon(int res, int color, int sizeDp) {
        ImageView iv = new ImageView(this);
        // 图标 ConstantState 缓存克隆，不再每次 setImageResource 重解析矢量 XML
        android.graphics.drawable.Drawable.ConstantState cs = iconCache.get(res);
        if (cs == null) {
            cs = getDrawable(res).getConstantState();
            iconCache.put(res, cs);
        }
        iv.setImageDrawable(cs.newDrawable().mutate());
        iv.setColorFilter(color);
        iv.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        return iv;
    }
    /** 原地换图标（收藏星描边/实心切换共用同一缓存逻辑）。 */
    void setIcon(ImageView iv, int res, int color) {
        android.graphics.drawable.Drawable.ConstantState cs = iconCache.get(res);
        if (cs == null) {
            cs = getDrawable(res).getConstantState();
            iconCache.put(res, cs);
        }
        iv.setImageDrawable(cs.newDrawable().mutate());
        iv.setColorFilter(color);
    }

    Toast lastToast;
    void toast(String s) {
        if (lastToast != null) lastToast.cancel();
        lastToast = Toast.makeText(this, t(s), Toast.LENGTH_SHORT);
        lastToast.show();
    }
    void cancelToast() { if (lastToast != null) { lastToast.cancel(); lastToast = null; } }
    /** 文案翻译：中文源文案为键，四语字典，未收录回落中文。 */
    String t(String zh) { return L10n.t(this, zh); }
    /** 复制全链唯一实现：所有复制入口都走 copy() + flashCopyFeedback()，
     *  圆形 tonal 底、点击主题色高亮（失败红色）、轻震、提示文案完全一致，
     *  复制粘贴同一逻辑，不各做一套。 */
    interface CopySource { String get(); }
    final java.util.Map<View, ValueAnimator> copyFlashAnims =
            new java.util.WeakHashMap<>();

    boolean copy(String s, String label) {
        if (s == null || s.trim().isEmpty() || s.matches("-+")) {
            toast("复制失败");
            return false;
        }
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) { toast("复制失败"); return false; }
            cm.setPrimaryClip(ClipData.newPlainText(label, s));
        } catch (Exception e) {
            toast("复制失败");
            return false;
        }
        if (root != null)
            root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        // 复制成功：动画开时放 Lottie 勾选（不挡操作），关时回落 toast
        if (!showSuccessLottie(() -> toast("已复制"))) toast("已复制");
        return true;
    }

    /** 点击复制高亮反馈：约 120ms 平滑变到高亮色、再约 320ms 恢复，
     *  成功主题色、失败红色明确区分；图标/文字同步变白（深色失败用深红字保对比）。
     *  baseFg=0 时只闪背景（验证卡/绑定卡点卡复制整卡闪，不加复制图标）。 */
    void flashCopyFeedback(View target, int baseBg, int hiOk, int hiFail,
            float radiusDp, int baseFg, boolean ok, Runnable after) {
        ValueAnimator old = copyFlashAnims.remove(target);
        if (old != null) old.cancel();
        final int hiBg = ok ? hiOk : hiFail;
        final int hiFg = (!ok && isDarkTheme()) ? 0xFF3A0A08 : WHITE;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(baseBg);
        bg.setCornerRadius(dp(radiusDp));
        target.setBackground(bg);
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(440);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            float k = f < 0.27f ? f / 0.27f : 1f - (f - 0.27f) / 0.73f;
            bg.setColor(lerpColor(baseBg, hiBg, k));
            if (baseFg != 0) {
                int fg = lerpColor(baseFg, hiFg, k);
                if (target instanceof ImageView)
                    ((ImageView) target).setColorFilter(fg);
                else if (target instanceof TextView)
                    ((TextView) target).setTextColor(fg);
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }
            @Override public void onAnimationEnd(Animator animation) {
                if (copyFlashAnims.get(target) == anim)
                    copyFlashAnims.remove(target);
                bg.setColor(baseBg);
                if (baseFg != 0) {
                    if (target instanceof ImageView)
                        ((ImageView) target).setColorFilter(baseFg);
                    else if (target instanceof TextView)
                        ((TextView) target).setTextColor(baseFg);
                }
                if (!cancelled && after != null) after.run();
            }
        });
        copyFlashAnims.put(target, anim);
        anim.start();
    }

    /** 复制 + 高亮一条链：取数异常也走失败高亮，不静默。 */
    void copyWithFlash(View target, int baseBg, int hiOk, int hiFail,
            float radiusDp, int baseFg, CopySource src, String label,
            Runnable after) {
        boolean ok;
        try { ok = copy(src.get(), label); }
        catch (Exception e) { ok = copy(null, label); }
        flashCopyFeedback(target, baseBg, hiOk, hiFail, radiusDp, baseFg,
                ok, after);
    }

    /** 唯一复制按钮组件：圆形 tonal 底 + 线条复制图标居中，
     *  44dp 触控区（菜单行用 36dp 同款），点击圆形主题色高亮后恢复。 */
    ImageView copyButton(String desc, CopySource src, String label) {
        return copyButton(desc, src, label, 44);
    }
    ImageView copyButton(String desc, CopySource src, String label, int sizeDp) {
        int glyph = Math.round(sizeDp * 0.5f);
        int pad = (sizeDp - glyph) / 2;
        ImageView cp = icon(R.drawable.ic_copy, ACCENT, glyph);
        cp.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));
        cp.setBackground(round(ACCENT_SOFT, sizeDp / 2f));
        cp.setContentDescription(desc);
        cp.setFocusable(false);
        pressSpring(cp);
        cp.setOnClickListener(v -> copyWithFlash(cp, ACCENT_SOFT, ACCENT,
                DANGER, sizeDp / 2f, ACCENT, src, label, null));
        return cp;
    }

    // ---------- 动画效果：DynamicAnimation 弹簧 + Lottie 成功反馈 ----------
    /** 动画总开关：外观「动画效果」默认开；系统动画缩放为 0 时尊重系统关闭。 */
    boolean animOn() {
        if (!appearancePrefs().getBoolean("anim_effects", true)) return false;
        try {
            float scale = Settings.Global.getFloat(getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale > 0f;
        } catch (Exception e) {
            return true;
        }
    }

    /** 弹簧动画统一入口：同一 holder 复用可打断续接（animateToFinalPosition
     *  保留当前速度），手势中途改目标不跳变。 */
    SpringAnimation springTo(SpringAnimation cur, FloatValueHolder holder,
            float from, float target, float stiffness, float damping,
            DynamicAnimation.OnAnimationUpdateListener update) {
        return springTo(cur, holder, from, target, stiffness, damping,
                0.5f, update);
    }

    SpringAnimation springTo(SpringAnimation cur, FloatValueHolder holder,
            float from, float target, float stiffness, float damping,
            float minChange,
            DynamicAnimation.OnAnimationUpdateListener update) {
        if (cur == null) {
            holder.setValue(from);
            cur = new SpringAnimation(holder);
            cur.addUpdateListener(update);
        }
        SpringForce force = new SpringForce(target);
        force.setStiffness(stiffness);
        force.setDampingRatio(damping);
        cur.setSpring(force);
        cur.setMinimumVisibleChange(minChange);
        if (!cur.isRunning()) {
            holder.setValue(from);
            cur.start();
        } else {
            cur.animateToFinalPosition(target);
        }
        return cur;
    }

    /** 按压回弹：按下弹簧缩到 0.97，松手弹回 1；只观察不消费触摸，
     *  不影响点击/长按/滚动。动画关时不挂。 */
    void pressSpring(View v) {
        if (!animOn()) return;
        final FloatValueHolder holder = new FloatValueHolder(1f);
        final SpringAnimation[] spring = new SpringAnimation[1];
        v.setOnTouchListener((view, e) -> {
            if (!view.isEnabled()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    spring[0] = springTo(spring[0], holder,
                            holder.getValue(), 0.97f, 900f, 0.55f, 0.001f,
                            (a, val, vel) -> {
                                view.setScaleX(val);
                                view.setScaleY(val);
                            });
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    spring[0] = springTo(spring[0], holder,
                            holder.getValue(), 1f, 650f, 0.42f, 0.001f,
                            (a, val, vel) -> {
                                view.setScaleX(val);
                                view.setScaleY(val);
                            });
                    break;
            }
            return false;
        });
    }

    /** 底部窗口入场：从下方弹簧滑入落定（轻微过冲回弹），不拖拽不挡操作；
     *  动画关时直接显示（现有简单过渡口径）。 */
    void sheetIn(View card) {
        if (!animOn() || card == null) return;
        card.setTranslationY(dp(72));
        card.setAlpha(0f);
        card.animate().alpha(1f).setDuration(160).start();
        final FloatValueHolder holder = new FloatValueHolder(dp(72));
        springTo(null, holder, dp(72), 0f, 320f, 0.78f,
                (a, val, vel) -> card.setTranslationY(val));
    }

    /** Lottie 成功勾选：解锁/复制共用，居中悬浮不拦截触摸，播完淡出移除。
     *  v1.27 修色块：旧版底色块先挂载、LottieDrawable 挂普通 ImageView 且未布局
     *  就 playAnimation，bounds 为空首帧只有底色。现透明底（绝不空色块）、
     *  自绘 View 显式 setBounds、挂载布局后才播、首帧跳到圆弧已出现处、
     *  资产先验证（层/尺寸/时长）再挂载、进度看门狗不动就撤下回落 toast。 */
    boolean showSuccessLottie() { return showSuccessLottie(null); }

    boolean showSuccessLottie(Runnable fallback) {
        if (!animOn() || root == null) return false;
        try {
            if (lottieCheckComp == null && !lottieCheckFailed) {
                java.io.InputStream in = getAssets().open("lottie_check.json");
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                com.airbnb.lottie.LottieResult<LottieComposition> result =
                        LottieCompositionFactory.fromJsonStringSync(
                                new String(out.toByteArray(), StandardCharsets.UTF_8),
                                "keyo-check");
                LottieComposition comp = result.getValue();
                // 先验证资产可播再挂载：解析异常/无层/尺寸或时长为 0 都不挂空块
                if (comp == null || result.getException() != null
                        || comp.getLayers() == null || comp.getLayers().isEmpty()
                        || comp.getBounds() == null
                        || comp.getBounds().width() <= 0
                        || comp.getBounds().height() <= 0
                        || comp.getDuration() <= 0) {
                    lottieCheckFailed = true;
                } else {
                    lottieCheckComp = comp;
                }
            }
            if (lottieCheckComp == null) return false;
            if (lottieOverlay != null) root.removeView(lottieOverlay);
            final LottieDrawable drawable = new LottieDrawable();
            drawable.setComposition(lottieCheckComp);
            drawable.addValueCallback(new KeyPath("**"),
                    LottieProperty.COLOR_FILTER,
                    new com.airbnb.lottie.value.SimpleLottieValueCallback<
                            android.graphics.ColorFilter>() {
                        @Override public android.graphics.ColorFilter getValue(
                                com.airbnb.lottie.value.LottieFrameInfo<
                                        android.graphics.ColorFilter> info) {
                            return new SimpleColorFilter(ACCENT_DARK);
                        }
                    });
            drawable.setRepeatCount(0);
            // 自绘 View：bounds 跟随自身尺寸，drawable 回调直接重绘，不靠 ImageView 猜
            final View iv = new View(this) {
                @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
                    super.onSizeChanged(w, h, ow, oh);
                    drawable.setBounds(0, 0, w, h);
                }
                @Override protected void onDraw(Canvas canvas) {
                    super.onDraw(canvas);
                    drawable.draw(canvas);
                }
            };
            drawable.setCallback(new android.graphics.drawable.Drawable.Callback() {
                @Override public void invalidateDrawable(
                        android.graphics.drawable.Drawable who) { iv.invalidate(); }
                @Override public void scheduleDrawable(
                        android.graphics.drawable.Drawable who, Runnable what, long when) {
                    handler.postAtTime(what, when);
                }
                @Override public void unscheduleDrawable(
                        android.graphics.drawable.Drawable who, Runnable what) {
                    handler.removeCallbacks(what);
                }
            });
            iv.setClickable(false);
            iv.setFocusable(false);
            FrameLayout.LayoutParams lp =
                    new FrameLayout.LayoutParams(dp(96), dp(96));
            lp.gravity = Gravity.CENTER;
            root.addView(iv, lp);
            lottieOverlay = iv;
            // 挂载布局完成后再播；首帧跳过 trim=0 的空白段，圆弧立刻可见
            iv.post(() -> {
                if (lottieOverlay != iv) return;
                drawable.setBounds(0, 0, iv.getWidth(), iv.getHeight());
                drawable.setProgress(0.18f);
                drawable.playAnimation();
                iv.invalidate();
            });
            // 看门狗：300ms 后进度没推进说明没真播，撤下并回落 toast，不留空块
            handler.postDelayed(() -> {
                if (lottieOverlay == iv && drawable.getProgress() <= 0.19f
                        && !drawable.isAnimating()) {
                    root.removeView(iv);
                    lottieOverlay = null;
                    if (fallback != null) fallback.run();
                }
            }, 300);
            handler.postDelayed(() -> {
                if (lottieOverlay == iv) {
                    iv.animate().alpha(0f).setDuration(180)
                            .withEndAction(() -> {
                                root.removeView(iv);
                                if (lottieOverlay == iv) lottieOverlay = null;
                            }).start();
                }
            }, 820);
            return true;
        } catch (Throwable e) {
            lottieCheckFailed = true;
            if (lottieOverlay != null) { root.removeView(lottieOverlay); lottieOverlay = null; }
            return false;
        }
    }

    /** 保存移出主线程：整库 PBKDF2 310k 派生在主线程跑是保存/删除卡顿的根源。
     *  单线程队列串行写，Vault.save 自带同步与锁定守卫。 */
    void saveQuiet() {
        saveExec.execute(() -> {
            try { vault.save(); }
            catch (Exception e) {
                handler.post(() -> toast("保存失败：" + e.getMessage()));
            }
        });
    }

    // ---------- 离线同步：改动统一 touch，删除改墓碑 ----------
    String deviceId() { return Session.deviceId(this); }
    void touchNewItem(Vault.Item i) {
        SyncCore.touchNew(i, deviceId(), System.currentTimeMillis());
    }
    void touchItem(Vault.Item i) {
        SyncCore.touch(i, deviceId(), System.currentTimeMillis());
    }
    void touchNewFolder(Vault.Folder f) {
        SyncCore.touchNew(f, deviceId(), System.currentTimeMillis());
    }
    void touchFolder(Vault.Folder f) {
        SyncCore.touch(f, deviceId(), System.currentTimeMillis());
    }
    /** 删除条目：头像文件删掉，记录改墓碑保留参与同步防复活。 */
    void deleteItemRecord(Vault.Item i) {
        deleteItemAvatar(i);
        i.deleted = true;
        touchItem(i);
    }

    // ---------- 外观：动态色彩 / 种子色派生整套 tonal ----------
    SharedPreferences appearancePrefs() {
        return getSharedPreferences("appearance", MODE_PRIVATE);
    }
    /** 全新安装默认动态跟随：无保险箱且外观三键全缺失时，落
     *  icon_mode=dynamic + dynamic_color=开，首次设置页/桌面图标/
     *  主界面第一眼就是壁纸色系。老用户（已有保险箱或任一键已存）
     *  一律不写，覆盖安装不重置、不擅自换色。口径见
     *  AppearanceDefaults，harness 断言三种情况。 */
    void seedFreshAppearanceDefaults() {
        try {
            SharedPreferences p = appearancePrefs();
            if (AppearanceDefaults.shouldSeedDynamicDefaults(
                    vault != null && vault.exists(),
                    p.contains("icon_mode"), p.contains("dynamic_color"),
                    p.contains("seed_color"))) {
                p.edit().putString("icon_mode", "dynamic")
                        .putBoolean("dynamic_color", true).commit();
            }
        } catch (Throwable ignored) { }
    }
    boolean dynamicColorOn() {
        return appearancePrefs().getBoolean("dynamic_color", false)
                && Build.VERSION.SDK_INT >= 31;
    }
    /** 菜单栏样式：0=悬浮栏（默认） 1=底部栏（整宽贴底，图标上文字下）。 */
    int navStyle() { return appearancePrefs().getInt("nav_style", 0); }
    /** 显示文字总开关：关=两种菜单栏都只显示图标。默认开。 */
    boolean navShowText() { return appearancePrefs().getBoolean("nav_show_text", true); }
    /** 文字撑开开关：只作用于悬浮栏，且受显示文字总开关管辖；
     *  两开关分别持久化，关显示文字不覆盖撑开的用户选择。 */
    boolean navExpand() { return appearancePrefs().getBoolean("nav_expand", true); }
    boolean navExpandEffective() { return navShowText() && navExpand(); }
    /** 菜单栏显示开关：六项各一个，默认全开。设置始终显示，
     *  否则关掉后无处重新打开；通行密钥关时回到密码页。 */
    static final String[] NAV_SHOW_KEYS = {"nav_show_password",
            "nav_show_totp", "nav_show_passkey", "nav_show_card",
            "nav_show_generator", "nav_show_settings"};
    boolean navTabVisible(int page) {
        if (page == 5) return true;
        return appearancePrefs().getBoolean(NAV_SHOW_KEYS[page], true);
    }
    boolean passkeyTabVisible() { return navTabVisible(2); }
    int[] visibleTabs() {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) if (navTabVisible(i)) out.add(i);
        int[] tabs = new int[out.size()];
        for (int i = 0; i < out.size(); i++) tabs[i] = out.get(i);
        return tabs;
    }
    int navCount() { return visibleTabs().length; }
    int navIndexForTab(int page) {
        int[] tabs = visibleTabs();
        for (int i = 0; i < tabs.length; i++)
            if (tabs[i] == page) return i;
        return 0;
    }
    int tabForNavIndex(int index) {
        int[] tabs = visibleTabs();
        return tabs[Math.max(0, Math.min(index, tabs.length - 1))];
    }
    /** 隐私隐藏账号：默认关。开后密码卡按「隐藏账号时」组显示字段
     *  （默认只显示用户名，用户可在卡片显示里分别控制）、验证卡藏标题
     *  账号段、卡包藏尾号，只是显示层：搜索/复制/编辑照常真值。
     *  隐藏开启可正常截图分享；只关最近任务预览截图，不拦用户截图，
     *  关隐藏恢复预览。 */
    boolean hideAccounts() {
        return appearancePrefs().getBoolean("hide_accounts", false);
    }
    void applyHideAccountsPrivacy() {
        // 明确清掉旧版可能残留的截图拦截标志，保证隐藏开启也能截图分享
        try {
            getWindow().clearFlags(
                    android.view.WindowManager.LayoutParams.FLAG_SECURE);
        } catch (Throwable ignored) { }
        // 最近任务预览保护：API 33+ 关预览截图，低版本安全跳过，不崩
        try {
            if (Build.VERSION.SDK_INT >= 33)
                setRecentsScreenshotEnabled(!hideAccounts());
        } catch (Throwable ignored) { }
    }
    void setHideAccounts(boolean on) {
        appearancePrefs().edit().putBoolean("hide_accounts", on).apply();
        applyHideAccountsPrivacy();
        // 列表页缓存作废，切页回来按新状态重建；当前页由调用方原地刷新
        java.util.Arrays.fill(pageCache, null);
    }
    /** 卡片显示：密码主页卡片字段两组独立开关，分别控制、互不影响。
     *  正常组沿用 card_show_* 键与用户已有选择（默认用户名+账号开、
     *  手机号/网址关）；隐藏组 hide_card_show_* 默认用户名开、
     *  账号/手机号/网址关，与旧版隐藏只显示用户名一致（用户已开的
     *  隐藏组网址等选择按原键保留）。只是显示层，搜索/复制/编辑/
     *  填充照常真值。field 0=用户名 1=账号 2=手机号 3=网址。 */
    static final String[] CARD_SHOW_KEYS =
            {"card_show_title", "card_show_user", "card_show_phone",
                    "card_show_url"};
    static final String[] HIDE_CARD_SHOW_KEYS =
            {"hide_card_show_title", "hide_card_show_user",
                    "hide_card_show_phone", "hide_card_show_url"};
    static final boolean[] CARD_SHOW_DEFAULTS = {true, true, false, false};
    static final boolean[] HIDE_CARD_SHOW_DEFAULTS = {true, false, false, false};
    boolean cardShowField(boolean hideGroup, int field) {
        return appearancePrefs().getBoolean(
                hideGroup ? HIDE_CARD_SHOW_KEYS[field] : CARD_SHOW_KEYS[field],
                hideGroup ? HIDE_CARD_SHOW_DEFAULTS[field]
                        : CARD_SHOW_DEFAULTS[field]);
    }
    String cardDisplaySummary(boolean hideGroup) {
        String[] names = {t("用户名"), t("账号"), t("手机号"), t("网址")};
        StringBuilder sb = new StringBuilder();
        for (int f = 0; f < 4; f++) {
            if (!cardShowField(hideGroup, f)) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(names[f]);
        }
        return sb.toString();
    }
    /** 隐藏账号开关副标题：动态显示隐藏组当前开启项。 */
    String hideAccountsSummary() {
        return t("隐藏时：") + cardDisplaySummary(true);
    }
    /** 写卡片显示开关：hideGroup 选组，
     *  field 0=用户名 1=账号 2=手机号 3=网址。
     *  每组四项不能全关，关本组最后一项拒绝并提示，另一组不受影响。 */
    boolean setCardDisplay(boolean hideGroup, int field, boolean desired) {
        if (!desired) {
            int on = 0;
            for (int f = 0; f < 4; f++)
                if (cardShowField(hideGroup, f)) on++;
            if (on <= 1) {
                toast(t("至少显示一项"));
                return false;
            }
        }
        appearancePrefs().edit().putBoolean(
                hideGroup ? HIDE_CARD_SHOW_KEYS[field]
                        : CARD_SHOW_KEYS[field], desired).apply();
        // 密码/通行密钥页缓存作废，回主页立刻按新设置渲染，不用重启
        pageCache[0] = null; pageCache[2] = null;
        return true;
    }
    /** 验证卡标题显示：隐藏开时去掉账号段，只留服务名/标题前段；
     *  无账号段原样；只剩邮箱则打码。动态码不受影响。 */
    String displayTotpTitle(String title) {
        if (!hideAccounts() || title == null || title.isEmpty()) return title;
        int colon = Math.max(title.indexOf(':'), title.indexOf('：'));
        if (colon > 0 && colon < title.length() - 1)
            return title.substring(0, colon).trim();
        String stripped = title.replaceAll(
                "[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}", "")
                .replaceAll("[()（）\\[\\]【】]", " ")
                .replaceAll("\\s+", " ").trim()
                .replaceAll("^[\\s:：/|\\-]+|[\\s:：/|\\-]+$", "");
        return stripped.isEmpty() ? "•••" : stripped;
    }
    int bottomBarHeightDp() { return navShowText() ? 78 : 62; }
    /** 菜单栏动态适配：以 400dp 屏宽为基准，缩放 0.82–1.18，
     *  大屏胶囊更宽图标更大气，小屏自动收窄保可见项均分不挤。 */
    float navScale() {
        return Math.max(0.82f, Math.min(1.18f, screenWidthDp() / 400f));
    }
    int bottomCapsuleDp() {
        int w = Math.round(80 * navScale());
        int cellCap = (int) (screenWidthDp() / navCount()) - 10;
        return Math.max(44, Math.min(Math.min(w, 92), Math.max(44, cellCap)));
    }
    int navIconDp(boolean pureIcon) {
        return pureIcon ? Math.max(23, Math.min(30, Math.round(27 * navScale())))
                : Math.max(21, Math.min(27, Math.round(24 * navScale())));
    }
    float lastNavWidthDp = 0;
    /** 悬浮栏动态几何求解：图标走 0.82–1.18 屏宽缩放，标签槽按当前
     *  语言/字体实测；整栏放不下时先收单元格左右留白，再收标签槽，
     *  保证当前可见项与选中色块都不溢出栏外。建栏时算一次并存下，
     *  栏宽、单元格、指示器、落点共用同一份结果。 */
    void updateNavGeometry() {
        boolean bottom = navStyle() == 1;
        boolean expand = navExpandEffective();
        navIconCurrentDp = navIconDp(bottom ? !navShowText() : !expand);
        navCellPadDp = 10;
        navLabelSlotCurrentDp = expand ? navLabelSlotDp() : 0;
        if (bottom) return;
        int maxBarW = Math.max(160, (int) screenWidthDp() - 24);
        int contentW = maxBarW - 16;
        int count = navCount();
        int desired = count * (navIconCurrentDp + 28)
                + navLabelSlotCurrentDp;
        if (desired > contentW) {
            int pad = (contentW - navLabelSlotCurrentDp
                    - count * navIconCurrentDp) / (count * 2);
            if (pad < 6) {
                pad = 6;
                navLabelSlotCurrentDp = Math.max(0,
                        contentW - count * (navIconCurrentDp + 12));
            }
            navCellPadDp = Math.max(6, Math.min(10, pad));
        }
    }
    int floatingNavBarWidthDp() {
        int w = navCount() * (navIconCurrentDp + navCellPadDp * 2)
                + navLabelSlotDpFor(tab) + 16;
        return Math.min(w, Math.max(160, (int) screenWidthDp() - 24));
    }
    /** 色块左右呼吸：常规 10dp（纯图标宽=高成近圆），窄屏随单元格
     *  留白收窄，色块始终留在本项槽位内不压相邻图标。 */
    int indicatorPadDp() {
        return Math.max(4, Math.min(10, navCellPadDp - 4));
    }
    /** 内容区底部预留：滚动视口停在菜单栏上方，渐变在栏上方完成。 */
    int navReserveDp() { return navStyle() == 1 ? bottomBarHeightDp() : 86; }
    /** 深色模式：system（默认跟随系统）/ light / dark，持久化。 */
    String darkModeChoice() {
        return appearancePrefs().getString("dark_mode", "system");
    }
    boolean isDarkTheme() {
        String c = darkModeChoice();
        if ("dark".equals(c)) return true;
        if ("light".equals(c)) return false;
        int night = getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return night == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }
    /** 当前种子色：动态色开且系统支持时取壁纸 accent，否则用所选种子（搬 m3）。 */
    int seedColor() {
        if (dynamicColorOn()) {
            try { return getColor(android.R.color.system_accent1_500); }
            catch (Throwable ignored) { }
        }
        return appearancePrefs().getInt("seed_color", DEFAULT_SEED);
    }
    static int hsvC(float h, float sat, float val) {
        return Color.HSVToColor(new float[]{h, sat, val});
    }
    /** 种子色派生整套配色。主色明度钳定深档，白字永远可读；
     *  默认种子且非动态时用原版精确配色，不动 Jamie 已确认的青绿。 */
    void applyTheme() {
        int seed = seedColor();
        boolean dark = isDarkTheme();
        if (!dark && !dynamicColorOn() && seed == DEFAULT_SEED) {
            BG = 0xFFF9FAF7; CARD = 0xFFDFEAE3; CARD2 = 0xFFEBF1ED;
            INK = 0xFF1B2420; SUB = 0xFF5B6660; ACCENT = 0xFF0E6B57;
            ACCENT_SOFT = 0xFFD3E8DC; BAR = 0xFFEEF3F0;
            ACCENT_DARK = 0xFF0A5243; OUTLINE = 0xFFB7C6BC;
            SURFACE = WHITE; DANGER = 0xFFA33B32; DANGER_SOFT = 0xFFF6E3DF;
        } else {
            float[] hsv = new float[3];
            Color.colorToHSV(seed, hsv);
            float h = hsv[0];
            if (dark) {
                // 深色 tonal：深灰带主题色相，卡片深一档，选中色提亮保证可读
                float sat = Math.max(0.45f, Math.min(0.70f, hsv[1]));
                BG = hsvC(h, 0.18f, 0.10f);
                CARD = hsvC(h, 0.16f, 0.17f);
                CARD2 = hsvC(h, 0.14f, 0.20f);
                SURFACE = hsvC(h, 0.12f, 0.22f);
                INK = hsvC(h, 0.08f, 0.93f);
                SUB = hsvC(h, 0.08f, 0.68f);
                ACCENT = hsvC(h, sat, 0.48f);
                ACCENT_DARK = hsvC(h, 0.55f, 0.78f);
                ACCENT_SOFT = hsvC(h, 0.35f, 0.30f);
                BAR = hsvC(h, 0.16f, 0.15f);
                OUTLINE = hsvC(h, 0.12f, 0.38f);
                DANGER = 0xFFF2B8B5; DANGER_SOFT = hsvC(4f, 0.35f, 0.22f);
            } else {
                float sat = Math.max(0.38f, Math.min(0.72f, hsv[1]));
                // 色阶收克制：栏底接近页面底只深一档，胶囊软色浅一档，未选灰
                BG = hsvC(h, 0.035f, 0.985f);
                CARD = hsvC(h, 0.12f, 0.93f);
                CARD2 = hsvC(h, 0.06f, 0.95f);
                SURFACE = WHITE;
                INK = hsvC(h, 0.18f, 0.14f);
                SUB = hsvC(h, 0.08f, 0.40f);
                ACCENT = hsvC(h, sat, 0.40f);
                ACCENT_DARK = hsvC(h, sat, 0.30f);
                ACCENT_SOFT = hsvC(h, 0.20f, 0.91f);
                BAR = hsvC(h, 0.055f, 0.955f);
                OUTLINE = hsvC(h, 0.10f, 0.72f);
                DANGER = 0xFFA33B32; DANGER_SOFT = 0xFFF6E3DF;
            }
        }
        syncSystemBars();
        if (root != null) root.setBackgroundColor(BG);
    }
    /** 系统栏底色同步（v1.6 回退 edge-to-edge 后的铺底方案）：
     *  不开 edge-to-edge，窗口回到 v1.4 模式；底部栏样式时把系统导航栏
     *  底色设为栏的 BAR 色，手势区与栏同色连成一片、小白条落在同色上，
     *  视觉铺底；悬浮栏/解锁页设为页面 BG。随主题/动态色彩同步。 */
    void syncSystemBars() {
        try {
            int barBg = lockShowing && lockBgColor != 0 ? lockBgColor : BG;
            getWindow().setStatusBarColor(barBg);
            // 大统一：只有主界面底部栏样式导航区=BAR；子页/悬浮栏/解锁=页面底连成一片
            getWindow().setNavigationBarColor(
                    !lockShowing && !overlayShowing && navStyle() == 1 ? BAR : barBg);
            if (Build.VERSION.SDK_INT >= 29)
                getWindow().setNavigationBarContrastEnforced(false);
            View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (isDarkTheme()) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        } catch (Throwable ignored) { }
    }


    // ---------- 桌面图标颜色：activity-alias 预置色档切换 ----------
    /** 图标模式：dynamic 跟随动态色彩 / custom 跟随自选颜色 / manual 手动选色。 */
    String iconMode() { return appearancePrefs().getString("icon_mode", "manual"); }
    int iconIndex() {
        int i = appearancePrefs().getInt("icon_index", 0);
        return i >= 0 && i < ICON_COLORS.length ? i : 0;
    }
    /** 跟随来源色：dynamic 取壁纸 accent，custom 取调色盘/自定义种子色。 */
    int iconSourceColor(String mode) {
        if ("dynamic".equals(mode) && Build.VERSION.SDK_INT >= 31) {
            try { return getColor(android.R.color.system_accent1_500); }
            catch (Throwable ignored) { }
        }
        return appearancePrefs().getInt("seed_color", DEFAULT_SEED);
    }
    /** 任意色映射最接近色档：色相为主，饱和/明度为辅；低饱和归灰蓝。 */
    int nearestIconIndex(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[1] < 0.12f) return ICON_COLORS.length - 1;
        int best = 0; double bestScore = Double.MAX_VALUE;
        for (int i = 0; i < ICON_COLORS.length; i++) {
            float[] o = new float[3];
            Color.colorToHSV(ICON_COLORS[i], o);
            double dh = Math.abs(hsv[0] - o[0]) % 360;
            if (dh > 180) dh = 360 - dh;
            double score = dh / 180.0 + Math.abs(hsv[1] - o[1]) * 0.5
                    + Math.abs(hsv[2] - o[2]) * 0.3;
            if (score < bestScore) { bestScore = score; best = i; }
        }
        return best;
    }
    /** 应用色档到桌面图标：先启用新入口组件再禁用其余，DONT_KILL_APP
     *  不杀进程、不丢数据，桌面快捷方式保留（启动器原地换图标）。
     *  入口是真实 activity 子类，系统层图标（splash/指纹框/最近任务）
     *  随当前色档，不再回落 application 的默认青绿。 */
    boolean applyIconIndex(int index, boolean feedback) {
        try {
            PackageManager pm = getPackageManager();
            String pkg = getPackageName();
            pm.setComponentEnabledSetting(new ComponentName(pkg, pkg + "." + ICON_ALIASES[index]),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            for (int i = 0; i < ICON_ALIASES.length; i++) {
                if (i == index) continue;
                pm.setComponentEnabledSetting(new ComponentName(pkg, pkg + "." + ICON_ALIASES[i]),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP);
            }
            appearancePrefs().edit().putInt("icon_index", index).apply();
            updateTaskIcon(index);
            syncDynamicShortcut(index);
            if (feedback) toast("图标已应用");
            return true;
        } catch (Throwable e) {
            if (feedback) toast("图标应用失败");
            return false;
        }
    }
    /** 最近任务图标随当前色档：把色档 adaptive icon 渲染成位图喂
     *  TaskDescription，不再显示 application 的默认青绿。 */
    void updateTaskIcon(int index) {
        try {
            android.graphics.drawable.Drawable d = getDrawable(ICON_MIPMAPS[index]);
            Bitmap bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bmp);
            d.setBounds(0, 0, 192, 192);
            d.draw(cv);
            setTaskDescription(new android.app.ActivityManager.TaskDescription(
                    "Keyo", bmp, ICON_COLORS[index]));
        } catch (Throwable ignored) { }
    }
    /** 启动自愈：恰好当前色档入口启用、其余禁用。覆盖安装时组件由
     *  alias 变真实 activity，若系统重置了启用状态，这里按保存的
     *  icon_index 重新落定，不把入口锁死在默认青绿。 */
    void ensureIconComponent() {
        try {
            PackageManager pm = getPackageManager();
            String pkg = getPackageName();
            int cur = iconIndex();
            for (int i = 0; i < ICON_ALIASES.length; i++) {
                int state = pm.getComponentEnabledSetting(
                        new ComponentName(pkg, pkg + "." + ICON_ALIASES[i]));
                boolean enabled = state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && i == 0);
                if (enabled != (i == cur)) { applyIconIndex(cur, false); return; }
            }
        } catch (Throwable ignored) { }
    }
    /** 动态快捷方式同步当前色档图标/入口，促使启动器刷新 Keyo
     *  图标缓存；已固定到桌面的旧快捷方式图标由启动器缓存，
     *  应用侧无法强制改写（需删掉重拖），这里不假装能改。 */
    void syncDynamicShortcut(int index) {
        try {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm == null) return;
            Intent it = new Intent(Intent.ACTION_MAIN);
            it.setComponent(new ComponentName(getPackageName(),
                    getPackageName() + "." + ICON_ALIASES[index]));
            it.addCategory(Intent.CATEGORY_LAUNCHER);
            ShortcutInfo info = new ShortcutInfo.Builder(this, "open_keyo")
                    .setShortLabel("Keyo")
                    .setLongLabel("Keyo")
                    .setIcon(Icon.createWithResource(this, ICON_MIPMAPS[index]))
                    .setIntent(it)
                    .setRank(0)
                    .build();
            sm.setDynamicShortcuts(java.util.Collections.singletonList(info));
        } catch (Throwable ignored) { }
    }
    /** 旧桌面快捷方式可能仍指向早期 MainActivity 入口：非自动填充
     *  拉起时重定向到当前色档组件再 finish，splash/最近任务/指纹框
     *  都走色档。自动填充鉴权 Intent 带 af_mode，必须留在原
     *  activity 返回结果，不重定向。 */
    boolean redirectLegacyEntryIfNeeded() {
        try {
            if (!getComponentName().getClassName()
                    .equals(getPackageName() + ".MainActivity")) return false;
            Intent src = getIntent();
            if (src != null && src.hasExtra("af_mode")) return false;
            int idx = effectiveIconIndex();
            ensureIconComponent();
            Intent it = new Intent(Intent.ACTION_MAIN);
            it.setComponent(new ComponentName(getPackageName(),
                    getPackageName() + "." + ICON_ALIASES[idx]));
            it.addCategory(Intent.CATEGORY_LAUNCHER);
            if (src != null && src.getExtras() != null)
                it.putExtras(src.getExtras());
            // 验证器链接进门重定向到色档组件：data 不随 extras 走，
            // 单独带过去，色档 activity 的 onCreate/onNewIntent 接住
            String otp = otpLinkOf(src);
            if (!otp.isEmpty()) it.putExtra("otp_link", otp);
            startActivity(it);
            finish();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
    /** 跟随模式自动重新应用最接近色档（换色/开启动态/壁纸变后启动时）。 */
    void syncFollowIcon(boolean feedbackIfChanged) {
        String mode = iconMode();
        if ("manual".equals(mode)) return;
        int idx = nearestIconIndex(iconSourceColor(mode));
        if (idx != iconIndex() && applyIconIndex(idx, false) && feedbackIfChanged)
            toast("图标已跟随应用");
    }
    /** 单一有效图标色来源：跟随模式先同步色档，再取桌面图标实际色。
     *  解锁页、图标预览、指纹框 overlay 都读这一份，不再各算各的。 */
    int effectiveIconIndex() {
        syncFollowIcon(false);
        return iconIndex();
    }
    int effectiveIconColor() { return ICON_COLORS[effectiveIconIndex()]; }
    /** 指纹框（开启/改密同步/解锁三处共用）主题：弹框前先按有效
     *  色档自愈入口组件并同步最近任务图标，再取同色 overlay。
     *  调用方传 this（当前色档 activity），Bio 内 ContextThemeWrapper
     *  包到 Builder；系统框图标若取 application 图标则应用侧改不了，
     *  能保证的是运行 activity 色档图标 + 主题 accent 同色。 */
    int bioThemeResId() {
        int idx = effectiveIconIndex();
        ensureIconComponent();
        updateTaskIcon(idx);
        return BIO_OVERLAYS[idx];
    }
    /** 指纹框 logo 位图：当前色档图标渲染图，Bio 反射无害尝试
     *  setLogoBitmap（特权权限 API，拒绝则回落 application 动态色图标）。 */
    Bitmap bioLogoBitmap() {
        try {
            android.graphics.drawable.Drawable d =
                    getDrawable(ICON_MIPMAPS[effectiveIconIndex()]);
            Bitmap bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bmp);
            d.setBounds(0, 0, 192, 192);
            d.draw(cv);
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }
    /** 外观图标板块状态原地刷新：预览/模式勾选/色点选中/状态文案同一份状态。 */
    void updateIconSection() {
        if (iconPreviewImage == null) return;
        String mode = iconMode();
        int idx = effectiveIconIndex();
        iconPreviewImage.setColorFilter(ICON_COLORS[idx]);
        String[] modes = {"dynamic", "custom", "manual"};
        for (int i = 0; i < 3; i++) {
            boolean sel = modes[i].equals(mode);
            if (iconModeRows[i] != null)
                iconModeRows[i].setBackground(round(sel ? ACCENT_SOFT : CARD2, 16));
            if (iconModeChecks[i] != null) {
                iconModeChecks[i].setText(sel ? "✓" : "");
                iconModeChecks[i].setBackground(sel ? round(ACCENT, 14)
                        : roundStroke(0x00000000, 14, OUTLINE));
            }
        }
        for (int i = 0; i < iconDotViews.length; i++) {
            if (iconDotViews[i] == null) continue;
            boolean sel = i == idx;
            iconDotViews[i].setBackground(sel
                    ? roundStroke(ICON_COLORS[i], 22, INK)
                    : round(ICON_COLORS[i], 22));
            if (iconDotViews[i].getChildCount() > 0)
                iconDotViews[i].getChildAt(0).setVisibility(sel ? View.VISIBLE : View.GONE);
        }
        if (iconStatusText != null) {
            String modeName = "dynamic".equals(mode) ? t("跟随动态色彩")
                    : "custom".equals(mode) ? t("跟随自选颜色") : t("手动选色");
            iconStatusText.setText(t("当前") + "：" + modeName + " · "
                    + t(ICON_COLOR_NAMES[idx]));
        }
    }
    /** 外观「图标」板块：白底猫耳钥匙标预览 + 三模式 + 手动色点，点选即应用。 */
    View iconSection() {
        LinearLayout card = col();
        card.setBackground(round(CARD2, 20));
        card.setPadding(dp(16), dp(16), dp(16), dp(14));
        LinearLayout head = row();
        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(roundStroke(WHITE, 18, OUTLINE));
        iconPreviewImage = icon(R.drawable.ic_keyo_mark, effectiveIconColor(), 44);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(dp(44), dp(44));
        ip.gravity = Gravity.CENTER;
        preview.addView(iconPreviewImage, ip);
        head.addView(preview, lp(dp(64), dp(64)));
        LinearLayout texts = col();
        texts.addView(tv(t("图标"), 16, INK, true));
        iconStatusText = tv("", 13, SUB, false);
        texts.addView(iconStatusText, lpM(-2, -2, 0, 2, 0, 0));
        head.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams()).setMargins(dp(14), 0, 0, 0);
        card.addView(head);
        String[] modes = {"dynamic", "custom", "manual"};
        String[] titles = {t("跟随动态色彩"), t("跟随自选颜色"), t("手动选色")};
        String[] subs = {t("取壁纸颜色最接近色档"), t("取调色盘颜色最接近色档"),
                t("点下方色点即应用")};
        for (int i = 0; i < 3; i++) {
            final String mode = modes[i];
            LinearLayout r = row();
            r.setPadding(dp(14), dp(10), dp(12), dp(10));
            r.setMinimumHeight(dp(56));
            r.setContentDescription(titles[i]);
            LinearLayout mt = col();
            mt.addView(tv(titles[i], 15, INK, true));
            mt.addView(tv(subs[i], 12, SUB, false), lpM(-2, -2, 0, 1, 0, 0));
            r.addView(mt, new LinearLayout.LayoutParams(0, -2, 1));
            TextView check = checkCircle(mode.equals(iconMode()), false);
            r.addView(check, lp(dp(30), dp(30)));
            iconModeRows[i] = r;
            iconModeChecks[i] = check;
            r.setOnClickListener(v -> {
                appearancePrefs().edit().putString("icon_mode", mode).apply();
                if ("manual".equals(mode)) applyIconIndex(iconIndex(), true);
                else {
                    int idx = nearestIconIndex(iconSourceColor(mode));
                    applyIconIndex(idx, true);
                }
                updateIconSection();
            });
            card.addView(r, lpM(-1, -2, 0, i == 0 ? 14 : 0, 0, 3));
        }
        // 手动色点：两行六列，点选即应用并切手动模式
        for (int rowI = 0; rowI < 2; rowI++) {
            LinearLayout dots = row();
            for (int colI = 0; colI < 6; colI++) {
                final int idx = rowI * 6 + colI;
                FrameLayout dot = new FrameLayout(this);
                dot.setContentDescription(t(ICON_COLOR_NAMES[idx]));
                TextView tick = tv("✓", 17, WHITE, true);
                tick.setGravity(Gravity.CENTER);
                dot.addView(tick, new FrameLayout.LayoutParams(-1, -1));
                dot.setOnClickListener(v -> {
                    appearancePrefs().edit().putString("icon_mode", "manual").apply();
                    applyIconIndex(idx, true);
                    updateIconSection();
                });
                iconDotViews[idx] = dot;
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(44), 1);
                if (colI > 0) dlp.setMargins(dp(8), 0, 0, 0);
                dots.addView(dot, dlp);
            }
            card.addView(dots, lpM(-1, -2, 0, rowI == 0 ? 10 : 0, 0, rowI == 0 ? 8 : 0));
        }
        TextView note = tv(t("任意色自动取最接近色档；开系统主题图标时跟壁纸"),
                12, SUB, false);
        note.setPadding(dp(2), dp(10), dp(2), 0);
        card.addView(note);
        updateIconSection();
        return card;
    }

    /** 换色即时生效不重启：清页面缓存重建当前界面（一次，不在拖动中反复触发）。 */
    void refreshAppearance(boolean reopenAppearance) {
        syncFollowIcon(true);
        applyTheme();
        java.util.Arrays.fill(pageCache, null);
        if (lockShowing) { captureLockDraft(); showLock(); return; }
        mainFrame = null;
        showMain();
        if (reopenAppearance) appearancePage();
    }

    // ---------- 解锁方式（主密码登录 / 指纹解锁两个独立开关，选择权给用户） ----------
    SharedPreferences unlockPrefs() {
        return getSharedPreferences("unlock", MODE_PRIVATE);
    }
    boolean bioEnabled() {
        return unlockPrefs().getBoolean("bio", false)
                && !unlockPrefs().getString("bio_ct", "").isEmpty();
    }
    /** 主密码登录开关：关=解锁页不显示主密码，只走指纹。默认开。 */
    boolean pwLoginEnabled() {
        return unlockPrefs().getBoolean("pw_login", true);
    }
    void setPwLogin(boolean on) {
        unlockPrefs().edit().putBoolean("pw_login", on).apply();
    }
    /** 指纹已确认失效（密钥失效/解出非现主密码）；仅指纹时解锁页如实呈现无可用方式。 */
    boolean bioDead() {
        return bioEnabled() && unlockPrefs().getBoolean("bio_dead", false);
    }
    void setBioDead() {
        unlockPrefs().edit().putBoolean("bio_dead", true).apply();
    }
    /** 指纹不可用原因；空串=可用。 */
    String bioUnavailableReason() {
        if (Build.VERSION.SDK_INT < 28) return t("系统版本太低，需 Android 9 以上");
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                // BiometricManager API 29+，反射调用免低版本类加载问题
                Class<?> bmCls = Class.forName("android.hardware.biometrics.BiometricManager");
                Object bm = getSystemService(bmCls);
                int r = (Integer) bmCls.getMethod("canAuthenticate").invoke(bm);
                if (r == 0) return ""; // BIOMETRIC_SUCCESS
                if (r == 15) return t("还没录入指纹，去系统设置录入后可用");
                if (r == 11) return t("这台设备没有指纹硬件");
                return t("指纹暂不可用");
            }
            FingerprintManager fm = (FingerprintManager)
                    getSystemService(Context.FINGERPRINT_SERVICE);
            if (fm == null || !fm.isHardwareDetected()) return t("这台设备没有指纹硬件");
            if (!fm.hasEnrolledFingerprints()) return t("还没录入指纹，去系统设置录入后可用");
        } catch (Exception e) {
            return t("指纹不可用");
        }
        return "";
    }
    void disableBio() {
        unlockPrefs().edit().putBoolean("bio", false).putBoolean("bio_dead", false)
                .remove("bio_iv").remove("bio_ct").apply();
        if (Build.VERSION.SDK_INT >= 28) Bio.deleteKey();
    }
    /** 关指纹并保证至少一种可用：主密码登录关着时先自动恢复。返回是否恢复了主密码。 */
    boolean disableBioRestoringPw() {
        boolean restore = !pwLoginEnabled();
        if (restore) setPwLogin(true);
        disableBio();
        return restore;
    }
    void enableBioStored(String iv, String ct) {
        unlockPrefs().edit().putBoolean("bio", true).putBoolean("bio_dead", false)
                .putString("bio_iv", iv).putString("bio_ct", ct).apply();
    }
    String unlockMethodLabel() {
        if (bioEnabled() && pwLoginEnabled()) return t("指纹 + 主密码");
        if (bioEnabled()) return t("指纹");
        return t("主密码");
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // 启动先同步隐私状态：可截图，最近任务预览按隐藏开关
        applyHideAccountsPrivacy();
        // 最近任务标题同步 Keyo（旧任务卡片可能需划掉重开才刷新）
        try { setTaskDescription(new android.app.ActivityManager.TaskDescription("Keyo")); }
        catch (Throwable ignored) { }
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                java.io.FileWriter w = new java.io.FileWriter(
                        new File(getFilesDir(), "crash.log"), true);
                w.write(e.toString() + "\n");
                for (StackTraceElement s : e.getStackTrace()) w.write("  " + s + "\n");
                w.close();
            } catch (Exception ignored) {}
            System.exit(1);
        });
        // 启动兜底：root 先挂载，任一非关键初始化失败不许白屏卡死
        root = new FrameLayout(this);
        // Keyo 自己应用内绝不弹自动填充选择器：根布局统一关，覆盖全部输入框
        root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        try { root.setBackgroundColor(BG); } catch (Throwable ignored) { }
        setContentView(root);
        try {
            vault = Session.vault(this);
            loadGenPrefs();
            // 新装先落动态跟随默认，再同步图标色档/主题/首次页同色
            seedFreshAppearanceDefaults();
            syncFollowIcon(false);
            ensureIconComponent();
            updateTaskIcon(iconIndex());
            syncDynamicShortcut(iconIndex());
            if (redirectLegacyEntryIfNeeded()) return;
            applyTheme();
            root.setBackgroundColor(BG);
            handleAfIntent(getIntent());
            handleOtpIntent(getIntent());
            if (!afMode.isEmpty() && Session.isUnlocked()) afterAfUnlock();
            else if (Session.isUnlocked() && afMode.isEmpty()) {
                showMain();
                consumePendingOtpLink();
            }
            else showLock();
        } catch (Throwable e) {
            try {
                java.io.FileWriter w = new java.io.FileWriter(
                        new File(getFilesDir(), "crash.log"), true);
                w.write("onCreate fallback: " + e + "\n");
                for (StackTraceElement el : e.getStackTrace())
                    w.write("  " + el + "\n");
                w.close();
            } catch (Throwable ignored) { }
            try {
                if (vault == null) vault = Session.vault(this);
                seedFreshAppearanceDefaults();
                syncFollowIcon(false);
                applyTheme();
                showLock();
            } catch (Throwable e2) {
                root.removeAllViews();
                TextView tv = new TextView(this);
                tv.setText("Keyo");
                fontSize(tv, 22);
                tv.setGravity(Gravity.CENTER);
                root.addView(tv, new FrameLayout.LayoutParams(-1, -1));
            }
        }
    }

    /** v1.6：edge-to-edge 已整套回退（v1.5 启动白屏），inset 恒 0，
     *  底部栏铺底改由 syncSystemBars 把导航栏底色设为 BAR 实现。 */
    int effNavInset() { return 0; }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleAfIntent(intent);
        handleOtpIntent(intent);
        if (!afMode.isEmpty()) {
            if (Session.isUnlocked()) afterAfUnlock();
            else showLock();
        } else if (!pendingOtpLink.isEmpty()) {
            // 已在前台点链接进来：解锁着直接进确认导入，
            // 锁着先回解锁页，解锁成功再消费，不丢链接
            if (Session.isUnlocked() && !lockShowing) consumePendingOtpLink();
            else showLock();
        }
    }

    /** 从 Intent 里取验证器链接：外部 VIEW 的 data，或重定向带过来的
     *  otp_link extra。只认 otpauth / otpauth-migration 两种协议，
     *  其余一律空串，不把任意链接当验证器导入。 */
    static String otpLinkOf(Intent it) {
        if (it == null) return "";
        String extra = it.getStringExtra("otp_link");
        if (extra != null && isOtpLink(extra)) return extra.trim();
        android.net.Uri data = it.getData();
        if (data != null) {
            String scheme = data.getScheme();
            if ("otpauth".equalsIgnoreCase(scheme)
                    || "otpauth-migration".equalsIgnoreCase(scheme))
                return data.toString();
        }
        return "";
    }

    static boolean isOtpLink(String s) {
        return Totp.isOtpLink(s);
    }

    void handleOtpIntent(Intent it) {
        String link = otpLinkOf(it);
        if (!link.isEmpty()) {
            pendingOtpLink = link;
            Session.takeOtpLink(); // 新链接优先，旧暂存作废
        } else if (pendingOtpLink.isEmpty()) {
            // 自动填充先行暂存的链接：普通打开时取回，不静默丢
            pendingOtpLink = Session.takeOtpLink();
        }
    }

    /** 自动填充鉴权/保存页结束要 finish 回原 app：待导入链接先暂存
     *  进程内存，下次普通打开 Keyo 再确认导入，不被填充流程吞掉。 */
    @Override public void finish() {
        if (!afMode.isEmpty() && !pendingOtpLink.isEmpty())
            Session.stashOtpLink(pendingOtpLink);
        super.finish();
    }

    /** 消费待导入的验证器链接：与扫码/图片识别同一条链——单条进
     *  预填确认页（保存才落库），迁移码进批量确认弹窗，已存在/
     *  无密钥/HOTP 各有明示。先切验证页再导入，返回落在验证页。 */
    void consumePendingOtpLink() {
        if (pendingOtpLink.isEmpty() || !Session.isUnlocked()) return;
        String link = pendingOtpLink;
        pendingOtpLink = "";
        // 外部链接不劫持进行中的失效重新绑定
        pendingRebindBox = null;
        pendingRebindId = null;
        pendingRebindSelf = null;
        dismissConfirm(); // 关掉可能开着的旧弹窗并停其 tick，不叠窗
        tab = 1;
        showMain();
        handleQrText(link, null);
    }

    void handleAfIntent(Intent it) {
        afMode = "";
        afFields = null;
        if (it == null) return;
        String mode = it.getStringExtra("af_mode");
        if (mode == null) return;
        afMode = mode;
        afFields = new PassvaultAutofillService.Fields();
        afFields.userId = it.getParcelableExtra("af_user_id");
        afFields.passId = it.getParcelableExtra("af_pass_id");
        afFields.phoneId = it.getParcelableExtra("af_phone_id");
        afFields.userValue = it.getStringExtra("af_user") == null ? "" : it.getStringExtra("af_user");
        afFields.phoneValue = it.getStringExtra("af_phone") == null ? "" : it.getStringExtra("af_phone");
        afFields.passValue = it.getStringExtra("af_pass") == null ? "" : it.getStringExtra("af_pass");
        afFields.domain = it.getStringExtra("af_domain") == null ? "" : it.getStringExtra("af_domain");
        afFields.pkg = it.getStringExtra("af_pkg") == null ? "" : it.getStringExtra("af_pkg");
    }

    /** 解锁成功统一入口：记会话；自动填充模式走鉴权返回/保存确认，否则进主页。 */
    void onUnlocked() {
        Session.markUnlocked();
        // 自愈：普通记录被误标凭证/类型异常导致不显示，解锁即恢复
        if (ExportRecord.healMislabelled(vault.items,
                vault.exportRecordId) > 0) {
            java.util.Arrays.fill(pageCache, null);
            saveQuiet();
        }
        migratePickedCredential();
        if (!afMode.isEmpty()) afterAfUnlock();
        else if (!pendingOtpLink.isEmpty()) {
            // 点验证器链接进来：解锁成功直接进确认导入，
            // 不播成功 Lottie 免得悬浮勾选挡确认页
            consumePendingOtpLink();
        } else {
            showMain();
            // 解锁成功 Lottie 勾选悬浮反馈，不延迟进主页、不挡操作
            showSuccessLottie();
        }
    }

    void afterAfUnlock() {
        lockShowing = false;
        if ("save".equals(afMode)) { afSavePage(); return; }
        java.util.List<Integer> matched = AutofillMatch.matchedIndexes(
                vault.items, afFields.domain, afFields.pkg);
        if (!matched.isEmpty()) {
            Intent data = new Intent();
            data.putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT,
                    PassvaultAutofillService.buildResponse(this, afFields, vault, matched));
            setResult(RESULT_OK, data);
            finish();
        } else {
            afPickPage();
        }
    }

    /** 无命中时手动挑一条填充。 */
    void afPickPage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(tv(t("选择要填充的条目"), 26, INK, true));
        String target = !afFields.domain.isEmpty() ? afFields.domain : afFields.pkg;
        if (!target.isEmpty())
            c.addView(tv(target + t(" 没有匹配条目"), 13, SUB, false), lpM(-2, -2, 0, 6, 0, 0));
        EditText search = input("搜索标题 / 账号", false);
        search.setBackground(round(CARD2, 16));
        c.addView(search, lpM(-1, dp(54), 0, 18, 0, 6));
        LinearLayout list = col();
        c.addView(list);
        Runnable rebuild = () -> {
            list.removeAllViews();
            String q = search.getText().toString().trim().toLowerCase();
            boolean any = false;
            for (Vault.Item i : vault.items) {
                if (i.deleted || !"login".equals(i.type)) continue;
                if (ExportRecord.isHiddenCredential(i)) continue;
                if (!q.isEmpty() && !i.title.toLowerCase().contains(q)
                        && !i.user.toLowerCase().contains(q)
                        && !(i.phone == null ? "" : i.phone).contains(q)) continue;
                any = true;
                LinearLayout card = col();
                card.setBackground(round(CARD2, 20));
                card.setPadding(dp(20), dp(16), dp(20), dp(16));
                card.addView(tv(i.title.isEmpty() ? t("（无标题）") : i.title, 16, INK, true));
                if (!i.user.isEmpty()) card.addView(tv(i.user, 13, SUB, false));
                final Vault.Item fi = i;
                card.setOnClickListener(v -> {
                    Intent data = new Intent();
                    data.putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT,
                            PassvaultAutofillService.singleResponse(this, afFields, fi));
                    setResult(RESULT_OK, data);
                    finish();
                });
                LinearLayout wrap = col();
                wrap.addView(card, lpM(-1, -2, 0, 10, 0, 0));
                list.addView(wrap);
            }
            // 无条目留白
        };
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
            public void onTextChanged(CharSequence s, int a, int b, int n) { rebuild.run(); }
            public void afterTextChanged(Editable s) {}
        });
        rebuild.run();
        TextView cancel = pillButton(t("取消"), CARD2, ACCENT);
        cancel.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
        c.addView(cancel, lpM(-1, dp(52), 0, 20, 0, 0));
        overlay(c);
    }

    /** 自动填充保存确认：标题可改，保存真落库去重。 */
    void afSavePage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(tv(t("保存到 Keyo"), 26, INK, true));
        EditText title = field(c, t("标题"),
                PassvaultAutofillService.defaultTitle(this, afFields), false);
        EditText user = field(c, t("账号"), afFields.userValue, false);
        EditText phone = field(c, t("手机号（可空）"), afFields.phoneValue, false);
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        TextView save = pillButton(t("保存"), ACCENT, WHITE);
        save.setOnClickListener(v -> {
            afFields.userValue = user.getText().toString().trim();
            afFields.phoneValue = phone.getText().toString().trim();
            boolean wrote = PassvaultAutofillService.saveLogin(this, vault,
                    afFields, title.getText().toString());
            saveQuiet();
            toast(wrote ? t("已保存到 Keyo") : t("已存在，未重复保存"));
            finish();
        });
        c.addView(save, lpM(-1, dp(56), 0, 24, 0, 0));
        TextView cancel = pillButton(t("取消"), CARD2, ACCENT);
        cancel.setOnClickListener(v -> finish());
        c.addView(cancel, lpM(-1, dp(52), 0, 12, 0, 0));
        overlay(c);
    }

    @Override protected void onPause() {
        super.onPause();
        stopTotpTick();
    }

    @Override protected void onDestroy() {
        if (syncPage != null) syncPage.cancelForExit();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (lockShowing) {
            // 壁纸动态色在后台变了：回解锁页先同步图标色档，变了才重建换色，
            // 主密码输入/光标/焦点保留；没变不动界面（指纹框取消回来不闪）
            int before = lockIconColorApplied;
            syncFollowIcon(false);
            if (before != 0 && ICON_COLORS[iconIndex()] != before) {
                captureLockDraft();
                showLock();
                return;
            }
        }
        if (permissionsPageOpen && !lockShowing) permissionsPage();
        // 从系统设置启用/停用通行密钥回来，状态立刻刷新，不吃旧缓存
        if (!lockShowing && tab == 2) refreshPasskeyListOnly();
        pageCache[5] = null;
        if (!lockShowing && tab == 1 && mainFrame != null
                && root.getChildCount() > 0 && root.getChildAt(0) == mainFrame)
            restartTotpTick();
    }

    /** 系统昼夜切换：深色跟随系统时实时重建当前页，状态字段不丢。 */
    @Override public void onConfigurationChanged(
            android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        L10n.clearCache();
        // 密度变化时 dp 换算跟着变，旧缓存作废
        densityCache = getResources().getDisplayMetrics().density;
        // 横屏/分屏宽度变化：菜单栏胶囊与图标按新屏宽实时重算
        boolean widthChanged = Math.abs(screenWidthDp() - lastNavWidthDp) > 2;
        if (!"system".equals(darkModeChoice()) && !followSystemFont()
                && !"system".equals(L10n.choice(this))) {
            if (widthChanged && mainFrame != null && navBar != null)
                rebuildNavInPlace();
            return;
        }
        boolean overlayOpen = root != null && root.getChildCount() > 0
                && "overlay".equals(root.getChildAt(0).getTag());
        refreshAppearance(overlayOpen && tab == 5);
    }

    // ---------- 解锁 / 设置主密码 ----------
    /** 重建解锁页前记下主密码输入（换色/外观刷新/指纹失效回落共用）。 */
    void captureLockDraft() {
        if (lockPwInput != null) {
            lockDraftPw = lockPwInput.getText().toString();
            lockDraftSel = lockPwInput.getSelectionEnd();
            lockDraftFocus = lockPwInput.hasFocus();
        }
        if (lockPw2Input != null)
            lockDraftPw2 = lockPw2Input.getText().toString();
    }

    void showLock() {
        if (syncPage != null) syncPage.cancelForExit();
        lockShowing = true;
        overlayShowing = false;
        syncSystemBars();
        stopTotpTick();
        mainFrame = null;
        java.util.Arrays.fill(pageCache, null);
        root.removeAllViews();
        boolean first = !vault.exists();
        // 两个开关不能同时关；状态异常时恢复主密码登录，不把用户锁在门外
        if (!first && !pwLoginEnabled() && !bioEnabled()) setPwLogin(true);
        boolean pwOn = first || pwLoginEnabled();
        boolean bioOn = !first && bioEnabled();
        boolean dead = bioOn && bioDead();
        // 解锁页整套配色跟随桌面图标有效色（单一来源），不跟主题 seed 各算各的
        int iconColor = effectiveIconColor();
        lockIconColorApplied = iconColor;
        IconPalette.Palette lp = IconPalette.lockPalette(iconColor, isDarkTheme());
        lockBgColor = lp.bg;
        root.setBackgroundColor(lp.bg);
        lockPwInput = null; lockPw2Input = null;
        String bioReason = bioOn ? bioUnavailableReason() : "";
        LinearLayout c = col();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setBackgroundColor(lp.bg);
        c.setPadding(dp(32), dp(96), dp(32), dp(32) + navInset);
        // 解锁页只显示头像（用户自选展示图），不显示名称；回落标志跟图标色
        c.addView(avatarView(72, lp));
        TextView title = tv("Keyo", 22, lp.ink, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(14), 0, dp(4));
        c.addView(title, lpM(-1, -2, 0, 0, 0, 0));
        TextView subtitle = tv(first ? t("设置主密码，整库加密")
                : dead && !pwOn ? t("指纹已失效")
                : pwOn && bioOn ? t("指纹或主密码解锁")
                : bioOn ? t("指纹解锁") : t("输入主密码解锁"), 15, lp.sub, false);
        subtitle.setGravity(Gravity.CENTER);
        c.addView(subtitle, lpM(-1, -2, 0, 0, 0, 0));
        if (pwOn) {
            EditText pw = input("主密码", true, lp);
            lockPwInput = pw;
            c.addView(passwordBox(pw, lp.surface, lp), lpM(-1, dp(56), 0, 28, 0, 0));
            EditText pw2 = null;
            if (first) {
                pw2 = input("再输一次", true, lp);
                lockPw2Input = pw2;
                c.addView(passwordBox(pw2, lp.surface, lp), lpM(-1, dp(56), 0, 12, 0, 0));
            }
            // 换色/外观重建解锁页时恢复已输入主密码，不丢输入
            if (lockDraftPw != null) {
                pw.setText(lockDraftPw);
                pw.setSelection(Math.min(Math.max(lockDraftSel, 0),
                        lockDraftPw.length()));
                if (lockDraftFocus) pw.post(pw::requestFocus);
            }
            if (pw2 != null && lockDraftPw2 != null) pw2.setText(lockDraftPw2);
            lockDraftPw = null; lockDraftPw2 = null; lockDraftFocus = false;
            final EditText fpw2 = pw2;
            TextView btn = pillButton(first ? t("创建密码库") : t("解锁"), lp.accent, WHITE);
            btn.setOnClickListener(v -> {
                String s = pw.getText().toString();
                if (s.length() < 6) { toast("主密码至少 6 位"); return; }
                if (first && !s.equals(fpw2.getText().toString())) { toast("两次不一致"); return; }
                btn.setEnabled(false); btn.setText(t("处理中…"));
                new Thread(() -> {
                    try {
                        if (first) {
                            vault.create(s.toCharArray());
                            // 新库重置解锁开关，旧指纹密文作废
                            disableBio();
                            setPwLogin(true);
                        } else vault.unlock(s.toCharArray());
                        handler.post(this::onUnlocked);
                    } catch (Exception e) {
                        handler.post(() -> {
                            btn.setEnabled(true);
                            btn.setText(first ? t("创建密码库") : t("解锁"));
                            toast(first ? t("创建失败") : t("主密码不正确"));
                        });
                    }
                }).start();
            });
            c.addView(btn, lpM(-1, dp(56), 0, 20, 0, 0));
        }
        if (bioOn && dead && !pwOn) {
            // 仅指纹且指纹失效：如实呈现无可用解锁方式，不做假入口
            TextView note = tv(t("指纹已失效，且主密码登录已关闭，当前没有可用解锁方式。")
                    + t("指纹重录、传感器失效或换机后，旧指纹密钥无法恢复保险箱，数据可能找不回。"),
                    14, DANGER, false);
            note.setLineSpacing(dp(4), 1f);
            note.setBackground(round(DANGER_SOFT, 20));
            note.setPadding(dp(20), dp(18), dp(20), dp(18));
            c.addView(note, lpM(-1, -2, 0, 28, 0, 0));
        } else if (bioOn && bioReason.isEmpty()) {
            TextView bioBtn = pillButton(t("指纹解锁"), pwOn ? lp.card2 : lp.accent,
                    pwOn ? lp.accentText : WHITE);
            bioBtn.setOnClickListener(v -> promptBioUnlock());
            c.addView(bioBtn, lpM(-1, dp(52), 0, pwOn ? 12 : 28, 0, 0));
            // 进解锁页自动弹指纹；取消就留在解锁页
            if (!dead) handler.postDelayed(() -> {
                if (lockShowing && bioEnabled()) promptBioUnlock();
            }, 350);
        } else if (bioOn && !pwOn) {
            TextView note = tv(bioReason + t("，当前没有可用解锁方式。"), 14, DANGER, false);
            note.setLineSpacing(dp(4), 1f);
            note.setBackground(round(DANGER_SOFT, 20));
            note.setPadding(dp(20), dp(18), dp(20), dp(18));
            c.addView(note, lpM(-1, -2, 0, 28, 0, 0));
        }
        root.addView(c, new FrameLayout.LayoutParams(-1, -1));
        syncSystemBars();
    }

    /** 指纹解锁：成功直接进主页；取消静默留在解锁页。
     *  失效时主密码开着就关指纹回落密码；仅指纹则标记失效，解锁页如实呈现。 */
    void promptBioUnlock() {
        if (bioPrompting || Build.VERSION.SDK_INT < 28 || !bioEnabled()) return;
        String reason = bioUnavailableReason();
        if (!reason.isEmpty()) { toast(reason); return; }
        bioPrompting = true;
        String iv = unlockPrefs().getString("bio_iv", "");
        String ct = unlockPrefs().getString("bio_ct", "");
        Bio.unlock(this, iv, ct, bioThemeResId(), bioLogoBitmap(), new Bio.Callback() {
            public void onSuccess(String master) {
                bioPrompting = false;
                new Thread(() -> {
                    try {
                        vault.unlock(master.toCharArray());
                        handler.post(() -> onUnlocked());
                    } catch (Exception e) {
                        // 指纹解出的不是现主密码（如改密中途被杀）
                        handler.post(() -> onBioInvalid());
                    }
                }).start();
            }
            public void onError(String msg, boolean cancelled) {
                bioPrompting = false;
                if (msg != null && msg.contains(t("失效"))) {
                    onBioInvalid();
                } else if (!cancelled && msg != null && !msg.isEmpty()) {
                    toast(msg);
                }
                // 取消：静默留在解锁页
            }
        });
    }

    void onBioInvalid() {
        if (pwLoginEnabled()) {
            disableBio();
            toast("指纹已失效，请输主密码后重新开启");
        } else {
            setBioDead();
            toast("指纹已失效");
        }
        captureLockDraft();
        showLock();
    }

    EditText input(String hint, boolean password) {
        return input(hint, password, null);
    }
    /** lp 非空时用解锁页图标色配色（文字/提示/底色），否则主题色。 */
    EditText input(String hint, boolean password, IconPalette.Palette lp) {
        EditText e = new EditText(this);
        e.setIncludeFontPadding(true);
        e.setHint(t(hint));
        fontSize(e, 16);
        e.setTextColor(lp != null ? lp.ink : INK);
        e.setHintTextColor(lp != null ? lp.sub : SUB);
        e.setBackground(round(lp != null ? lp.surface : SURFACE, 16));
        if (lp != null) e.setHighlightColor(lp.soft);
        e.setPadding(dp(16), 0, dp(16), 0);
        e.setSingleLine(true);
        if (password) {
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            // 全圆点遮罩：最后一位不短暂明文（setInputType 会重置
            // transformation，必须在其后设置）
            e.setTransformationMethod(PasswordMask.INSTANCE);
        }
        return e;
    }

    /** 小眼睛开关：敏感输入框统一逻辑，默认遮罩，点按切明文/遮罩，
     *  图标眼/闭眼同 1.9 线宽，44dp 触控区，不抢焦点，光标位置保留。 */
    ImageView eyeToggle(EditText e) { return eyeToggle(e, null); }
    ImageView eyeToggle(EditText e, IconPalette.Palette lp) {
        int eyeOff = lp != null ? lp.sub : SUB;
        int eyeOn = lp != null ? lp.accentText : ACCENT;
        ImageView eye = icon(R.drawable.ic_eye_off, eyeOff, 22);
        eye.setPadding(dp(11), dp(11), dp(11), dp(11));
        eye.setContentDescription(t("显示"));
        eye.setFocusable(false);
        eye.setTag(Boolean.FALSE);
        eye.setOnClickListener(v -> setPasswordShown(e, eye,
                !Boolean.TRUE.equals(eye.getTag()), eyeOn, eyeOff));
        return eye;
    }

    /** 小眼睛状态唯一入口：点按与程序切换（随机生成后明文）共用，
     *  图标/颜色/描述与实际遮罩永远同步。 */
    void setPasswordShown(EditText e, ImageView eye, boolean shown) {
        setPasswordShown(e, eye, shown, ACCENT, SUB);
    }
    void setPasswordShown(EditText e, ImageView eye, boolean shown,
            int eyeOn, int eyeOff) {
        int sel = e.getSelectionEnd();
        e.setInputType(InputType.TYPE_CLASS_TEXT | (shown
                ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                : InputType.TYPE_TEXT_VARIATION_PASSWORD));
        // 回遮罩恢复全圆点，最后一位不回显
        e.setTransformationMethod(shown ? null : PasswordMask.INSTANCE);
        if (sel >= 0) e.setSelection(Math.min(sel, e.getText().length()));
        eye.setImageDrawable(getDrawable(shown
                ? R.drawable.ic_eye : R.drawable.ic_eye_off).mutate());
        eye.setColorFilter(shown ? eyeOn : eyeOff);
        eye.setContentDescription(t(shown ? "隐藏" : "显示"));
        eye.setTag(shown);
    }

    /** 尾部图标统一槽位：slot 0 最靠右往左排，44dp 触控宽等高同中心线，
     *  所有带尾部图标的框都走这里，右距由 TrailingIcons 一处算，
     *  不再手写撞槽（小眼睛曾与复制/生成同右距重叠）。 */
    void addTrailing(FrameLayout box, View icon, int slot) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(TrailingIcons.SLOT_DP), dp(TrailingIcons.SLOT_DP));
        lp.gravity = Gravity.CENTER_VERTICAL | Gravity.RIGHT;
        lp.setMargins(0, 0, dp(TrailingIcons.marginDp(slot)), 0);
        box.addView(icon, lp);
    }

    /** 把遮罩输入框包进带小眼睛的盒子（解锁页/普通敏感字段共用）。 */
    FrameLayout passwordBox(EditText e, int bg) {
        return passwordBox(e, bg, null);
    }
    FrameLayout passwordBox(EditText e, int bg, IconPalette.Palette lp) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(round(bg, 16));
        e.setBackground(null);
        e.setPadding(dp(16), 0, dp(TrailingIcons.textPaddingDp(1)), 0);
        box.addView(e, new FrameLayout.LayoutParams(-1, -1));
        addTrailing(box, eyeToggle(e, lp), 0);
        return box;
    }

    TextView pillButton(String s, int bg, int fg) {
        TextView t = tv(s, 16, fg, true);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(bg, 28));
        // 纵向 padding 收至 10 + 最小高 52：旧 14+14 在定高 44/48 下
        // 把 16sp 行高挤掉下半截（换绑/解绑按钮截断根因）
        t.setPadding(dp(20), dp(10), dp(20), dp(10));
        t.setMinimumHeight(dp(52));
        pressSpring(t);
        return t;
    }

    // ---------- 主界面 + 悬浮栏 ----------
    void showMain() {
        maybeAutoUpdate();
        if (!navTabVisible(tab)) tab = visibleTabs()[0];
        lockShowing = false;
        overlayShowing = false;
        syncSystemBars();
        if (mainFrame != null && navBar != null) {
            // 复用悬浮栏与页面宿主，只刷新当前页数据，不整套重建
            root.removeAllViews();
            if (mainFrame.getParent() != null)
                ((ViewGroup) mainFrame.getParent()).removeView(mainFrame);
            root.addView(mainFrame, new FrameLayout.LayoutParams(-1, -1));
            animateLabelsTo(navIndexForTab(tab));
            navHover = navIndexForTab(tab);
            navBar.post(this::syncIndicator);
            renderPage();
            return;
        }
        root.removeAllViews();
        FrameLayout frame = new FrameLayout(this);
        mainFrame = frame; multiView = null;
        pageHost = col();
        // 滚动视口底部停在悬浮栏上方：底部渐变淡出看得见，内容不钻栏底硬切
        pageHost.setPadding(0, 0, 0, dp(navReserveDp()) + effNavInset());
        frame.addView(pageHost, new FrameLayout.LayoutParams(-1, -1));
        buildNavBar();
        frame.addView(navBar, navLayoutParams());
        root.addView(frame, new FrameLayout.LayoutParams(-1, -1));
        renderPage();
    }

    FrameLayout.LayoutParams navLayoutParams() {
        if (navStyle() == 1) {
            // 栏高 = 图标行 72dp + 手势 inset，背景铺到屏幕物理底边
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                    -1, dp(bottomBarHeightDp()) + effNavInset());
            bp.gravity = Gravity.BOTTOM;
            return bp;
        }
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                dp(floatingNavBarWidthDp()), dp(navIconCurrentDp + 36));
        bp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        bp.bottomMargin = dp(18) + effNavInset();
        return bp;
    }

    /** 菜单栏两种样式共用一套手势与滑块：悬浮栏（胶囊悬浮、选中撑开文字）
     *  / 底部栏（整宽贴底、图标上文字下常显、选中图标后软色胶囊）。
     *  点按切换、长按/横滑拖动跟手、松手落定，两种样式同一逻辑。 */
    void buildNavBar() {
        boolean bottom = navStyle() == 1;
        boolean showText = navShowText();
        boolean expand = navExpandEffective();
        if (!navTabVisible(tab)) tab = visibleTabs()[0];
        navDragging = false; navDown = false;
        navHover = navIndexForTab(tab);
        navSlideTarget = -1; navSlideTargetX = Float.NaN;
        if (navAnim != null) navAnim.cancel();
        if (navSlideAnim != null) navSlideAnim.cancel();
        if (navSpring != null) navSpring.cancel();
        if (indicatorScaleSpring != null) indicatorScaleSpring.cancel();
        for (int i = 0; i < labelSprings.length; i++)
            if (labelSprings[i] != null) labelSprings[i].cancel();
        updateNavGeometry();
        navBar = new NavBar();
        if (bottom) {
            navBar.setBackgroundColor(BAR);
            // 底部 padding = 手势 inset：小白条落在栏背景上，图标行不被压
            navBar.setPadding(0, 0, 0, effNavInset());
            View hairline = new View(this);
            hairline.setBackgroundColor(OUTLINE);
            hairline.setAlpha(0.35f);
            FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-1, 1);
            hp.gravity = Gravity.TOP;
            navBar.addView(hairline, hp);
        } else {
            navBar.setBackground(round(BAR, 32));
            navBar.setPadding(dp(8), dp(8), dp(8), dp(8));
        }
        // 软色块独立滑块：悬浮栏按图标(+文字)实际内容宽罩住，
        // 纯图标收成近圆，撑开随文字伸展；布局后 syncIndicator 再按
        // 实际 View 尺寸与标签实测宽精确落位。底部栏只罩图标。
        lastNavWidthDp = screenWidthDp();
        navIndicator = new View(this);
        navIndicator.setBackground(round(ACCENT_SOFT, bottom ? 19 : 24));
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(
                dp(bottom ? bottomCapsuleDp()
                        : navIconCurrentDp + navLabelSlotDpFor(tab)
                                + indicatorPadDp() * 2),
                dp(bottom ? (showText ? 38 : 40) : navIconCurrentDp + 20));
        ip.gravity = (bottom ? Gravity.TOP : Gravity.CENTER_VERTICAL) | Gravity.LEFT;
        if (bottom) ip.topMargin = dp(showText ? 6 : 11);
        navBar.addView(navIndicator, ip);
        LinearLayout barRow = row();
        navRow = barRow;
        String[] allNames = {t("密码"), t("验证"), t("通行密钥"),
                t("卡包"), t("生成"), t("设置")};
        int[] allIcons = {R.drawable.ic_lock, R.drawable.ic_shield,
                R.drawable.ic_key, R.drawable.ic_wallet,
                R.drawable.ic_spark, R.drawable.ic_gear};
        int[] tabs = visibleTabs();
        navCells = new LinearLayout[tabs.length];
        navLabels = new TextView[tabs.length];
        navIcons = new ImageView[tabs.length];
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            final int page = tabs[i];
            LinearLayout cell = bottom ? col() : row();
            cell.setGravity(Gravity.CENTER);
            cell.setContentDescription(allNames[page]);
            ImageView iv = icon(allIcons[page],
                    tab == page ? ACCENT_DARK : SUB, navIconCurrentDp);
            TextView label = tv(allNames[page], bottom ? 12 : 14,
                    tab == page ? ACCENT_DARK : SUB, true);
            // 大字体下菜单文字只涨到 1.15 倍封顶；长语言（Authenticator 等）
            // 按槽宽自动缩字，一行完整不截断
            if (bottom) fitOneLine(label, 12, 9);
            else fitOneLine(label, 14, 10);
            if (bottom) {
                cell.setPadding(0, showText ? dp(6) : 0, 0, showText ? dp(8) : 0);
                FrameLayout iconBox = new FrameLayout(this);
                FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(
                        dp(navIconCurrentDp), dp(navIconCurrentDp));
                ivLp.gravity = Gravity.CENTER;
                iconBox.addView(iv, ivLp);
                cell.addView(iconBox, lp(dp(bottomCapsuleDp()),
                        dp(showText ? 38 : 40)));
                label.setGravity(Gravity.CENTER);
                if (!showText) label.setVisibility(View.GONE);
                cell.addView(label, lpM(-1, -2, 2, 2, 2, 0));
            } else {
                cell.setPadding(dp(navCellPadDp), dp(10),
                        dp(navCellPadDp), dp(10));
                cell.addView(iv);
                label.setGravity(Gravity.CENTER_VERTICAL);
                label.setPadding(dp(6), 0, 0, 0);
                // 撑开开：选中项显示文字；关：可见项纯图标等宽
                label.setLayoutParams(new LinearLayout.LayoutParams(
                        expand && tab == page
                                ? dp(navLabelSlotDpFor(page)) : 0, -2));
                cell.addView(label);
            }
            cell.setOnClickListener(v -> {
                if (tab != page) {
                    tab = page; selecting = false; selected.clear();
                    if (page != 5) settingsScrollY = 0;
                    navHover = idx;
                    animateLabelsTo(idx);
                    slideCenterToTarget(idx, 240);
                    switchTabPage();
                }
            });
            navCells[i] = cell; navLabels[i] = label; navIcons[i] = iv;
            if (bottom) barRow.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
            else barRow.addView(cell);
        }
        if (bottom) {
            FrameLayout.LayoutParams rowLp =
                    new FrameLayout.LayoutParams(-1, dp(bottomBarHeightDp()));
            rowLp.gravity = Gravity.TOP;
            navBar.addView(barRow, rowLp);
        } else {
            navBar.addView(barRow, new FrameLayout.LayoutParams(-2, -2));
        }
        // 新栏不继承旧栏坐标：中心先按新几何落到当前项，布局后再精确吸附
        navCenterX = finalCenterX(navIndexForTab(tab));
        navCenterHolder.setValue(navCenterX);
        navBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> syncIndicator());
    }

    /** 切换菜单栏样式/文字撑开：只换菜单栏本身，当前页、多选、滚动位置不丢。 */
    void rebuildNavInPlace() {
        syncSystemBars();
        if (mainFrame == null) return;
        if (navBar != null && navBar.getParent() == mainFrame)
            mainFrame.removeView(navBar);
        buildNavBar();
        mainFrame.addView(navBar, navLayoutParams());
        if (pageHost != null)
            pageHost.setPadding(0, 0, 0, dp(navReserveDp()) + effNavInset());
        navBar.post(this::syncIndicator);
        refreshMultiBar();
    }

    /** 悬浮栏容器：点按交给子项；长按静止或横滑过阈值后拦截进入拖动。 */
    class NavBar extends FrameLayout {
        NavBar() { super(MainActivity.this); }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            return navIntercept(e);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            return navTouch(e);
        }
    }

    /** 单元格行在栏内的实际左边缘（px）：读真实布局，不假设 padding。 */
    float navRowLeftX() {
        if (navRow != null && navRow.getWidth() > 0) return navRow.getLeft();
        return navBar == null ? 0 : navBar.getPaddingLeft();
    }
    float cellLeftX(int i) {
        return navRowLeftX() + navCells[i].getLeft();
    }
    float cellCenterX(int i) {
        return cellLeftX(i) + navCells[i].getWidth() / 2f;
    }
    int navIconWidthPx(int i) {
        int w = navIcons[i].getWidth();
        if (w <= 0) w = navIcons[i].getLayoutParams().width;
        return w > 0 ? w : dp(navIconCurrentDp);
    }
    /** 某项当前可见内容宽（px）：纯图标=图标宽；撑开=图标+标签已展开
     *  的实际部分（标签实测文字宽封顶，短标签不按最长槽宽虚胖）。
     *  finalSelected=true 时按落定后的完整标签槽算，用于动画目标。 */
    float navContentWidthPx(int i, boolean finalSelected) {
        float w = navIconWidthPx(i);
        if (!navExpandEffective()) return w;
        int labelLayoutW = finalSelected
                ? dp(navLabelSlotDpFor(visibleTabs()[i]))
                : navLabels[i].getLayoutParams().width;
        if (labelLayoutW <= 0) return w;
        float textW = navLabels[i].getPaint()
                .measureText(navLabels[i].getText().toString());
        float labelContentW = Math.min(labelLayoutW,
                navLabels[i].getPaddingLeft() + textW);
        return w + labelContentW;
    }
    /** 内容中心（px）：图标(+文字)整体的真实中心，色块以此居中。 */
    float navContentCenterX(int i) {
        return cellLeftX(i) + navCells[i].getPaddingLeft()
                + navContentWidthPx(i, false) / 2f;
    }
    int navIndicatorWidthPx(int i) {
        if (navStyle() == 1) return dp(bottomCapsuleDp());
        return Math.round(navContentWidthPx(i, false))
                + dp(indicatorPadDp()) * 2;
    }

    int nearestCell(float x) {
        int best = 0; float bd = Float.MAX_VALUE;
        for (int i = 0; i < navCells.length; i++) {
            float d = Math.abs(x - cellCenterX(i));
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    /** 滑块定位：宽度随当前内容动态伸缩，中心拖动/落定中跟手，
     *  平时吸附选中项内容中心。全部读实际布局尺寸实时计算，
     *  屏宽/语言/字体/文字模式变化后不保留旧坐标。 */
    void syncIndicator() {
        if (navBar == null || navIndicator == null || navCells == null) return;
        if (!navDragging && navStyle() != 1 && navAnim != null
                && navAnim.isRunning()) return; // 统一动画同帧落位
        int selectedNav = navIndexForTab(tab);
        if (navCells[selectedNav].getWidth() == 0) return;
        FrameLayout.LayoutParams p =
                (FrameLayout.LayoutParams) navIndicator.getLayoutParams();
        int w, left;
        if (navStyle() == 1) {
            // 底部栏：胶囊宽按屏宽动态适配罩图标，中心跟手/吸附选中项中心
            w = dp(bottomCapsuleDp());
            if (navDragging || navSlideRunning()) {
                float minC = cellCenterX(0), maxC = cellCenterX(navCells.length - 1);
                float c = Math.max(minC, Math.min(maxC, navCenterX));
                left = Math.round(c - w / 2f);
            } else {
                navCenterX = cellCenterX(selectedNav);
                left = Math.round(navCenterX - w / 2f);
            }
        } else if (navDragging || navSlideRunning()) {
            w = navIndicatorWidthPx(navHover);
            float minC = navContentCenterX(0), maxC = navContentCenterX(navCells.length - 1);
            float c = Math.max(minC, Math.min(maxC, navCenterX));
            left = Math.round(c - w / 2f);
        } else {
            w = navIndicatorWidthPx(selectedNav);
            navCenterX = navContentCenterX(selectedNav);
            left = Math.round(navCenterX - w / 2f);
        }
        if (p.width != w) { // 宽度随内容变，位移走 translation 不触发重排版
            p.width = w; p.leftMargin = 0;
            navIndicator.setLayoutParams(p);
        }
        navIndicator.setTranslationX(left - navBar.getPaddingLeft());
    }

    /** 标签撑开/收起：目标项展开，其余纯图标，从当前宽度续接。 */
    void animateLabelsTo(int target) {
        if (navAnim != null) navAnim.cancel();
        for (int i = 0; i < navCells.length; i++) {
            navIcons[i].setColorFilter(i == target ? ACCENT_DARK : SUB);
            navLabels[i].setTextColor(i == target ? ACCENT_DARK : SUB);
        }
        if (navStyle() == 1) {
            // 底部栏只换选中色：选中深色粗体，未选灰
            for (int i = 0; i < navCells.length; i++)
                navLabels[i].setTextColor(i == target ? ACCENT_DARK : SUB);
            return;
        }
        if (!navExpandEffective()) {
            // 文字撑开关：可见项纯图标等宽，选中只有软色块
            for (int i = 0; i < navCells.length; i++) {
                LinearLayout.LayoutParams lp =
                        (LinearLayout.LayoutParams) navLabels[i].getLayoutParams();
                if (lp.width != 0) { lp.width = 0; navLabels[i].setLayoutParams(lp); }
            }
            if (navBar != null) navBar.post(this::syncIndicator);
            return;
        }
        final int full = dp(navLabelSlotDpFor(visibleTabs()[target]));
        for (int i = 0; i < labelSprings.length; i++)
            if (labelSprings[i] != null) labelSprings[i].cancel();
        if (navSpring != null) navSpring.cancel();
        if (navSlideAnim != null) navSlideAnim.cancel();
        // 一条动画同帧驱动标签宽、色块中心、色块宽：旧版三套弹簧
        // 各跑各的，色块先跑、旧标签还在收、新标签没展开，看着怪。
        final int[] start = new int[navCells.length];
        for (int i = 0; i < navCells.length; i++)
            start[i] = navLabels[i].getLayoutParams().width;
        final float startCenter = navCenterX;
        final float endCenter = finalCenterX(target);
        final int startIndW = navIndicator.getLayoutParams().width > 0
                ? navIndicator.getLayoutParams().width
                : navIndicatorWidthPx(target);
        final int endIndW = Math.round(navContentWidthPx(target, true))
                + dp(indicatorPadDp()) * 2;
        final int startBarW = navBar.getLayoutParams().width > 0
                ? navBar.getLayoutParams().width
                : dp(floatingNavBarWidthDp());
        final int endBarW = dp(navCount()
                * (navIconCurrentDp + navCellPadDp * 2)
                + navLabelSlotDpFor(visibleTabs()[target]) + 16);
        navSlideTarget = target;
        navAnim = ValueAnimator.ofFloat(0f, 1f);
        navAnim.setDuration(280);
        navAnim.setInterpolator(new DecelerateInterpolator());
        navAnim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            for (int i = 0; i < navCells.length; i++) {
                int goal = i == target ? full : 0;
                LinearLayout.LayoutParams lp =
                        (LinearLayout.LayoutParams) navLabels[i].getLayoutParams();
                int w = Math.round(start[i] + (goal - start[i]) * f);
                if (lp.width != w) { lp.width = w; navLabels[i].setLayoutParams(lp); }
            }
            if (!navDragging) {
                int bw = Math.round(startBarW + (endBarW - startBarW) * f);
                FrameLayout.LayoutParams bp =
                        (FrameLayout.LayoutParams) navBar.getLayoutParams();
                if (bp.width != bw) { bp.width = bw; navBar.setLayoutParams(bp); }
                navCenterX = startCenter + (endCenter - startCenter) * f;
                int w = Math.round(startIndW + (endIndW - startIndW) * f);
                FrameLayout.LayoutParams ip =
                        (FrameLayout.LayoutParams) navIndicator.getLayoutParams();
                if (ip.width != w) { ip.width = w; ip.leftMargin = 0;
                    navIndicator.setLayoutParams(ip); }
                navIndicator.setTranslationX(
                        navCenterX - w / 2f - navBar.getPaddingLeft());
            } else {
                syncIndicator();
            }
        });
        navAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(
                    android.animation.Animator a) {
                if (!navDragging) {
                    navCenterX = finalCenterX(target);
                    navBar.post(MainActivity.this::syncIndicator);
                }
            }
        });
        navAnim.start();
    }

    /** 落定后某项的最终槽宽（px）：实际单元格左右留白 + 实际图标宽
     *  + (选中且撑开时的当前标签槽宽)。全部来自动态几何与真实 View，
     *  不再写死 50/56dp——旧口径在纯图标下每项少算约 5dp，
     *  到最右设置项中心偏左 22.5dp，正是截图错位根因。 */
    float finalCellWidthPx(int i, int selected) {
        float w = navCells[i].getPaddingLeft() + navCells[i].getPaddingRight()
                + navIconWidthPx(i);
        if (navExpandEffective() && i == selected)
            w += dp(navLabelSlotDpFor(visibleTabs()[selected]));
        return w;
    }
    /** 动画落点：按最终布局逐项累加槽宽，再取目标项内容中心。
     *  每次调用都按当前屏宽/图标/标签实测重算，布局中途变化不落旧坐标。 */
    float finalCenterX(int target) {
        if (navStyle() == 1) {
            if (navCells != null && navCells[target].getWidth() > 0)
                return cellCenterX(target);
            int w = navBar.getWidth();
            return w > 0 ? w / (float) navCount() * (target + 0.5f) : 0;
        }
        float x = navRowLeftX();
        for (int i = 0; i < target; i++) x += finalCellWidthPx(i, target);
        return x + navCells[target].getPaddingLeft()
                + navContentWidthPx(target, true) / 2f;
    }

    boolean navSlideRunning() {
        return (navSpring != null && navSpring.isRunning())
                || (navSlideAnim != null && navSlideAnim.isRunning());
    }

    /** 滑到某项：目标是项而不是写死坐标，动画每帧按最新布局重算落点。 */
    void slideCenterToTarget(int target, int duration) {
        if (navStyle() != 1 && navExpandEffective() && navAnim != null
                && navAnim.isRunning() && navSlideTarget == target)
            return; // 已由统一动画驱动中心
        navSlideTarget = target;
        slideCenterInternal(finalCenterX(target), duration);
    }
    /** 滑到手指位置（进拖动）：自由坐标，不绑项。 */
    void slideCenterTo(float to, int duration) {
        navSlideTarget = -1;
        slideCenterInternal(to, duration);
    }
    void slideCenterInternal(float to, int duration) {
        navSlideTargetX = to;
        if (animOn()) {
            // 滑块中心弹簧落定：同一 holder 打断续接，轻微过冲回弹；
            // 布局中途变化时把弹簧终点改到新落点，不跳变不错位
            if (navSlideAnim != null) navSlideAnim.cancel();
            navCenterHolder.setValue(navCenterX);
            navSpring = springTo(navSpring, navCenterHolder, navCenterX, to,
                    duration <= 180 ? 520f : 380f, 0.82f,
                    (a, val, vel) -> {
                        navCenterX = val;
                        if (navSlideTarget >= 0 && navSpring != null) {
                            float dyn = finalCenterX(navSlideTarget);
                            if (Math.abs(dyn - navSlideTargetX) > 0.5f) {
                                navSlideTargetX = dyn;
                                navSpring.animateToFinalPosition(dyn);
                            }
                        }
                        syncIndicator();
                    });
            return;
        }
        if (navSpring != null) navSpring.cancel();
        if (navSlideAnim != null) navSlideAnim.cancel();
        final float from = navCenterX;
        final boolean[] cancelled = {false};
        navSlideAnim = ValueAnimator.ofFloat(0f, 1f);
        navSlideAnim.setDuration(duration);
        navSlideAnim.setInterpolator(new DecelerateInterpolator());
        navSlideAnim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            float dyn = navSlideTarget >= 0
                    ? finalCenterX(navSlideTarget) : to;
            navSlideTargetX = dyn;
            navCenterX = from + (dyn - from) * f;
            syncIndicator();
        });
        navSlideAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(
                    android.animation.Animator a) {
                cancelled[0] = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (!cancelled[0] && navSlideTarget >= 0)
                    navCenterX = finalCenterX(navSlideTarget);
                syncIndicator();
            }
        });
        navSlideAnim.start();
    }

    /** 指示器缩放弹簧（进拖动放大/落定回弹），动画关回落 ViewPropertyAnimator。 */
    void indicatorScaleTo(float target) {
        if (navIndicator == null) return;
        if (!animOn()) {
            navIndicator.animate().scaleX(target).scaleY(target)
                    .setDuration(180).start();
            return;
        }
        indicatorScaleHolder.setValue(navIndicator.getScaleX());
        indicatorScaleSpring = springTo(indicatorScaleSpring,
                indicatorScaleHolder, navIndicator.getScaleX(), target,
                650f, 0.5f, 0.001f, (a, val, vel) -> {
                    navIndicator.setScaleX(val);
                    navIndicator.setScaleY(val);
                });
    }

    void enterNavDrag(float x) {
        if (navDragging) return;
        navDragging = true;
        navHover = nearestCell(x);
        navBar.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        indicatorScaleTo(1.06f);
        animateLabelsTo(navHover);
        // 滑块先滑到手指下，之后跟手
        slideCenterTo(x, 180);
    }

    void navDragMove(float x) {
        // 直接跟手：每 MOVE 新建 90ms animator 是拖动发飘/掉帧的来源
        if (navSlideAnim != null) navSlideAnim.cancel();
        if (navSpring != null) navSpring.cancel();
        navSlideTarget = -1;
        navCenterX = x;
        syncIndicator();
        int near = nearestCell(x);
        // 迟滞：越过中点再多一点才换项，防边界抖动
        if (near != navHover
                && Math.abs(x - cellCenterX(near))
                        < Math.abs(x - cellCenterX(navHover)) - dp(4)) {
            navHover = near;
            navBar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            animateLabelsTo(navHover);
        }
    }

    void settleNavDrag(boolean commit) {
        navDragging = false;
        indicatorScaleTo(1f);
        int target = commit ? navHover : navIndexForTab(tab);
        navHover = target;
        animateLabelsTo(target);
        // 落定绑目标项，动画中按最新动态几何重算中心
        slideCenterToTarget(target, 240);
        int page = tabForNavIndex(target);
        if (commit && page != tab) {
            tab = page; selecting = false; selected.clear();
            if (page != 5) settingsScrollY = 0;
            switchTabPage();
        }
    }

    boolean navIntercept(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                navDown = true; navDownX = e.getX(); navDownY = e.getY();
                int timeout = ViewConfiguration.getLongPressTimeout() - 30;
                timeout = Math.max(300, Math.min(450, timeout));
                navLongPress = () -> { if (navDown) enterNavDrag(navDownX); };
                handler.postDelayed(navLongPress, timeout);
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (navDragging) return true;
                float dx = e.getX() - navDownX, dy = e.getY() - navDownY;
                if (Math.abs(dx) > dp(12) && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                    if (navLongPress != null) handler.removeCallbacks(navLongPress);
                    enterNavDrag(e.getX());
                    return true;
                }
                if (Math.abs(dy) > dp(12) && navLongPress != null)
                    handler.removeCallbacks(navLongPress);
                return false;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (navLongPress != null) handler.removeCallbacks(navLongPress);
                navDown = false;
                return navDragging; // 拖动中拦截松手，子项点击被取消
            default:
                return navDragging;
        }
    }

    boolean navTouch(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (navDragging) navDragMove(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
                if (navLongPress != null) handler.removeCallbacks(navLongPress);
                navDown = false;
                if (navDragging) settleNavDrag(true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (navLongPress != null) handler.removeCallbacks(navLongPress);
                navDown = false;
                if (navDragging) settleNavDrag(false);
                return true;
            default:
                return true;
        }
    }

    ScrollView scrollPage(LinearLayout content) { return scrollPage(content, false); }

    /** 上下渐变过渡：内容滚到顶/底边缘渐隐不硬切（fading edge 只在可滚方向出现，
     *  滚到头自动消失，所见即所得）；视口底停在悬浮栏上方，渐变在栏上方完成。 */
    ScrollView scrollPage(LinearLayout content, boolean overlayPage) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(dp(40));
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        content.setPadding(dp(20), dp(24), dp(20),
                overlayPage ? dp(40) + navInset : selecting ? dp(104) : dp(28));
        sv.addView(content);
        return sv;
    }

    /** 下拉刷新指示器：圆弧随下拉长大，松手触发后旋转，
     *  颜色读当前主题 ACCENT，密码/验证/卡包同一套。 */
    class PullIndicator extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float progress, angle;
        boolean spinning;
        final Runnable spin = new Runnable() {
            @Override public void run() {
                if (!spinning) return;
                angle = (angle + 14f) % 360f;
                invalidate();
                postDelayed(this, 16);
            }
        };
        PullIndicator() {
            super(MainActivity.this);
            setBackground(round(CARD, 21));
            setContentDescription(t("下拉刷新"));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(3));
        }
        void setProgress(float p) {
            progress = Math.max(0f, Math.min(1f, p));
            invalidate();
        }
        void setSpinning(boolean on) {
            if (spinning == on) return;
            spinning = on;
            removeCallbacks(spin);
            if (on) post(spin); else invalidate();
        }
        @Override protected void onDetachedFromWindow() {
            spinning = false;
            removeCallbacks(spin);
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            paint.setColor(ACCENT);
            float inset = dp(10);
            RectF arc = new RectF(inset, inset,
                    getWidth() - inset, getHeight() - inset);
            float sweep = spinning ? 270f : 40f + 260f * progress;
            canvas.drawArc(arc, -90f + angle, sweep, false, paint);
        }
    }

    /** 下拉刷新容器：只在列表顶部竖拉拦截，横滑 chips/长按/多选不抢；
     *  内容跟手下移，指示器同步长大，够阈值松手真刷新。 */
    class PullRefreshLayout extends FrameLayout {
        final ScrollView scroll;
        final PullIndicator indicator;
        final Runnable onRefresh;
        float downX, downY, offset;
        boolean pulling, refreshing, hapticDone;
        ValueAnimator animator;

        PullRefreshLayout(ScrollView sv, Runnable refresh) {
            super(MainActivity.this);
            scroll = sv;
            onRefresh = refresh;
            addView(sv, new FrameLayout.LayoutParams(-1, -1));
            indicator = new PullIndicator();
            FrameLayout.LayoutParams ip =
                    new FrameLayout.LayoutParams(dp(42), dp(42));
            ip.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            ip.topMargin = dp(6);
            addView(indicator, ip);
            applyOffset(0f);
        }

        float threshold() { return dp(56); }
        float maxOffset() { return dp(96); }

        void applyOffset(float value) {
            offset = value;
            scroll.setTranslationY(offset);
            float p = PullRefreshLogic.progress(offset, threshold());
            indicator.setProgress(p);
            indicator.setAlpha(p);
            float scale = 0.72f + 0.28f * p;
            indicator.setScaleX(scale);
            indicator.setScaleY(scale);
            indicator.setTranslationY(-dp(48) + offset * 0.72f);
            if (!indicator.spinning) indicator.angle = p * 270f;
        }

        void animateOffset(float target, Runnable end) {
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(offset, target);
            animator.setDuration(220);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(a ->
                    applyOffset((Float) a.getAnimatedValue()));
            animator.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    if (end != null) end.run();
                }
            });
            animator.start();
        }

        void finishRefresh() {
            indicator.setSpinning(false);
            animateOffset(0f, () -> {
                refreshing = false;
                pulling = false;
                hapticDone = false;
            });
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (refreshing) return true; // 刷新中锁列表，防旧条目编辑竞态
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY();
                    pulling = false; hapticDone = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (PullRefreshLogic.shouldIntercept(scroll.getScrollY(),
                            e.getX() - downX, e.getY() - downY,
                            ViewConfiguration.get(MainActivity.this)
                                    .getScaledTouchSlop(),
                            selecting, refreshing)) {
                        pulling = true;
                        if (getParent() != null)
                            getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (refreshing) return true;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    if (!pulling) return false;
                    float dy = e.getY() - downY;
                    applyOffset(PullRefreshLogic.dampedOffset(
                            dy, maxOffset()));
                    if (!hapticDone && PullRefreshLogic.shouldTrigger(
                            offset, threshold())) {
                        hapticDone = true;
                        performHapticFeedback(
                                HapticFeedbackConstants.KEYBOARD_TAP);
                    } else if (offset < threshold()) {
                        hapticDone = false;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!pulling) return false;
                    pulling = false;
                    if (e.getActionMasked() == MotionEvent.ACTION_UP
                            && PullRefreshLogic.shouldTrigger(
                                    offset, threshold())) {
                        refreshing = true;
                        indicator.setSpinning(true);
                        animateOffset(dp(64), null);
                        onRefresh.run();
                    } else {
                        animateOffset(0f, () -> hapticDone = false);
                    }
                    return true;
                default:
                    return pulling;
            }
        }

        @Override protected void onDetachedFromWindow() {
            if (animator != null) animator.cancel();
            indicator.setSpinning(false);
            super.onDetachedFromWindow();
        }
    }

    /** 密码/验证/通行密钥/卡包列表页统一套下拉刷新，生成/设置/子页不套。 */
    View pullRefreshPage(LinearLayout content) {
        PullRefreshLayout[] self = new PullRefreshLayout[1];
        PullRefreshLayout layout = new PullRefreshLayout(
                scrollPage(content), () -> refreshCurrentList(self[0]));
        self[0] = layout;
        return layout;
    }

    /** 真刷新：先等待保存队列落盘，再从磁盘整库重读并重建当前页；
     *  搜索词、文件夹、当前 tab 保留，失败保留旧数据并明示。 */
    void refreshCurrentList(PullRefreshLayout layout) {
        final int refreshTab = tab;
        final long started = System.currentTimeMillis();
        saveExec.execute(() -> {
            Exception failure = null;
            try { vault.reload(); }
            catch (Exception e) { failure = e; }
            final Exception result = failure;
            long wait = Math.max(0L,
                    450L - (System.currentTimeMillis() - started));
            handler.postDelayed(() -> {
                if (lockShowing || mainFrame == null) return;
                if (result != null) {
                    if (layout != null) layout.finishRefresh();
                    toast("刷新失败");
                    return;
                }
                syncFollowIcon(false);
                applyTheme();
                root.setBackgroundColor(BG);
                java.util.Arrays.fill(pageCache, null);
                renderPage();
                rebuildNavInPlace();
                if (tab != refreshTab) renderPage();
            }, wait);
        });
    }

    int pageScrollY(View page) {
        if (page instanceof ScrollView)
            return ((ScrollView) page).getScrollY();
        if (page instanceof PullRefreshLayout)
            return ((PullRefreshLayout) page).scroll.getScrollY();
        return 0;
    }

    /** 重建当前页（数据变化时）：保留滚动位置，列表页存入切页缓存。 */
    void renderPage() {
        stopTotpTick();
        int scrollY = pageHost.getChildCount() > 0
                ? pageScrollY(pageHost.getChildAt(0)) : 0;
        pageHost.removeAllViews();
        View page;
        switch (tab) {
            case 0: page = passwordsPage(); break;
            case 1: page = totpPage(); break;
            case 2: page = passkeysPage(); break;
            case 3: page = cardsPage(); break;
            case 4: page = generatorPage(); break;
            default: page = settingsPage();
        }
        for (int i = 0; i < 4; i++) if (i != tab) pageCache[i] = null;
        if (tab < 4) {
            pageCache[tab] = page;
            pageCacheSelecting[tab] = selecting;
        }
        pageHost.addView(page, lp(-1, -1));
        if (scrollY > 0) {
            final ScrollView sv = page instanceof ScrollView
                    ? (ScrollView) page
                    : page instanceof PullRefreshLayout
                            ? ((PullRefreshLayout) page).scroll : null;
            if (sv != null) {
                final int y = scrollY;
                sv.post(() -> sv.scrollTo(0, y));
            }
        }
        refreshMultiBar();
    }

    /** 切页：列表页复用缓存视图只显隐，不整页重建（切页卡顿根源之一）。
     *  生成/设置页控件少且状态要新（生成参数/填充状态），照常重建。 */
    void switchTabPage() {
        stopTotpTick();
        View cached = tab < 4 ? pageCache[tab] : null;
        if (cached != null && pageCacheSelecting[tab] == selecting) {
            pageHost.removeAllViews();
            if (cached.getParent() != null)
                ((ViewGroup) cached.getParent()).removeView(cached);
            pageHost.addView(cached, lp(-1, -1));
            if (tab == 1) restartTotpTick();
            refreshMultiBar();
            return;
        }
        renderPage();
    }

    void restartTotpTick() {
        if (totpTick == null) return;
        handler.removeCallbacks(totpTick);
        totpTick.run();
    }

    /** 多选操作卡固定在悬浮栏上方：与内容列同宽对齐（左右 20dp），
     *  扁平 tonal、大圆角完整可见、零阴影；滚动列表时始终够得着。 */
    void refreshMultiBar() {
        if (mainFrame == null) return;
        boolean wasShowing = multiView != null;
        if (multiView != null) { mainFrame.removeView(multiView); multiView = null; }
        if (!selecting || (tab != 0 && tab != 2 && tab != 3)) return;
        multiView = multiBar(tab == 0 ? "login"
                : tab == 2 ? "passkey" : "card");
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-1, -2);
        mp.gravity = Gravity.BOTTOM;
        mp.setMargins(dp(20), 0, dp(20),
                dp(navStyle() == 1 ? bottomBarHeightDp() + 12 : 90)
                        + effNavInset()); // 菜单栏上方留 12dp 间隔
        mainFrame.addView(multiView, mp);
        if (!wasShowing) sheetIn(multiView);
    }

    /** 各页同一套头部：标题收一档低调（26sp），按可用宽度自动缩放一行完整，
     *  中英日韩/大字体不换行不截断；整行控件统一 52dp 等高、同一中心水平线。 */
    LinearLayout header(String title, View right) {
        LinearLayout h = row();
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setMinimumHeight(dp(52));
        TextView t = tv(title, 26, INK, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        fitOneLine(t, 26, 17);
        h.addView(t, new LinearLayout.LayoutParams(0, dp(52), 1));
        if (right != null) h.addView(right);
        h.setPadding(0, 0, 0, dp(14));
        return h;
    }

    /** + 圆钮：与头部收藏胶囊同为 52dp 等高，中心线对齐。 */
    TextView fab(String s) {
        TextView t = pillButton(s, ACCENT_SOFT, ACCENT);
        fontSize(t, 22);
        t.setPadding(0, 0, 0, 0);
        t.setBackground(round(ACCENT_SOFT, 26));
        t.setLayoutParams(lp(dp(52), dp(52)));
        return t;
    }

    // ---------- 密码页 ----------
    View passwordsPage() {
        LinearLayout c = col();
        LinearLayout h = header(t("密码"), null);
        // 隐私隐藏快捷眼：与收藏星、+ 同为 52dp 等高同一中心线；
        // 开=闭眼主题色（卡片按隐藏组显示），关=睁眼次级色
        ImageView eyeBtn = icon(hideAccounts() ? R.drawable.ic_eye_off
                : R.drawable.ic_eye, hideAccounts() ? ACCENT : SUB, 26);
        eyeBtn.setPadding(dp(13), dp(13), dp(13), dp(13));
        eyeBtn.setBackground(round(hideAccounts() ? ACCENT_SOFT : CARD2, 26));
        eyeBtn.setContentDescription(t("隐藏账号"));
        eyeBtn.setOnClickListener(v -> {
            setHideAccounts(!hideAccounts());
            setIcon(eyeBtn, hideAccounts() ? R.drawable.ic_eye_off
                    : R.drawable.ic_eye, hideAccounts() ? ACCENT : SUB);
            eyeBtn.setBackground(round(hideAccounts() ? ACCENT_SOFT : CARD2, 26));
            refreshListOnly();
        });
        h.addView(eyeBtn, lpM(dp(52), dp(52), 0, 0, 10, 0));
        // 收藏筛选只留星星圆钮（隐藏文字），与 + 同为 52dp 等高同一中心线；
        // 选中实心星+软色底，未选描边星
        ImageView favBtn = icon(favOnly ? R.drawable.ic_star_filled
                : R.drawable.ic_star, favOnly ? ACCENT : SUB, 26);
        favBtn.setPadding(dp(13), dp(13), dp(13), dp(13));
        favBtn.setBackground(round(favOnly ? ACCENT_SOFT : CARD2, 26));
        favBtn.setContentDescription(t("收藏"));
        favBtn.setOnClickListener(v -> {
            favOnly = !favOnly;
            setIcon(favBtn, favOnly ? R.drawable.ic_star_filled
                    : R.drawable.ic_star, favOnly ? ACCENT : SUB);
            favBtn.setBackground(round(favOnly ? ACCENT_SOFT : CARD2, 26));
            refreshListOnly();
        });
        h.addView(favBtn, lpM(dp(52), dp(52), 0, 0, 10, 0));
        TextView add = fab("＋");
        add.setContentDescription(t("新增"));
        add.setOnClickListener(v -> {
            // 文件夹内新建自动归入该文件夹（同一网站多账号归一类的用法），
            // 标题聚焦键盘弹出
            presetFolderId = folderById(folderFilter) != null ? folderFilter : null;
            focusTitleOnOpen = true;
            editItem(null, "login");
        });
        h.addView(add);
        c.addView(h);
        // 搜索
        LinearLayout search = row();
        search.setBackground(round(CARD2, 28));
        search.setPadding(dp(16), 0, dp(16), 0);
        search.addView(icon(R.drawable.ic_search, SUB, 22));
        EditText q = new EditText(this);
        q.setIncludeFontPadding(true);
        q.setHint(t("搜索标题 / 账号 / 手机号"));
        q.setText(query); fontSize(q, 16); q.setTextColor(INK); q.setHintTextColor(SUB);
        q.setBackground(null); q.setSingleLine(true);
        q.setPadding(dp(10), 0, 0, 0);
        q.setGravity(Gravity.CENTER_VERTICAL);
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            public void onTextChanged(CharSequence s, int a, int b, int d) {}
            public void afterTextChanged(Editable s) {
                if (s.toString().equals(query)) return;
                query = s.toString();
                if (searchRefresh != null) handler.removeCallbacks(searchRefresh);
                searchRefresh = MainActivity.this::refreshListOnly;
                handler.postDelayed(searchRefresh, 120);
            }
        });
        search.addView(q, new LinearLayout.LayoutParams(0, dp(52), 1));
        c.addView(search, lp(-1, dp(52)));
        // 分类文件夹板块：横向 chips（全部/各文件夹/+），未分类不设 chip，
        // 无文件夹时只留创建入口一行不占大版面；操作即时刷新所见即所得
        LinearLayout folderWrap = col();
        folderWrap.setTag("folderbar");
        c.addView(folderWrap);
        fillFolderBar(folderWrap);
        LinearLayout list = col();
        list.setTag("list");
        c.addView(list);
        fillLoginList(list);
        return pullRefreshPage(c);
    }

    void refreshListOnly() {
        View bar = pageHost.findViewWithTag("folderbar");
        if (bar instanceof LinearLayout) fillFolderBar((LinearLayout) bar);
        View list = pageHost.findViewWithTag("list");
        if (list instanceof LinearLayout) fillLoginList((LinearLayout) list);
        refreshMultiBar();
    }

    List<Vault.Item> filtered(String type) {
        List<Vault.Item> out = new ArrayList<>();
        boolean passkeyPage = "passkey".equals(type);
        String q = (passkeyPage ? passkeyQuery : query)
                .trim().toLowerCase();
        String activeFolder = passkeyPage ? passkeyFolderFilter : folderFilter;
        boolean activeFav = passkeyPage ? passkeyFavOnly : favOnly;
        for (Vault.Item i : vault.items) {
            boolean inType = type.equals(i.type)
                    || ("login".equals(type) && !passkeyTabVisible()
                            && "passkey".equals(i.type));
            if (i.deleted || !inType) continue;
            if (ExportRecord.isHiddenCredential(i)) continue;
            if (q.isEmpty() && ("login".equals(type) || passkeyPage)) {
                // 收藏与分类文件夹正交：两个过滤叠加
                if (activeFav && !i.fav) continue;
                String fid = i.folderId == null ? "" : i.folderId;
                if ("none".equals(activeFolder)) {
                    if (!fid.isEmpty()) continue;
                } else if (!activeFolder.isEmpty()
                        && !activeFolder.equals(fid)) continue;
            }
            if (!q.isEmpty()) {
                // 搜索全局：跨文件夹找，网址/文件夹名不显示但可搜
                Vault.Folder fo = folderById(i.folderId);
                String hay = i.title + " " + i.user + " "
                        + (i.phone == null ? "" : i.phone) + " " + i.url + " "
                        + i.passkeyRpId + " " + i.passkeyDisplayName + " "
                        + ("passkey".equals(i.type) ? t("通行密钥") : "")
                        + " " + i.noteText() + " "
                        + (fo == null ? "" : fo.name);
                if (!hay.toLowerCase().contains(q)) continue;
            }
            out.add(i);
        }
        out.sort((a, b) -> {
            if (a.fav != b.fav) return a.fav ? -1 : 1;
            return a.title.compareToIgnoreCase(b.title);
        });
        return out;
    }

    void fillLoginList(LinearLayout list) {
        list.removeAllViews();
        List<Vault.Item> items = filtered("login");
        if (items.isEmpty()) {
            if (!query.trim().isEmpty())
                list.addView(tv(t("没搜到"), 15, SUB, false), lpM(-2, -2, 4, 28, 0, 0));
            else if (folderById(folderFilter) != null || "none".equals(folderFilter))
                list.addView(tv(t("这里还没有条目"), 15, SUB, false),
                        lpM(-2, -2, 4, 28, 0, 0));
            return;
        }
        for (Vault.Item i : items) list.addView(itemCard(i));
    }

    View itemCard(Vault.Item i) {
        LinearLayout card = row();
        boolean sel = selecting && selected.contains(i.id);
        card.setBackground(round(sel ? ACCENT_SOFT : CARD, 28));
        // 化繁为简：卡上头像+卡片显示选中的行，右侧快捷复制图标；
        // 文件夹小标/收藏星不显示（功能在长按菜单与编辑页）
        card.setPadding(dp(20), dp(14), dp(selecting ? 20 : 10), dp(14));
        if (selecting) {
            card.addView(checkCircle(sel, false), lpM(dp(30), dp(30), 0, 0, 14, 0));
        } else {
            card.addView(entryAvatarView(i, 52, false),
                    lpM(dp(52), dp(52), 0, 0, 16, 0));
        }
        LinearLayout texts = col();
        // 卡片显示两组分别控制：隐藏账号开按隐藏组、关按正常组，
        // 顺序固定用户名→账号→手机号→网址，空字段不占行，第一行作
        // 主行大字粗体，其余小字次级行，网址单行省略。
        java.util.List<String> lines = new ArrayList<>();
        String[] fieldTexts = {
                i.title == null ? "" : i.title.trim(),
                i.user == null ? "" : i.user.trim(),
                i.phone == null ? "" : i.phone.trim(),
                i.url == null ? "" : i.url.trim()};
        boolean hideGroup = hideAccounts();
        for (int f = 0; f < 4; f++)
            if (cardShowField(hideGroup, f) && !fieldTexts[f].isEmpty())
                lines.add(fieldTexts[f]);
        if (lines.isEmpty()) lines.add(t("未命名"));
        if ("passkey".equals(i.type) && !hideGroup) {
            if (tab == 2) {
                String rp = i.passkeyRpId == null ? "" : i.passkeyRpId.trim();
                if (!rp.isEmpty() && !lines.contains(rp)
                        && !lines.contains("https://" + rp))
                    lines.add(rp);
            } else {
                lines.add(t("通行密钥"));
            }
        }
        for (int li = 0; li < lines.size(); li++) {
            boolean main = li == 0;
            TextView line = tv(lines.get(li), main ? 19 : 14,
                    main ? INK : SUB, main);
            line.setSingleLine(true);
            line.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(line);
        }
        card.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        if (!selecting) {
            // 右侧快捷复制：圆形 tonal 底，点按只复制密码不进编辑，
            // 点击圆形主题色高亮（唯一复制组件）
            if ("passkey".equals(i.type)) {
                ImageView keyIcon = icon(R.drawable.ic_key, ACCENT, 24);
                keyIcon.setBackground(round(ACCENT_SOFT, 22));
                keyIcon.setPadding(dp(10), dp(10), dp(10), dp(10));
                card.addView(keyIcon, lpM(dp(44), dp(44), 8, 0, 0, 0));
            } else {
                ImageView cp = copyButton(t("复制密码"),
                        () -> i.pass, "password");
                cp.setOnLongClickListener(v -> {
                    showItemMenu(i); return true;
                });
                card.addView(cp, lpM(dp(44), dp(44), 8, 0, 0, 0));
            }
        }
        card.setOnClickListener(v -> {
            if (selecting) {
                if (!selected.remove(i.id)) selected.add(i.id);
                boolean nowSel = selected.contains(i.id);
                card.setBackground(round(nowSel ? ACCENT_SOFT : CARD, 28));
                TextView check = (TextView) card.getChildAt(0);
                check.setText(nowSel ? "✓" : "");
                check.setTextColor(WHITE);
                check.setBackground(nowSel ? round(ACCENT, 14)
                        : roundStroke(0x00000000, 14, OUTLINE));
                refreshMultiBar();
            } else editItem(i, i.type);
        });
        card.setOnLongClickListener(v -> {
            // 长按先出菜单（编辑/复制/移动到文件夹/多选/删除），
            // 多选收进菜单入口，与现有长按多选习惯不打架
            if (!selecting) showItemMenu(i);
            return true;
        });
        LinearLayout wrap = col();
        wrap.addView(card, lpM(-1, -2, 0, 12, 0, 0));
        return wrap;
    }

    /** 分类文件夹板块：全部/各文件夹（图标+名称）/+ 纯圆钮，
     *  横向滚动 chips。未归类条目在「全部」里可见，不设未分类 chip。
     *  全部操作原地刷新板块与列表，所见即所得不闪不跳。 */
    void fillFolderBar(LinearLayout wrap) { fillFolderBar(wrap, 0); }
    void fillFolderBar(LinearLayout wrap, boolean totpPage) {
        fillFolderBar(wrap, totpPage ? 1 : 0);
    }

    /** 分类文件夹 chips 唯一实现：密码/验证/通行密钥页整套复制同一逻辑版式，
     *  文件夹数据共用一份；增删改清其他列表页缓存，三页同步。 */
    void fillFolderBar(LinearLayout wrap, int mode) {
        wrap.removeAllViews();
        String filter = mode == 1 ? totpFolderFilter
                : mode == 2 ? passkeyFolderFilter : folderFilter;
        Runnable refresh = () -> {
            for (int i = 0; i < 3; i++) if (i != mode) pageCache[i] = null;
            if (mode == 1) refreshTotpListOnly();
            else if (mode == 2) refreshPasskeyListOnly();
            else refreshListOnly();
        };
        LinearLayout chips = row();
        chips.setPadding(0, dp(12), 0, dp(2));
        int allCount = mode == 1 ? totpCount()
                : mode == 2 ? passkeyCount() : loginCount();
        chips.addView(folderChip(0, t("全部"), allCount,
                filter.isEmpty(), ACCENT, v -> {
                    if (mode == 1) totpFolderFilter = "";
                    else if (mode == 2) passkeyFolderFilter = "";
                    else folderFilter = "";
                    refresh.run();
                }, null));
        for (Vault.Folder f : vault.folders) {
            if (f.deleted) continue;
            final Vault.Folder fo = f;
            chips.addView(folderChip(folderIconRes(fo.icon), fo.name,
                    folderCount(fo.id, mode), fo.id.equals(filter),
                    folderAccent(fo), v -> {
                        if (mode == 1) totpFolderFilter = fo.id;
                        else if (mode == 2) passkeyFolderFilter = fo.id;
                        else folderFilter = fo.id;
                        refresh.run();
                    }, v -> {
                        // 长按文件夹 chip 改名/换图标/换色/删除
                        showFolderEditor(fo, saved -> {
                            if (saved == null) {
                                if (fo.id.equals(folderFilter)) folderFilter = "";
                                if (fo.id.equals(totpFolderFilter))
                                    totpFolderFilter = "";
                                if (fo.id.equals(passkeyFolderFilter))
                                    passkeyFolderFilter = "";
                            }
                            refresh.run();
                        });
                        return true;
                    }));
        }
        // 创建入口只留一个纯 + 圆钮，无文字
        TextView create = pillButton("＋", CARD2, ACCENT);
        fontSize(create, 20);
        create.setPadding(0, 0, 0, 0);
        create.setBackground(round(CARD2, 24));
        create.setContentDescription(t("分类文件夹") + " · " + t("创建文件夹"));
        create.setOnClickListener(v -> showFolderEditor(null, saved -> {
            if (saved != null) {
                if (mode == 1) totpFolderFilter = saved.id;
                else if (mode == 2) passkeyFolderFilter = saved.id;
                else folderFilter = saved.id;
            }
            refresh.run();
        }));
        chips.addView(create, lpM(dp(48), dp(48), 0, 0, 0, 0));
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.addView(chips);
        wrap.addView(hsv, lp(-1, -2));
    }

    View folderChip(int iconRes, String label, int count, boolean selected,
            int accent, View.OnClickListener click,
            View.OnLongClickListener longClick) {
        LinearLayout chip = row();
        chip.setBackground(round(selected ? accent : CARD2, 24));
        chip.setPadding(dp(14), 0, dp(14), 0);
        if (iconRes != 0)
            chip.addView(icon(iconRes, selected ? WHITE : accent, 18),
                    lpM(dp(18), dp(18), 0, 0, 6, 0));
        TextView name = tv(label, 14, selected ? WHITE : INK, true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setMaxEms(8);
        chip.addView(name);
        chip.setContentDescription(label);
        chip.setOnClickListener(click);
        if (longClick != null) chip.setOnLongClickListener(longClick);
        LinearLayout wrap = col();
        wrap.addView(chip, lpM(-2, dp(48), 0, 0, 8, 0));
        return wrap;
    }

    /** 创建/编辑分类文件夹：名称 + 线条图标集 + 可选颜色（跟主题派生）。
     *  onSaved 回调保存后的文件夹；删除时回调 null（条目回未分类不删密码）。 */
    void showFolderEditor(Vault.Folder existing,
            java.util.function.Consumer<Vault.Folder> onSaved) {
        final String[] iconKey = {existing == null ? "folder" : existing.icon};
        final int[] color = {existing == null ? 0 : existing.color};
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(existing == null ? t("创建文件夹") : t("编辑文件夹"),
                19, INK, true));
        EditText name = input(t("文件夹名称"), false);
        name.setText(existing == null ? "" : existing.name);
        name.setBackground(round(CARD2, 16));
        card.addView(name, lpM(-1, dp(54), 0, 14, 0, 0));
        card.addView(tv(t("图标"), 13, SUB, true), lpM(-2, -2, 4, 16, 0, 8));
        LinearLayout iconGrid = col();
        final List<View> iconCells = new ArrayList<>();
        Runnable[] refreshIcons = new Runnable[1];
        for (int r = 0; r < 2; r++) {
            LinearLayout line = row();
            for (int k = 0; k < 4; k++) {
                final String key = FOLDER_ICON_KEYS[r * 4 + k];
                FrameLayout cell = new FrameLayout(this);
                ImageView iv = icon(folderIconRes(key), ACCENT, 24);
                FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(
                        dp(24), dp(24));
                ip.gravity = Gravity.CENTER;
                cell.addView(iv, ip);
                cell.setTag(key);
                cell.setOnClickListener(v -> {
                    iconKey[0] = key;
                    refreshIcons[0].run();
                });
                iconCells.add(cell);
                line.addView(cell, new LinearLayout.LayoutParams(0, dp(52), 1));
            }
            iconGrid.addView(line);
        }
        refreshIcons[0] = () -> {
            for (View cell : iconCells) {
                boolean sel = iconKey[0].equals(cell.getTag());
                cell.setBackground(sel ? round(ACCENT_SOFT, 16) : null);
                ((ImageView) ((FrameLayout) cell).getChildAt(0))
                        .setColorFilter(sel ? ACCENT : SUB);
            }
        };
        refreshIcons[0].run();
        card.addView(iconGrid);
        card.addView(tv(t("颜色"), 13, SUB, true), lpM(-2, -2, 4, 14, 0, 8));
        LinearLayout dots = row();
        final List<View> dotCells = new ArrayList<>();
        Runnable[] refreshDots = new Runnable[1];
        for (int ci = 0; ci < 6; ci++) {
            final int cIdx = ci;
            Vault.Folder probe = new Vault.Folder();
            probe.color = ci;
            View dot = new View(this);
            dot.setTag(ci);
            dot.setOnClickListener(v -> {
                color[0] = cIdx;
                refreshDots[0].run();
            });
            dotCells.add(dot);
            dots.addView(dot, lpM(dp(36), dp(36), 0, 0, 10, 0));
            dot.setBackground(round(folderAccent(probe), 18));
        }
        refreshDots[0] = () -> {
            for (View dot : dotCells) {
                int ci = (Integer) dot.getTag();
                Vault.Folder probe = new Vault.Folder();
                probe.color = ci;
                dot.setBackground(color[0] == ci
                        ? roundStroke(folderAccent(probe), 18, INK)
                        : round(folderAccent(probe), 18));
            }
        };
        refreshDots[0].run();
        card.addView(dots);
        TextView save = pillButton(t("保存"), ACCENT, WHITE);
        save.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) { toast("文件夹名称不能为空"); return; }
            for (Vault.Folder f : vault.folders)
                if (!f.deleted && f != existing && f.name.equals(n)) {
                    toast("已有同名文件夹");
                    return;
                }
            Vault.Folder f = existing == null ? new Vault.Folder() : existing;
            boolean changed = existing == null || !n.equals(f.name)
                    || !iconKey[0].equals(f.icon) || color[0] != f.color;
            f.name = n;
            f.icon = iconKey[0];
            f.color = color[0];
            if (existing == null) {
                touchNewFolder(f);
                vault.folders.add(f);
            } else if (changed) {
                touchFolder(f);
            }
            saveQuiet();
            dismissConfirm();
            if (onSaved != null) onSaved.accept(f);
        });
        card.addView(save, lpM(-1, dp(52), 0, 20, 0, 0));
        if (existing != null) {
            TextView del = pillButton(t("删除文件夹"), DANGER_SOFT, DANGER);
            final boolean[] armed = {false};
            del.setOnClickListener(v -> {
                if (!armed[0]) {
                    armed[0] = true;
                    del.setText(t("确认删除？条目回未分类，不删密码"));
                    fitOneLine(del, 15, 11);
                    return;
                }
                // 墓碑保留防同步复活；条目 folderId 不改写，界面按
                // 未分类显示，同步合并时统一清理，避免同 rev 分叉
                existing.deleted = true;
                touchFolder(existing);
                if (existing.id.equals(folderFilter)) folderFilter = "";
                if (existing.id.equals(totpFolderFilter))
                    totpFolderFilter = "";
                if (existing.id.equals(passkeyFolderFilter))
                    passkeyFolderFilter = "";
                saveQuiet();
                dismissConfirm();
                toast("文件夹已删除，条目回未分类");
                if (onSaved != null) onSaved.accept(null);
            });
            card.addView(del, lpM(-1, dp(52), 0, 10, 0, 0));
        }
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 10, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.CENTER;
        cp.setMargins(dp(28), dp(24), dp(28), dp(24));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        name.requestFocus();
    }

    /** 选择分类文件夹：未分类/已有文件夹/新建，单选回调 folderId（空=未分类）。 */
    void showFolderPicker(String currentId,
            java.util.function.Consumer<String> onPick) {
        showFolderPicker(currentId, 0, onPick);
    }
    void showFolderPicker(String currentId, boolean totpCounts,
            java.util.function.Consumer<String> onPick) {
        showFolderPicker(currentId, totpCounts ? 1 : 0, onPick);
    }
    void showFolderPicker(String currentId, int mode,
            java.util.function.Consumer<String> onPick) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(20), dp(22), dp(20), dp(16));
        card.addView(tv(t("分类文件夹"), 19, INK, true), lpM(-2, -2, 4, 0, 0, 8));
        LinearLayout list = col();
        list.addView(folderPickRow(0, t("未分类"), folderCount("", mode),
                currentId == null || currentId.isEmpty(), ACCENT, v -> {
                    dismissConfirm();
                    onPick.accept("");
                }));
        int visibleFolders = 0;
        for (Vault.Folder f : vault.folders) {
            if (f.deleted) continue;
            visibleFolders++;
            final Vault.Folder fo = f;
            list.addView(folderPickRow(folderIconRes(fo.icon), fo.name,
                    folderCount(fo.id, mode), fo.id.equals(currentId),
                    folderAccent(fo), v -> {
                        dismissConfirm();
                        onPick.accept(fo.id);
                    }));
        }
        list.addView(addOptionRow(R.drawable.ic_plus, t("新建文件夹"), "", v -> {
            dismissConfirm();
            showFolderEditor(null, saved -> {
                if (saved != null) onPick.accept(saved.id);
            });
        }));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(list);
        card.addView(sv, lp(-1, visibleFolders > 5 ? dp(420) : -2));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 14, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }

    View folderPickRow(int iconRes, String label, int count, boolean selected,
            int accent, View.OnClickListener click) {
        LinearLayout r = row();
        r.setBackground(round(selected ? ACCENT_SOFT : CARD2, 24));
        r.setPadding(dp(18), dp(14), dp(18), dp(14));
        if (iconRes != 0)
            r.addView(icon(iconRes, accent, 24), lpM(dp(24), dp(24), 0, 0, 14, 0));
        TextView name = tv(label, 16, INK, true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(tv(count + t(" 条"), 13, SUB, false));
        if (selected) r.addView(tv("✓", 17, ACCENT, true), lpM(-2, -2, 10, 0, 0, 0));
        r.setOnClickListener(click);
        LinearLayout wrap = col();
        wrap.addView(r, lpM(-1, -2, 0, 8, 0, 0));
        return wrap;
    }

    /** 密码卡长按菜单：编辑/复制/移动到文件夹/多选/删除。 */
    void showItemMenu(Vault.Item i) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(20), dp(22), dp(20), dp(16));
        TextView head = tv(i.title.isEmpty() ? t("未命名") : i.title, 17, INK, true);
        head.setSingleLine(true);
        head.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(head, lpM(-1, -2, 4, 0, 4, 4));
        if (!i.user.isEmpty()) {
            TextView sub = tv(i.user, 13, SUB, false);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(sub, lpM(-1, -2, 4, 0, 4, 4));
        }
        card.addView(addOptionRow(R.drawable.ic_edit, t("编辑"), "", v -> {
            dismissConfirm();
            editItem(i, i.type);
        }));
        // 复制顺序按登录流程：账号 → 手机号 → 密码
        if (!i.user.isEmpty())
            card.addView(addCopyOptionRow(t("复制账号"), () -> i.user, "account"));
        if (i.phone != null && !i.phone.isEmpty())
            card.addView(addCopyOptionRow(t("复制手机号"), () -> i.phone, "account"));
        if (!"passkey".equals(i.type) && !i.pass.isEmpty())
            card.addView(addCopyOptionRow(t("复制密码"), () -> i.pass, "password"));
        card.addView(addOptionRow(R.drawable.ic_folder, t("移动到文件夹"), "", v -> {
            dismissConfirm();
            showFolderPicker(i.folderId,
                    "passkey".equals(i.type) ? 2 : 0, fid -> {
                if (!fid.equals(i.folderId == null ? "" : i.folderId)) {
                    i.folderId = fid;
                    touchItem(i);
                    saveQuiet();
                }
                if (tab == 2) refreshPasskeyListOnly();
                else refreshListOnly();
                toast("已移动");
            });
        }));
        card.addView(addOptionRow(R.drawable.ic_shield, t("多选"), "", v -> {
            dismissConfirm();
            selecting = true;
            selected.clear();
            selected.add(i.id);
            renderPage();
        }));
        card.addView(addOptionRow(R.drawable.ic_trash, t("删除"), "", v -> {
            dismissConfirm();
            deleteItemRecord(i);
            saveQuiet();
            if (tab == 2) refreshPasskeyListOnly();
            else refreshListOnly();
        }));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 14, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }

    /** 多选操作卡统一模板（密码/通行密钥/卡包共用同一套）：与列表卡片同版式——
     *  扁平 tonal 青绿底、28 大圆角、零阴影；内含胶囊按钮，触控区够大。
     *  全选/取消全选主题青绿 · 已选N项次级 · 删除克制错误色 · 取消次级。 */
    View multiBar(String type) {
        LinearLayout bar = row();
        bar.setBackground(round(BAR, 28));
        bar.setPadding(dp(10), dp(10), dp(10), dp(10));
        bar.setClickable(true); // 挡住下层列表点按
        List<Vault.Item> all = filtered(type);
        boolean allSel = !all.isEmpty() && selected.size() >= all.size();
        TextView selAll = multiPill(allSel ? t("取消全选") : t("全选"), CARD2, ACCENT);
        selAll.setOnClickListener(v -> {
            if (allSel) selected.clear();
            else for (Vault.Item i : all) selected.add(i.id);
            renderPage();
        });
        bar.addView(selAll, lp(-2, dp(48)));
        TextView count = tv(t("已选 ") + selected.size() + t(" 项"), 14, SUB, true);
        count.setGravity(Gravity.CENTER);
        fitOneLine(count, 14, 11);
        bar.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        TextView del = multiPill(t("删除"),
                selected.isEmpty() ? CARD2 : DANGER_SOFT,
                selected.isEmpty() ? SUB : DANGER);
        del.setOnClickListener(v -> {
            if (selected.isEmpty()) return;
            for (Vault.Item i : vault.items)
                if (selected.contains(i.id) && !i.deleted)
                    deleteItemRecord(i);
            selected.clear(); selecting = false;
            saveQuiet(); renderPage();
        });
        bar.addView(del, lpM(-2, dp(48), 0, 0, 8, 0));
        TextView cancel = multiPill(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> { selecting = false; selected.clear(); renderPage(); });
        bar.addView(cancel, lp(-2, dp(48)));
        return bar;
    }

    /** 多选卡内胶囊按钮：与全 app pill 同圆角同字级，一行不截断。 */
    TextView multiPill(String s, int bg, int fg) {
        TextView t = tv(s, 15, fg, true);
        t.setGravity(Gravity.CENTER);
        fitOneLine(t, 15, 11);
        t.setBackground(round(bg, 24));
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setMinHeight(dp(48));
        return t;
    }

    @Override public void onBackPressed() {
        if (!afMode.isEmpty() && lockShowing) { setResult(RESULT_CANCELED); finish(); return; }
        if (confirmView != null) { dismissConfirm(); return; }
        if (selecting) { selecting = false; selected.clear(); renderPage(); return; }
        if (root.getChildCount() > 0 && root.getChildAt(0).getTag() != null
                && "overlay".equals(root.getChildAt(0).getTag())) {
            if (overlayBackAction != null) { Runnable r = overlayBackAction; overlayBackAction = null; r.run(); }
            else if (!afMode.isEmpty()) { setResult(RESULT_CANCELED); finish(); }
            else showMain();
            return;
        }
        super.onBackPressed();
    }

    // ---------- 编辑页（覆盖层） ----------
    void overlay(LinearLayout content) {
        overlayShowing = true;
        syncSystemBars();
        // overlayBackAction 由调用方在建页前设置，其余覆盖页保持 null 走 showMain
        stopTotpTick();
        root.removeAllViews();
        ScrollView sv = scrollPage(content, true);
        sv.setTag("overlay");
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    /** 子页标题行与五页头部同一套：整行 52dp，返回钮 48dp、标题自动缩放一行，
     *  返回/标题同一中心水平线，长语言不换行不截断。 */
    LinearLayout overlayHeader(String title) {
        LinearLayout h = row();
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setMinimumHeight(dp(52));
        ImageView back = icon(R.drawable.ic_back, INK, 24);
        back.setBackground(round(CARD2, 24));
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription(t("返回"));
        back.setOnClickListener(v -> {
            if (overlayBackAction != null) {
                Runnable r = overlayBackAction;
                overlayBackAction = null;
                r.run();
            } else showMain();
        });
        h.addView(back, lpM(dp(48), dp(48), 0, 0, 14, 0));
        TextView t = tv(title, 24, INK, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        fitOneLine(t, 24, 16);
        h.addView(t, new LinearLayout.LayoutParams(0, dp(52), 1));
        h.setPadding(0, 0, 0, dp(16));
        return h;
    }

    EditText field(LinearLayout c, String label, String value, boolean password) {
        c.addView(tv(label, 13, SUB, true), lpM(-2, -2, 4, 16, 0, 6));
        EditText e = input("", password);
        e.setText(value);
        if (password) {
            c.addView(passwordBox(e, CARD2), lp(-1, dp(54)));
        } else {
            e.setBackground(round(CARD2, 16));
            c.addView(e, lp(-1, dp(54)));
        }
        return e;
    }

    /** 带复制按钮的输入框：右侧圆形复制按钮复制当前内容（密码复制明文原值）。
     *  按钮不抢焦点；输入框右内边距留足，长文本不钻到按钮底下，
     *  与小眼睛/生成星同行排布不挤。 */
    EditText fieldWithCopy(LinearLayout c, String label, String value, boolean password) {
        c.addView(tv(label, 13, SUB, true), lpM(-2, -2, 4, 16, 0, 6));
        FrameLayout box = new FrameLayout(this);
        box.setBackground(round(CARD2, 16));
        EditText e = input("", password);
        e.setText(value);
        e.setBackground(null);
        e.setPadding(dp(16), 0,
                dp(TrailingIcons.textPaddingDp(password ? 3 : 1)), 0);
        box.addView(e, new FrameLayout.LayoutParams(-1, -1));
        ImageView cp = copyButton(t("复制") + label, () -> {
            String text = e.getText().toString();
            return password ? text : text.trim();
        }, password ? "password" : "account");
        addTrailing(box, cp, 0);
        if (password) {
            // 生成图标与复制图标并排，点开随机密码小弹窗
            ImageView gen = icon(R.drawable.ic_spark, ACCENT, 22);
            gen.setPadding(dp(11), dp(11), dp(11), dp(11));
            gen.setContentDescription(t("随机生成密码"));
            gen.setFocusable(false);
            gen.setOnClickListener(v -> showGenPopup(e));
            addTrailing(box, gen, 1);
            // 小眼睛与生成星、复制同行三槽：眼 / 星 / 复制
            addTrailing(box, eyeToggle(e), 2);
        }
        c.addView(box, lp(-1, dp(54)));
        return e;
    }

    /** 随机密码小弹窗：与确认窗同一套扁平 tonal 风格、零阴影。
     *  长度/选项与生成页同一份状态（genLen/genUpper/genDigit/genSymbol），
     *  生成逻辑共用 generate()，两处他改他改。 */
    void showGenPopup(EditText target) {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                        getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(target.getWindowToken(), 0);
        final String[] current = {generate()};
        genResult = current[0];
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(t("随机密码"), 19, INK, true));
        // 预览：等宽字体，长密码换行不截断
        TextView preview = tv(current[0], 18, INK, true);
        preview.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        preview.setBackground(round(CARD, 20));
        preview.setPadding(dp(16), dp(14), dp(16), dp(14));
        preview.setTextIsSelectable(true);
        fitGenText(preview, genLen, 18);
        // 预览固定高：拖长度时弹窗不长高缩矮，滑杆位置不动
        card.addView(preview, lpM(-1, dp(118), 0, 14, 0, 0));
        Runnable regen = () -> {
            current[0] = generate();
            genResult = current[0];
            fitGenText(preview, genLen, 18);
            preview.setText(current[0]);
        };
        // 长度粗滑杆 + 字符 chips：与生成页同一套控件同一份状态
        card.addView(genControls(regen));
        // 重新生成 / 使用此密码
        LinearLayout btns = row();
        TextView reBtn = pillButton(t("重新生成"), CARD2, ACCENT);
        fitOneLine(reBtn, 16, 12);
        reBtn.setOnClickListener(v -> regen.run());
        btns.addView(reBtn, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView use = pillButton(t("使用此密码"), ACCENT, WHITE);
        fitOneLine(use, 16, 12);
        use.setOnClickListener(v -> {
            target.setText(current[0]); // 直接覆盖填入，保存时真保存
            target.setSelection(current[0].length());
            dismissConfirm();
            toast("已填入密码");
        });
        LinearLayout.LayoutParams useLp =
                new LinearLayout.LayoutParams(0, dp(52), 1.2f);
        useLp.setMargins(dp(12), 0, 0, 0);
        btns.addView(use, useLp);
        card.addView(btns, lpM(-1, -2, 0, 18, 0, 0));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 10, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.CENTER;
        cp.setMargins(dp(28), dp(24), dp(28), dp(24));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim; // 返回键同样关弹窗，不改密码框
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    Vault.Item findItemById(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Vault.Item i : vault.items)
            if (!i.deleted && id.equals(i.id)) return i;
        return null;
    }

    // ---------- 分类文件夹 ----------
    Vault.Folder folderById(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Vault.Folder f : vault.folders)
            if (!f.deleted && id.equals(f.id)) return f;
        return null;
    }
    int folderCount(String folderId) { return folderCount(folderId, 0); }
    int folderCount(String folderId, int mode) {
        int n = 0;
        for (Vault.Item i : vault.items) {
            if (i.deleted) continue;
            if (ExportRecord.isHiddenCredential(i)) continue;
            boolean inScope = mode == 1 ? !i.totp.isEmpty()
                    : mode == 2 ? "passkey".equals(i.type)
                    : "login".equals(i.type)
                            || (!passkeyTabVisible()
                                    && "passkey".equals(i.type));
            if (inScope && folderId.equals(
                    i.folderId == null ? "" : i.folderId)) n++;
        }
        return n;
    }
    int loginCount() {
        int n = 0;
        for (Vault.Item i : vault.items)
            if (!i.deleted && ("login".equals(i.type)
                    || (!passkeyTabVisible()
                            && "passkey".equals(i.type)))
                    && !ExportRecord.isHiddenCredential(i)) n++;
        return n;
    }
    int totpCount() {
        int n = 0;
        for (Vault.Item i : vault.items)
            if (!i.deleted && !i.totp.isEmpty()
                    && !ExportRecord.isHiddenCredential(i)) n++;
        return n;
    }
    static final String[] FOLDER_ICON_KEYS = {
            "folder", "work", "bank", "social", "shopping", "game", "mail", "key"};
    int folderIconRes(String key) {
        if (key == null) return R.drawable.ic_folder;
        switch (key) {
            case "work": return R.drawable.ic_work;
            case "bank": return R.drawable.ic_bank;
            case "social": return R.drawable.ic_social;
            case "shopping": return R.drawable.ic_shopping;
            case "game": return R.drawable.ic_game;
            case "mail": return R.drawable.ic_mail;
            case "key": return R.drawable.ic_key;
            default: return R.drawable.ic_folder;
        }
    }
    /** 文件夹色：0 跟主题派生，1..5 可选色相，深浅色下都 tonal 可读。 */
    int folderAccent(Vault.Folder f) {
        if (f == null || f.color <= 0) return ACCENT;
        float[] hues = {0, 210, 265, 150, 25, 340};
        return hsvC(hues[Math.min(f.color, 5)], isDarkTheme() ? 0.55f : 0.62f,
                isDarkTheme() ? 0.72f : 0.42f);
    }
    int folderSoft(Vault.Folder f) {
        if (f == null || f.color <= 0) return ACCENT_SOFT;
        float[] hues = {0, 210, 265, 150, 25, 340};
        return hsvC(hues[Math.min(f.color, 5)], isDarkTheme() ? 0.35f : 0.20f,
                isDarkTheme() ? 0.30f : 0.91f);
    }
    /** 按名找文件夹，没有就建（导入用，图标/颜色一并带）。 */
    Vault.Folder findOrCreateFolder(String name, String iconKey, int color) {
        if (name == null || name.trim().isEmpty()) return null;
        for (Vault.Folder f : vault.folders)
            if (!f.deleted && f.name.trim().equalsIgnoreCase(name.trim()))
                return f;
        Vault.Folder f = new Vault.Folder();
        f.name = name.trim();
        if (iconKey != null && !iconKey.isEmpty()) f.icon = iconKey;
        f.color = color;
        touchNewFolder(f);
        vault.folders.add(f);
        return f;
    }

    /** 到期预警：倒计时最后 5 秒码与倒计时平滑变红 + 轻脉冲，
     *  新周期恢复主题色。state[0] 记当前是否预警，只在跨阈值时动画。 */
    void applyExpiryStyle(TextView code, TextView count, int remain, int[] state) {
        boolean warn = remain <= 5;
        if (warn == (state[0] == 1)) {
            if (warn) pulseOnce(code);
            return;
        }
        state[0] = warn ? 1 : 0;
        final int codeFrom = warn ? ACCENT_DARK : DANGER;
        final int codeTo = warn ? DANGER : ACCENT_DARK;
        final int countFrom = warn ? SUB : DANGER;
        final int countTo = warn ? DANGER : SUB;
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(450);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            code.setTextColor(lerpColor(codeFrom, codeTo, f));
            count.setTextColor(lerpColor(countFrom, countTo, f));
        });
        anim.start();
        if (warn) pulseOnce(code);
        else { code.setScaleX(1f); code.setScaleY(1f); }
    }

    void pulseOnce(TextView code) {
        code.setPivotX(0);
        code.setPivotY(code.getHeight() / 2f);
        code.animate().scaleX(1.035f).scaleY(1.035f).setDuration(180)
                .withEndAction(() -> code.animate().scaleX(1f).scaleY(1f)
                        .setDuration(260).start())
                .start();
    }

    /** 验证卡整套文字状态与动态的唯一实现：小标题层级（14sp 次级色一行
     *  自动缩放不换行）+ 验证码大字主角（30sp 带空格分组）+ 倒计时秒数，
     *  最后 5 秒变红脉冲、新周期恢复。验证页/绑定卡/选择验证器/迁移确认
     *  全部复制粘贴这一套，不另做。 */
    class TotpRow {
        LinearLayout view;
        TextView code, count;
    }
    /** 验证卡标题：服务名 · 账号邮箱（隐藏账号时 displayTotpTitle 藏邮箱段）。 */
    String totpDisplayName(Vault.Item i) {
        if (i == null) return "";
        String title = i.title == null ? "" : i.title;
        String user = i.user == null ? "" : i.user.trim();
        if (user.isEmpty() || title.contains(user)) return title;
        return title.isEmpty() ? user : title + " · " + user;
    }
    String totpDisplayName(Totp.Parsed p) {
        if (p == null) return "";
        if (p.account == null || p.account.isEmpty()
                || p.name.contains(p.account)) return p.name;
        return p.name.isEmpty() ? p.account : p.name + " · " + p.account;
    }
    /** 身份认领显示名：标题/账号都空时明示未命名，不拿密钥猜身份。 */
    String totpIdentityName(Vault.Item i) {
        String name = totpDisplayName(i);
        return name == null || name.trim().isEmpty()
                ? t("未命名") : name.trim();
    }
    /** 重复密钥明示认领到哪一条（标题 · 账号），不只说已存在。 */
    void toastTotpExists(String secret) {
        Vault.Item ex = findTotpBySecret(secret, false);
        toast(ex == null ? t("这个验证器已存在")
                : t("已存在：") + totpIdentityName(ex));
    }
    TotpRow totpCardRow(String title, String tag) {
        return totpCardRow(title, tag, null);
    }
    TotpRow totpCardRow(String title, String tag, Vault.Item avatarItem) {
        TotpRow r = new TotpRow();
        r.view = row();
        if (avatarItem != null)
            r.view.addView(entryAvatarView(avatarItem, 44, false),
                    lpM(dp(44), dp(44), 0, 0, 14, 0));
        LinearLayout texts = col();
        LinearLayout titleLine = row();
        TextView t = tv(displayTotpTitle(title), 14, SUB, false);
        fitOneLine(t, 14, 11);
        titleLine.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (tag != null && !tag.isEmpty())
            titleLine.addView(tv(tag, 12, DANGER, true), lpM(-2, -2, 8, 0, 0, 0));
        texts.addView(titleLine);
        r.code = tv("", 30, ACCENT_DARK, true);
        texts.addView(r.code);
        r.view.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        r.count = tv("", 15, SUB, true);
        r.count.setGravity(Gravity.CENTER);
        r.count.setMinWidth(dp(28));
        r.view.addView(r.count);
        return r;
    }
    static String groupCode(String code) {
        int half = code.length() / 2;
        return code.substring(0, half) + " " + code.substring(half);
    }
    /** 启动一组验证码 tick：每秒跳倒计时、跨周期换码、到期变红脉冲，
     *  对齐整秒不漂移。返回 tick，调用方关闭时 removeCallbacks 停表不漏。 */
    Runnable startCodeTick(Totp.Parsed[] parsed, TextView[] codes,
            TextView[] counts) {
        final long[] shown = new long[parsed.length];
        java.util.Arrays.fill(shown, -1);
        final int[][] warnStates = new int[parsed.length][1];
        Runnable tick = new Runnable() {
            public void run() {
                long nowMs = System.currentTimeMillis();
                long now = nowMs / 1000;
                for (int k = 0; k < parsed.length; k++) {
                    int period = parsed[k].period;
                    long counter = now / period;
                    if (counter != shown[k]) {
                        shown[k] = counter;
                        codes[k].setText(groupCode(Totp.code(parsed[k], now)));
                    }
                    int remain = (int) (period - (now % period));
                    counts[k].setText(String.valueOf(remain));
                    applyExpiryStyle(codes[k], counts[k], remain, warnStates[k]);
                }
                handler.postDelayed(this, 1000 - (nowMs % 1000) + 10);
            }
        };
        tick.run();
        return tick;
    }

    /** 绑定已有验证器区：未绑定给入口；已绑定显示同一份数据的动态码+倒计时
     *  （点卡复制，含到期变红）；绑定的条目被删则明确提示失效。 */
    void refreshBindBox(LinearLayout box, String[] bindId, Vault.Item self) {
        box.removeAllViews();
        stopTotpTick();
        if (bindId[0] == null || bindId[0].isEmpty()) {
            TextView btn = pillButton(t("绑定已有验证器"), CARD2, ACCENT);
            btn.setOnClickListener(v -> showBindPicker(box, bindId, self));
            box.addView(btn, lpM(-1, dp(52), 0, 12, 0, 0));
            return;
        }
        Vault.Item bound = findItemById(bindId[0]);
        boolean dead = BindLogic.isDead(bindId[0], bound != null,
                bound != null && bound.totp.isEmpty());
        LinearLayout card = col();
        card.setBackground(round(dead ? DANGER_SOFT : CARD, 28));
        card.setPadding(dp(20), dp(16), dp(20), dp(16));
        if (dead) {
            // 失效是例外：横幅显眼可点，直接进重新绑定，不藏长按
            card.addView(tv(t("绑定的验证器已失效 · 点此重新绑定"),
                    15, DANGER, true));
            card.setContentDescription(t("绑定的验证器已失效 · 点此重新绑定"));
            card.setOnClickListener(v -> showRebindOptions(box, bindId, self));
        } else {
            TotpRow tr = totpCardRow(totpDisplayName(bound), "", bound);
            card.addView(tr.view);
            final Totp.Parsed pp = Totp.parse(bound.totp);
            card.setContentDescription(t("复制验证码") + "，" + t("长按换绑或解绑"));
            card.setOnClickListener(v -> copyWithFlash(card, CARD,
                    lerpColor(CARD, ACCENT, 0.45f),
                    lerpColor(CARD, DANGER, 0.45f), 28, 0,
                    () -> Totp.code(pp, System.currentTimeMillis() / 1000),
                    "totp", null));
            totpTick = startCodeTick(new Totp.Parsed[]{pp},
                    new TextView[]{tr.code}, new TextView[]{tr.count});
        }
        // 未失效绑定卡只显示关联关系本身，不摆换绑/解绑按钮；
        // 长按卡片出菜单换绑/解绑（失效横幅另有点按入口）
        card.setOnLongClickListener(v -> {
            showBindMenu(box, bindId, self);
            return true;
        });
        box.addView(card, lpM(-1, -2, 0, 12, 0, 0));
    }

    /** 失效重新绑定：选已有 / 扫码添加 / 手动添加 / 解绑，一页选完。 */
    void showRebindOptions(LinearLayout box, String[] bindId, Vault.Item self) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(20), dp(22), dp(20), dp(16));
        card.addView(tv(t("重新绑定验证器"), 19, INK, true),
                lpM(-2, -2, 4, 0, 0, 8));
        card.addView(addOptionRow(R.drawable.ic_link, t("选择已有验证器"), "",
                v -> { dismissConfirm(); showBindPicker(box, bindId, self); }));
        card.addView(addOptionRow(R.drawable.ic_scan, t("扫码添加并绑定"), "",
                v -> {
                    dismissConfirm();
                    pendingRebindBox = box;
                    pendingRebindId = bindId;
                    pendingRebindSelf = self;
                    startScan(null, "rebind");
                }));
        card.addView(addOptionRow(R.drawable.ic_edit, t("手动添加并绑定"), "",
                v -> { dismissConfirm(); showManualRebind(box, bindId, self); }));
        card.addView(addOptionRow(R.drawable.ic_shield, t("解绑"), "",
                v -> {
                    bindId[0] = "";
                    dismissConfirm();
                    refreshBindBox(box, bindId, self);
                }));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 14, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }

    /** 手动添加并绑定：标题/账号/网址/密钥，身份先认领当前记录。 */
    void showManualRebind(LinearLayout box, String[] bindId, Vault.Item self) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(20), dp(22), dp(20), dp(16));
        card.addView(tv(t("手动添加并绑定"), 19, INK, true),
                lpM(-2, -2, 4, 0, 0, 4));
        EditText title = field(card, t("标题"),
                self == null ? "" : self.title, false);
        EditText account = field(card, t("账号（邮箱）"),
                self == null ? "" : self.user, false);
        EditText website = field(card, t("网址（可空）"),
                self == null ? "" : self.url, false);
        website.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        EditText secret = field(card, t("密钥"), "", true);
        card.addView(tv(t("基于时间") + " · 30 " + t("秒") + " · 6 "
                        + t("位") + " · SHA1，"
                        + t("也可粘贴 otpauth 链接，自动识别"),
                12, SUB, false), lpM(-2, -2, 4, 6, 0, 0));
        TextView save = pillButton(t("保存并绑定"), ACCENT, WHITE);
        save.setOnClickListener(v -> {
            Totp.Parsed p = Totp.parse(secret.getText().toString().trim());
            if (p.secret.isEmpty()) { toast("密钥不能为空"); return; }
            if (p.hotp) { toast("暂不支持 HOTP 计数器型"); return; }
            String site = Totp.normalizeWebsiteUrl(
                    website.getText().toString());
            if (site == null) {
                toast("网址请填 https 网站，otpauth 链接填密钥框");
                website.requestFocus();
                return;
            }
            String ti = Totp.claimIdentity(
                    title.getText().toString(), p.name,
                    self == null ? "" : self.title,
                    Totp.hostIdentity(site));
            if (ti.isEmpty()) { toast("标题不能为空"); return; }
            String ac = Totp.claimIdentity(
                    account.getText().toString(), p.account,
                    self == null ? "" : self.user);
            dismissConfirm();
            createAndBindTotp(box, bindId, self, p, ti, ac, site);
        });
        card.addView(save, lpM(-1, dp(52), 0, 16, 0, 0));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 10, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }

    /** 新增验证器并自动绑回当前登录记录：密钥已存在则绑已有条目，
     *  不重复建；新条目落库后替换失效绑定，页内动态码立即回来。 */
    void createAndBindTotp(LinearLayout box, String[] bindId, Vault.Item self,
            Totp.Parsed p, String title, String account, String website) {
        Vault.Item existing = null;
        for (Vault.Item i : vault.items)
            if (!i.deleted && "totp".equals(i.type) && !i.totp.isEmpty()
                    && p.secret.equals(Totp.parse(i.totp).secret)) {
                existing = i;
                break;
            }
        String createdId = "";
        Vault.Item bound = existing;
        if (existing == null) {
            Vault.Item i = new Vault.Item();
            i.type = "totp";
            i.url = Totp.claimIdentity(
                    Totp.normalizeWebsiteUrl(website),
                    self == null ? "" : self.url);
            i.title = Totp.claimIdentity(title, p.name,
                    self == null ? "" : self.title,
                    Totp.hostIdentity(i.url), t("验证器"));
            i.user = Totp.claimIdentity(account, p.account,
                    self == null ? "" : self.user);
            if (p.issuer.isEmpty()) p.issuer = i.title;
            if (p.account.isEmpty()) p.account = i.user;
            if (p.name.isEmpty()) p.name = i.title;
            i.totp = p.storeValue();
            bound = i;
            if (self != null && folderById(self.folderId) != null)
                i.folderId = self.folderId;
            touchNewItem(i);
            vault.items.add(i);
            createdId = i.id;
            saveQuiet();
        }
        bindId[0] = BindLogic.rebind(bindId[0],
                BindLogic.autoBindTarget(
                        existing == null ? "" : existing.id, createdId));
        refreshBindBox(box, bindId, self);
        toast(t("已重新绑定：") + totpIdentityName(bound));
    }

    /** 长按绑定卡菜单：换绑/解绑收在这里，不占绑定卡版面。 */
    void showBindMenu(LinearLayout box, String[] bindId, Vault.Item self) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(20), dp(22), dp(20), dp(16));
        card.addView(addOptionRow(R.drawable.ic_link, t("换绑"), "",
                v -> { dismissConfirm(); showBindPicker(box, bindId, self); }));
        card.addView(addOptionRow(R.drawable.ic_shield, t("解绑"), "",
                v -> {
                    bindId[0] = "";
                    dismissConfirm();
                    refreshBindBox(box, bindId, self);
                }));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 14, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }

    /** 选择已有验证器：底部卡单选列表，与添加验证器选项同一套版式。 */
    void showBindPicker(LinearLayout box, String[] bindId, Vault.Item self) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(20), dp(22), dp(20), dp(16));
        card.addView(tv(t("选择验证器"), 19, INK, true), lpM(-2, -2, 4, 0, 0, 8));
        List<Vault.Item> cands = new ArrayList<>();
        for (Vault.Item i : vault.items)
            if (!i.deleted && "totp".equals(i.type) && !i.totp.isEmpty()
                    && !ExportRecord.isHiddenCredential(i)
                    && (self == null || !i.id.equals(self.id))) cands.add(i);
        final Runnable[] pickerTick = new Runnable[1];
        Runnable closePicker = () -> {
            // 关闭停表不漏；绑定卡 tick 恢复（refreshBindBox 重启）
            if (pickerTick[0] != null) handler.removeCallbacks(pickerTick[0]);
            dismissConfirm();
            refreshBindBox(box, bindId, self);
        };
        if (cands.isEmpty()) {
            card.addView(tv(t("还没有验证器，先去验证页添加"), 14, SUB, false),
                    lpM(-2, -2, 4, 8, 4, 8));
        } else {
            // 每项直接复制粘贴验证卡：邮箱小字一行、验证码大字、倒计时
            // 每秒跳、最后 5 秒变红脉冲，同一逻辑同一版式
            LinearLayout list = col();
            int n = cands.size();
            Totp.Parsed[] parsed = new Totp.Parsed[n];
            TextView[] codes = new TextView[n];
            TextView[] counts = new TextView[n];
            for (int k = 0; k < n; k++) {
                Vault.Item cand = cands.get(k);
                parsed[k] = Totp.parse(cand.totp);
                TotpRow tr = totpCardRow(totpDisplayName(cand), "", cand);
                codes[k] = tr.code;
                counts[k] = tr.count;
                tr.view.setBackground(round(CARD2, 24));
                tr.view.setPadding(dp(18), dp(14), dp(18), dp(14));
                tr.view.setOnClickListener(v -> {
                    if (pickerTick[0] != null)
                        handler.removeCallbacks(pickerTick[0]);
                    bindId[0] = cand.id;
                    dismissConfirm();
                    refreshBindBox(box, bindId, self);
                });
                LinearLayout wrap = col();
                wrap.addView(tr.view, lpM(-1, -2, 0, 8, 0, 0));
                list.addView(wrap);
            }
            ScrollView sv = new ScrollView(this);
            sv.setVerticalScrollBarEnabled(false);
            sv.addView(list);
            card.addView(sv, lp(-1, n > 4 ? dp(420) : -2));
            pickerTick[0] = startCodeTick(parsed, codes, counts);
            dialogTick = pickerTick[0];
        }
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> closePicker.run());
        card.addView(cancel, lpM(-1, dp(52), 0, 14, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> closePicker.run());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }

    /** 编辑页分类文件夹选择行：密码与验证器同一套，点开单选/新建。 */
    void addFolderRow(LinearLayout c, final String[] folderId,
            boolean totpCounts) {
        c.addView(tv(t("文件夹"), 13, SUB, true), lpM(-2, -2, 4, 16, 0, 6));
        final LinearLayout folderRow = row();
        folderRow.setBackground(round(CARD2, 16));
        folderRow.setPadding(dp(16), 0, dp(12), 0);
        Runnable[] refreshFolderRow = new Runnable[1];
        refreshFolderRow[0] = () -> {
            folderRow.removeAllViews();
            Vault.Folder fo = folderById(folderId[0]);
            if (fo != null)
                folderRow.addView(icon(folderIconRes(fo.icon),
                        folderAccent(fo), 20), lpM(dp(20), dp(20), 0, 0, 10, 0));
            TextView fn = tv(fo == null ? t("未分类") : fo.name, 16, INK, false);
            fn.setSingleLine(true);
            fn.setEllipsize(android.text.TextUtils.TruncateAt.END);
            folderRow.addView(fn, new LinearLayout.LayoutParams(0, -2, 1));
            folderRow.addView(icon(R.drawable.ic_chevron, SUB, 18),
                    lp(dp(18), dp(18)));
        };
        refreshFolderRow[0].run();
        folderRow.setContentDescription(t("分类文件夹"));
        folderRow.setOnClickListener(v ->
                showFolderPicker(folderId[0], totpCounts, fid -> {
                    folderId[0] = fid;
                    refreshFolderRow[0].run();
                }));
        c.addView(folderRow, lp(-1, dp(54)));
    }

    void editItem(Vault.Item existing, String type) {
        editItem(existing, type, existing == null);
    }

    void editItem(Vault.Item existing, String type, boolean forceNew) {
        overlayBackAction = null;
        final String presetFolder = presetFolderId;
        presetFolderId = null;
        final boolean focusTitle = focusTitleOnOpen;
        focusTitleOnOpen = false;
        boolean isNew = forceNew || existing == null;
        // 扫码预填的新条目 existing 非空但不在库里：必须用它本身，
        // 旧写法 isNew 时另建空 Item，把扫到的标题/密钥全丢了，落空表单。
        Vault.Item i = existing != null ? existing : new Vault.Item();
        if (existing == null) i.type = type;
        final String beforeHash = isNew ? "" : SyncCore.itemHash(i);
        entryAvatarDraft = null;
        entryAvatarRemoved = false;
        LinearLayout c = col();
        c.addView(overlayHeader(isNew ? t("新增") : t("编辑")));
        // 标题旁圆形头像按钮：点击直达相册选图（与个人资料同一套），
        // 长按移除恢复默认；与标题输入框同行等高不挤压
        c.addView(tv(t("标题"), 13, SUB, true), lpM(-2, -2, 4, 16, 0, 6));
        LinearLayout titleRow = row();
        FrameLayout avatarBtn = new FrameLayout(this);
        avatarBtn.setContentDescription(t("更换头像"));
        Runnable[] refreshAvatarBtn = new Runnable[1];
        refreshAvatarBtn[0] = () -> {
            avatarBtn.removeAllViews();
            Bitmap bmp = entryAvatarDraft != null
                    ? circleBitmap(entryAvatarDraft)
                    : entryAvatarRemoved ? null : itemAvatarBitmap(i);
            if (bmp != null) {
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(bmp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                avatarBtn.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            } else {
                avatarBtn.setBackground(round(ACCENT_SOFT, 27));
                int res = "totp".equals(type) ? R.drawable.ic_shield
                        : "card".equals(type) ? R.drawable.ic_wallet
                        : "passkey".equals(type) ? R.drawable.ic_key
                        : R.drawable.ic_lock;
                ImageView iv = icon(res, ACCENT_DARK, 54);
                int pad = dp(14);
                iv.setPadding(pad, pad, pad, pad);
                avatarBtn.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            }
            if (bmp != null) avatarBtn.setBackground(null);
        };
        entryAvatarRefresh = refreshAvatarBtn[0];
        refreshAvatarBtn[0].run();
        avatarBtn.setOnClickListener(v -> pickImageFromAlbum(REQ_ENTRY_AVATAR));
        avatarBtn.setOnLongClickListener(v -> {
            entryAvatarDraft = null;
            entryAvatarRemoved = true;
            refreshAvatarBtn[0].run();
            toast("已移除头像");
            return true;
        });
        titleRow.addView(avatarBtn, lpM(dp(54), dp(54), 0, 0, 12, 0));
        EditText title = input("", false);
        title.setText(i.title);
        title.setBackground(round(CARD2, 16));
        titleRow.addView(title, new LinearLayout.LayoutParams(0, dp(54), 1));
        c.addView(titleRow, lp(-1, dp(54)));
        EditText user = null, phone = null, pass = null, url = null, totp = null;
        final TextView[] phoneError = {null};
        final String[] bindId = {i.totpBindId == null ? "" : i.totpBindId};
        // 分类文件夹关联：新建默认带当前过滤/预归入文件夹，编辑带原关联
        String pageFilter = "totp".equals(type) ? totpFolderFilter : folderFilter;
        final String[] folderId = {isNew
                ? (presetFolder != null ? presetFolder
                        : (i.folderId != null && !i.folderId.isEmpty()
                                ? i.folderId
                                : (folderById(pageFilter) != null
                                        ? pageFilter : "")))
                : (folderById(i.folderId) != null ? i.folderId : "")};
        final LinearLayout bindBox = col();
        if ("login".equals(type)) {
            user = fieldWithCopy(c, t("账号"), i.user, false);
            // 手机号插在账号下、密码上：同账号行版式与复制逻辑，
            // 电话键盘；正则判断保存时判（PhoneCheck），可空
            phone = fieldWithCopy(c, t("手机号（可空）"),
                    i.phone == null ? "" : i.phone, false);
            phone.setInputType(InputType.TYPE_CLASS_PHONE);
            phone.setHint("138 0000 0000");
            phone.setHintTextColor(SUB);
            final EditText phoneField = phone;
            final View phoneBox = (View) phone.getParent();
            TextView perr = tv(t("手机号格式不对"), 13, DANGER, true);
            perr.setVisibility(View.GONE);
            c.addView(perr, lpM(-2, -2, 4, 6, 0, 0));
            phoneError[0] = perr;
            // 输入过程不打扰：只在错误已显示且改对后自动消失；
            // 失焦轻提示不拦，保存时硬校验
            phone.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
                public void onTextChanged(CharSequence s, int a, int b, int n) {
                    if (perr.getVisibility() == View.VISIBLE
                            && PhoneCheck.isValidOrEmpty(s.toString())) {
                        perr.setVisibility(View.GONE);
                        phoneBox.setBackground(round(CARD2, 16));
                    }
                }
                public void afterTextChanged(Editable s) {}
            });
            phone.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus && !PhoneCheck.isValidOrEmpty(
                        phoneField.getText().toString())) {
                    perr.setVisibility(View.VISIBLE);
                    phoneBox.setBackground(roundStroke(CARD2, 16, DANGER));
                }
            });
            pass = fieldWithCopy(c, t("密码"), i.pass, true);
            url = field(c, t("网址"), i.url, false);
            url.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_URI);
            addFolderRow(c, folderId, false);
            totp = fieldWithScan(c, t("TOTP 密钥（可空）"),
                    Totp.parse(i.totp).secret);
            // 复用已有验证器：绑定后本页直接显示动态码，与自带密钥二选一，
            // 绑定优先显示；保存时一并提交绑定关系。
            c.addView(bindBox);
            refreshBindBox(bindBox, bindId, i);
        } else if ("passkey".equals(type)) {
            user = fieldWithCopy(c, t("账号"), i.user, false);
            url = field(c, t("网址"), i.url, false);
            url.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_URI);
            addFolderRow(c, folderId, false);
            String credential = i.passkeyCredentialId == null
                    ? "" : i.passkeyCredentialId;
            String shortId = credential.length() > 16
                    ? credential.substring(0, 8) + "…"
                            + credential.substring(credential.length() - 8)
                    : credential;
            c.addView(tv(t("通行密钥") + " · " + i.passkeyRpId
                            + "\n" + shortId,
                    13, SUB, false), lpM(-2, -2, 4, 12, 0, 0));
        } else if ("card".equals(type)) {
            user = fieldWithScan(c, t("卡号"), i.user, "card");
            pass = field(c, t("有效期 / CVV"), i.pass, true);
        } else if ("totp".equals(type)) {
            // 标题/账号/网址/密钥齐全：纯密钥靠这三项认领身份，
            // 网址是 https 网站（与 otpauth 链接分开），默认基于时间
            String presetAccount = i.user == null ? "" : i.user;
            if (presetAccount.isEmpty() && i.title != null
                    && i.title.contains(":")) {
                int colon = i.title.indexOf(':');
                presetAccount = i.title.substring(colon + 1).trim();
                title.setText(i.title.substring(0, colon).trim());
            }
            if (presetAccount.isEmpty())
                presetAccount = Totp.parse(i.totp).account;
            user = fieldWithCopy(c, t("账号（邮箱）"), presetAccount, false);
            url = field(c, t("网址（可空）"), i.url, false);
            url.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_URI);
            totp = fieldWithScan(c, t("密钥"), Totp.parse(i.totp).secret);
            Totp.Parsed curParsed = Totp.parse(i.totp);
            c.addView(tv(t("基于时间") + " · " + curParsed.period
                            + t(" 秒") + " · " + curParsed.digits + t(" 位")
                            + " · " + curParsed.algorithm
                            + "，" + t("也可粘贴 otpauth 链接，自动识别"),
                    12, SUB, false), lpM(-2, -2, 4, 6, 0, 0));
            addFolderRow(c, folderId, true);
            if (pasteOnOpen) {
                pasteOnOpen = false;
                String clip = clipboardText();
                if (!clip.isEmpty()) {
                    Totp.Parsed pp = Totp.parse(clip);
                    if (pp.hotp) toast("暂不支持 HOTP 计数器型");
                    totp.setText(pp.secret.isEmpty() ? clip : pp.storeValue());
                    if (title.getText().toString().trim().isEmpty() && !pp.name.isEmpty())
                        title.setText(pp.name);
                    if (user != null
                            && user.getText().toString().trim().isEmpty()
                            && !pp.account.isEmpty())
                        user.setText(pp.account);
                }
                totp.requestFocus();
                totp.setSelection(totp.getText().length());
            }
        }
        // 备注与笔记统一多条列表（每条多行），化繁为简不分两区；
        // 卡包/验证器保持单条备注。旧单条备注已在 Vault 迁移为第一条。
        final List<EditText> noteFields = new ArrayList<>();
        EditText note = null;
        if ("login".equals(type)) {
            c.addView(tv(t("备注与笔记"), 13, SUB, true), lpM(-2, -2, 4, 16, 0, 6));
            final LinearLayout notesBox = col();
            c.addView(notesBox);
            // 备注铺满整行无 ✕ 钮；长按任意一条进多选删除（勾圆+已选N+删除+取消，
            // 与全 app 多选模板大统一），删除只删编辑区条目，保存才落库
            final List<LinearLayout> noteRows = new ArrayList<>();
            final List<TextView> noteChecks = new ArrayList<>();
            final java.util.Set<EditText> noteSelected =
                    new java.util.HashSet<>();
            final boolean[] noteSelecting = {false};
            final LinearLayout noteBar = row();
            noteBar.setBackground(round(BAR, 28));
            noteBar.setPadding(dp(10), dp(10), dp(10), dp(10));
            noteBar.setVisibility(View.GONE);
            final TextView noteSelAll = multiPill(t("全选"), CARD2, ACCENT);
            final TextView noteCount = tv("", 14, SUB, true);
            noteCount.setGravity(Gravity.CENTER);
            fitOneLine(noteCount, 14, 11);
            final TextView noteDel = multiPill(t("删除"), DANGER_SOFT, DANGER);
            final TextView noteCancel = multiPill(t("取消"), CARD2, SUB);
            noteBar.addView(noteSelAll, lp(-2, dp(48)));
            noteBar.addView(noteCount, new LinearLayout.LayoutParams(0, -2, 1));
            noteBar.addView(noteDel, lpM(-2, dp(48), 0, 0, 8, 0));
            noteBar.addView(noteCancel, lp(-2, dp(48)));
            final Runnable[] refreshNotes = new Runnable[1];
            refreshNotes[0] = () -> {
                for (int k = 0; k < noteFields.size(); k++) {
                    EditText e = noteFields.get(k);
                    boolean sel = noteSelected.contains(e);
                    TextView check = checkCircle(sel, false);
                    noteRows.get(k).removeView(noteChecks.get(k));
                    noteChecks.set(k, check);
                    check.setVisibility(noteSelecting[0]
                            ? View.VISIBLE : View.GONE);
                    noteRows.get(k).addView(check, 0,
                            lpM(dp(30), dp(30), 0, 10, 12, 0));
                    e.setFocusable(!noteSelecting[0]);
                    e.setFocusableInTouchMode(!noteSelecting[0]);
                    e.setCursorVisible(!noteSelecting[0]);
                    e.setBackground(round(sel && noteSelecting[0]
                            ? ACCENT_SOFT : CARD2, 16));
                }
                noteBar.setVisibility(noteSelecting[0]
                        ? View.VISIBLE : View.GONE);
                boolean all = !noteFields.isEmpty()
                        && noteSelected.size() >= noteFields.size();
                noteSelAll.setText(all ? t("取消全选") : t("全选"));
                noteCount.setText(t("已选 ") + noteSelected.size() + t(" 项"));
                noteDel.setTextColor(noteSelected.isEmpty() ? SUB : DANGER);
                noteDel.setBackground(round(noteSelected.isEmpty()
                        ? CARD2 : DANGER_SOFT, 24));
            };
            java.util.function.Consumer<String> addNoteRow = value -> {
                LinearLayout r = row();
                r.setGravity(Gravity.TOP);
                TextView check = checkCircle(false, false);
                check.setVisibility(View.GONE);
                r.addView(check, lpM(dp(30), dp(30), 0, 10, 12, 0));
                EditText e = input("", false);
                e.setSingleLine(false);
                e.setMinLines(2);
                e.setGravity(Gravity.TOP | Gravity.LEFT);
                e.setPadding(dp(16), dp(14), dp(16), dp(14));
                e.setText(value);
                e.setBackground(round(CARD2, 16));
                e.setContentDescription(t("备注"));
                // 长按进多选并选中本条（双击选词仍可用）；
                // 多选时点按条目切换勾选，不编辑文字
                e.setOnLongClickListener(v -> {
                    if (!noteSelecting[0]) {
                        noteSelecting[0] = true;
                        noteSelected.clear();
                        noteSelected.add(e);
                        e.clearFocus();
                        refreshNotes[0].run();
                    }
                    return true;
                });
                e.setOnClickListener(v -> {
                    if (noteSelecting[0]) {
                        if (!noteSelected.remove(e)) noteSelected.add(e);
                        refreshNotes[0].run();
                    }
                });
                r.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
                notesBox.addView(r, lpM(-1, -2, 0, 0, 0, 10));
                noteFields.add(e);
                noteRows.add(r);
                noteChecks.add(check);
            };
            if (i.notes.isEmpty()) addNoteRow.accept("");
            else for (String n : i.notes) addNoteRow.accept(n);
            c.addView(noteBar, lpM(-1, -2, 0, 2, 0, 10));
            noteSelAll.setOnClickListener(v -> {
                if (noteSelected.size() >= noteFields.size())
                    noteSelected.clear();
                else noteSelected.addAll(noteFields);
                refreshNotes[0].run();
            });
            noteCancel.setOnClickListener(v -> {
                noteSelecting[0] = false;
                noteSelected.clear();
                refreshNotes[0].run();
            });
            noteDel.setOnClickListener(v -> {
                if (noteSelected.isEmpty()) return;
                for (EditText e : new ArrayList<>(noteSelected)) {
                    int k = noteFields.indexOf(e);
                    if (k < 0) continue;
                    notesBox.removeView(noteRows.get(k));
                    noteFields.remove(k);
                    noteRows.remove(k);
                    noteChecks.remove(k);
                }
                noteSelected.clear();
                noteSelecting[0] = false;
                if (noteFields.isEmpty()) addNoteRow.accept("");
                refreshNotes[0].run();
            });
            TextView addBtn = pillButton(t("＋ 添加备注"), CARD2, ACCENT);
            addBtn.setOnClickListener(v -> {
                if (noteSelecting[0]) return;
                addNoteRow.accept("");
                EditText last = noteFields.get(noteFields.size() - 1);
                last.requestFocus();
            });
            c.addView(addBtn, lpM(-1, dp(52), 0, 2, 0, 0));
        } else {
            note = field(c, t("备注"), i.noteText(), false);
        }
        if ("card".equals(type)) {
            cardTitleF = title; cardNumF = user; cardExpF = pass; cardNoteF = note;
        }
        final EditText fNote = note;
        final boolean[] fav = {i.fav};
        if ("login".equals(type) || "passkey".equals(type)) {
            // 收藏与头部同一星星同一逻辑：未收藏描边星，已收藏实心星主题色
            LinearLayout favBtn = row();
            favBtn.setGravity(Gravity.CENTER);
            favBtn.setBackground(round(fav[0] ? ACCENT_SOFT : CARD2, 28));
            ImageView favIcon = icon(fav[0] ? R.drawable.ic_star_filled
                    : R.drawable.ic_star, fav[0] ? ACCENT : SUB, 22);
            TextView favText = tv(fav[0] ? t("已收藏") : t("收藏"), 16,
                    fav[0] ? ACCENT : SUB, true);
            favBtn.addView(favIcon, lpM(dp(22), dp(22), 0, 0, 8, 0));
            favBtn.addView(favText);
            favBtn.setContentDescription(t("收藏"));
            favBtn.setOnClickListener(v -> {
                fav[0] = !fav[0];
                setIcon(favIcon, fav[0] ? R.drawable.ic_star_filled
                        : R.drawable.ic_star, fav[0] ? ACCENT : SUB);
                favText.setText(fav[0] ? t("已收藏") : t("收藏"));
                favText.setTextColor(fav[0] ? ACCENT : SUB);
                favBtn.setBackground(round(fav[0] ? ACCENT_SOFT : CARD2, 28));
            });
            c.addView(favBtn, lpM(-1, dp(52), 0, 20, 0, 0));
        }
        final EditText fUser = user, fPhone = phone, fPass = pass, fUrl = url, fTotp = totp;
        TextView save = pillButton(t("保存"), ACCENT, WHITE);
        save.setOnClickListener(v -> {
            // 先算新值并校验，校验不过不改动原条目（同步 rev 不误涨）
            String newTitle = title.getText().toString().trim();
            String newUser = fUser != null ? fUser.getText().toString().trim() : i.user;
            // 手机号正则判断：可空；非空不合规不保存不关页，
            // 字段下红字 + 红描边 + 聚焦，改对自动消失
            String newPhone = i.phone == null ? "" : i.phone;
            if (fPhone != null) {
                String checked = PhoneCheck.normalizeIfValid(
                        fPhone.getText().toString());
                if (checked == null) {
                    if (phoneError[0] != null)
                        phoneError[0].setVisibility(View.VISIBLE);
                    View box = (View) fPhone.getParent();
                    if (box != null)
                        box.setBackground(roundStroke(CARD2, 16, DANGER));
                    fPhone.requestFocus();
                    fPhone.setSelection(fPhone.getText().length());
                    return;
                }
                newPhone = checked; // 存规范形
            }
            String newPass = fPass != null ? fPass.getText().toString() : i.pass;
            String newUrl = fUrl != null ? fUrl.getText().toString().trim() : i.url;
            if ("totp".equals(type) && fUrl != null) {
                String site = Totp.normalizeWebsiteUrl(newUrl);
                if (site == null) {
                    toast("网址请填 https 网站，otpauth 链接填密钥框");
                    fUrl.requestFocus();
                    fUrl.setSelection(fUrl.getText().length());
                    return;
                }
                newUrl = site;
            }
            String newTotp = i.totp;
            if (fTotp != null) {
                String rawTotp = fTotp.getText().toString().trim();
                Totp.Parsed parsed = Totp.parse(rawTotp);
                if (parsed.hotp) { toast("暂不支持 HOTP 计数器型"); return; }
                if (rawTotp.isEmpty()) {
                    newTotp = "";
                } else {
                    if (!rawTotp.toLowerCase().startsWith("otpauth://")) {
                        // 手填纯密钥（空格无影响）：保留原基于时间参数/issuer
                        Totp.Parsed old = Totp.parse(i.totp);
                        parsed.algorithm = old.algorithm;
                        parsed.digits = old.digits;
                        parsed.period = old.period;
                        parsed.issuer = old.issuer;
                        parsed.account = old.account;
                        parsed.name = old.name;
                    }
                    newTitle = Totp.claimIdentity(newTitle, parsed.name,
                            "totp".equals(type)
                                    ? Totp.hostIdentity(newUrl) : "");
                    newUser = Totp.claimIdentity(newUser, parsed.account);
                    if ("totp".equals(type)) {
                        parsed.issuer = newTitle.isEmpty()
                                ? parsed.issuer : newTitle;
                        parsed.name = parsed.issuer;
                        parsed.account = newUser.isEmpty()
                                ? parsed.account : newUser;
                    }
                    newTotp = parsed.storeValue();
                }
                if (isNew && "totp".equals(type) && !parsed.secret.isEmpty()
                        && totpSecretExists(parsed.secret)) {
                    toastTotpExists(parsed.secret);
                    return;
                }
            }
            if (newTitle.isEmpty()) { toast("标题不能为空"); return; }
            i.title = newTitle;
            i.user = newUser;
            i.phone = newPhone;
            i.pass = newPass;
            i.url = newUrl;
            i.totp = newTotp;
            i.notes.clear();
            if ("login".equals(type)) {
                for (EditText e : noteFields) {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty()) i.notes.add(n);
                }
                i.totpBindId = bindId[0] == null ? "" : bindId[0];
                i.folderId = folderId[0] == null ? "" : folderId[0];
            } else if ("totp".equals(type)
                    || "passkey".equals(type)) {
                i.folderId = folderId[0] == null ? "" : folderId[0];
                if (fNote != null) {
                    String n = fNote.getText().toString().trim();
                    if (!n.isEmpty()) i.notes.add(n);
                }
            } else if (fNote != null) {
                String n = fNote.getText().toString().trim();
                if (!n.isEmpty()) i.notes.add(n);
            }
            i.syncNote();
            i.fav = fav[0];
            boolean avatarChanged = false;
            if (entryAvatarRemoved) {
                avatarChanged = i.avatar != null && !i.avatar.isEmpty();
                deleteItemAvatar(i);
            } else if (entryAvatarDraft != null) {
                // 头像换新文件名，同步时按文件名带字节、缺失才写也能更新
                String newName = i.id + "-"
                        + System.currentTimeMillis() + ".jpg";
                File dest = new File(new File(getFilesDir(), "avatars"), newName);
                if (writeAvatarJpeg(entryAvatarDraft, dest)) {
                    File old = itemAvatarFile(i);
                    i.avatar = newName;
                    if (!old.getName().equals(newName)) old.delete();
                    entryAvatarCache.remove(i.id);
                    entryAvatarStamps.remove(i.id);
                    avatarChanged = true;
                }
            }
            entryAvatarDraft = null;
            entryAvatarRemoved = false;
            if (isNew) {
                touchNewItem(i);
                vault.items.add(i);
            } else if (avatarChanged
                    || !SyncCore.itemHash(i).equals(beforeHash)) {
                touchItem(i);
            }
            saveQuiet();
            showMain();
        });
        c.addView(save, lpM(-1, dp(56), 0, 24, 0, 0));
        if (!isNew) {
            TextView del = pillButton(t("删除"), DANGER_SOFT, DANGER);
            del.setOnClickListener(v -> {
                deleteItemRecord(i);
                saveQuiet(); showMain();
            });
            c.addView(del, lpM(-1, dp(52), 0, 12, 0, 0));
        }
        overlay(c); // overlay 会停旧 tick，之后重刷绑定区启动本页动态码 tick
        if ("login".equals(type)) refreshBindBox(bindBox, bindId, i);
        if (focusTitle) {
            title.requestFocus();
            title.post(() -> {
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager)
                                getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(title,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
        }
    }

    // ---------- 验证器添加：扫码 / 手动 / 粘贴 / 图片 ----------
    String clipboardText() {
        try {
            ClipboardManager cm =
                    (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (t != null) return t.toString().trim();
            }
        } catch (Exception ignored) {}
        return "";
    }

    boolean totpSecretExists(String secret) {
        if (secret == null || secret.isEmpty()) return false;
        for (Vault.Item i : vault.items)
            if (!i.deleted && !i.totp.isEmpty()
                    && secret.equals(Totp.parse(i.totp).secret))
                return true;
        return false;
    }

    /** 添加方式选择：底部卡，扁平 tonal、零阴影、圆角完整，图标+一行文案。 */
    void showAddTotpOptions() {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(20), dp(22), dp(20), dp(16));
        card.addView(tv(t("添加验证器"), 19, INK, true), lpM(-2, -2, 4, 0, 0, 8));
        card.addView(addOptionRow(R.drawable.ic_scan, t("扫码"), "",
                v -> { dismissConfirm(); startScan(null); }));
        card.addView(addOptionRow(R.drawable.ic_edit, t("手动输入"), "",
                v -> {
                    dismissConfirm();
                    presetFolderId = folderById(totpFolderFilter) != null
                            ? totpFolderFilter : null;
                    editItem(null, "totp");
                }));
        card.addView(addOptionRow(R.drawable.ic_link, t("粘贴链接"), "",
                v -> {
                    dismissConfirm();
                    pasteOnOpen = true;
                    presetFolderId = folderById(totpFolderFilter) != null
                            ? totpFolderFilter : null;
                    editItem(null, "totp");
                }));
        card.addView(addOptionRow(R.drawable.ic_image, t("图片识别"), "",
                v -> { dismissConfirm(); pickQrImage(); }));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 14, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }

    View addOptionRow(int iconRes, String title, String sub, View.OnClickListener click) {
        LinearLayout r = row();
        r.setBackground(round(CARD2, 24));
        r.setPadding(dp(18), dp(16), dp(18), dp(16));
        r.addView(icon(iconRes, ACCENT, 26), lpM(dp(26), dp(26), 0, 0, 16, 0));
        LinearLayout texts = col();
        texts.addView(tv(title, 17, INK, true));
        if (!sub.isEmpty()) texts.addView(tv(sub, 13, SUB, false));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(click);
        LinearLayout wrap = col();
        wrap.addView(r, lpM(-1, -2, 0, 8, 0, 0));
        return wrap;
    }

    /** 菜单复制行：与 addOptionRow 同版式，图标换唯一复制组件的圆形底，
     *  整行点按走同一复制+高亮链，高亮播完再关菜单，看得见反馈。 */
    View addCopyOptionRow(String title, CopySource src, String label) {
        LinearLayout r = row();
        r.setBackground(round(CARD2, 24));
        r.setPadding(dp(18), dp(12), dp(18), dp(12));
        ImageView cp = copyButton(title, src, label, 36);
        cp.setClickable(false); // 整行统一触发，不与行点击打架
        r.addView(cp, lpM(dp(36), dp(36), 0, 0, 16, 0));
        LinearLayout texts = col();
        texts.addView(tv(title, 17, INK, true));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(v -> {
            r.setEnabled(false); // 高亮期间防重复点
            copyWithFlash(cp, ACCENT_SOFT, ACCENT, DANGER, 18, ACCENT,
                    src, label, this::dismissConfirm);
        });
        LinearLayout wrap = col();
        wrap.addView(r, lpM(-1, -2, 0, 8, 0, 0));
        return wrap;
    }

    void startScan(EditText field) { startScan(field, "totp"); }

    void startScan(EditText field, String mode) {
        pendingScanField = field;
        pendingScanMode = mode;
        try {
            Intent it = new Intent(this, ScanActivity.class);
            it.putExtra("mode", mode);
            startActivityForResult(it,
                    field == null ? REQ_SCAN : REQ_SCAN_FIELD);
        } catch (Exception e) {
            toast("打不开扫码");
        }
    }

    /** 带扫码图标的输入框（密码编辑 TOTP / 验证器密钥共用同一扫码页）。 */
    EditText fieldWithScan(LinearLayout c, String label, String value) {
        return fieldWithScan(c, label, value, "totp");
    }

    EditText fieldWithScan(LinearLayout c, String label, String value, String mode) {
        c.addView(tv(label, 13, SUB, true), lpM(-2, -2, 4, 16, 0, 6));
        FrameLayout box = new FrameLayout(this);
        box.setBackground(round(CARD2, 16));
        // 卡号/TOTP 密钥同属敏感输入：默认遮罩 + 小眼睛同一逻辑
        EditText e = input("", true);
        e.setText(value);
        e.setBackground(null);
        e.setPadding(dp(16), 0, dp(TrailingIcons.textPaddingDp(3)), 0);
        box.addView(e, new FrameLayout.LayoutParams(-1, -1));
        ImageView cp = copyButton(t("复制") + label, () -> {
            String text = e.getText().toString().trim();
            return "card".equals(mode) ? text.replaceAll("\\s", "") : text;
        }, "card".equals(mode) ? "card" : "totp-secret");
        addTrailing(box, cp, 1);
        ImageView scan = icon(R.drawable.ic_scan, ACCENT, 22);
        scan.setPadding(dp(11), dp(11), dp(11), dp(11));
        scan.setContentDescription("card".equals(mode) ? t("扫码填充卡号") : t("扫码填入密钥"));
        scan.setFocusable(false);
        scan.setOnClickListener(v -> startScan(e, mode));
        addTrailing(box, scan, 0);
        // 三槽横向排开：眼 / 复制 / 扫码，不重叠
        addTrailing(box, eyeToggle(e), 2);
        c.addView(box, lp(-1, dp(54)));
        return e;
    }

    /** 选图片统一走相册：Photo Picker（API 33+）→ 相册 ACTION_PICK → 文件兜底。
     *  按内容类型自动分辨：图片进相册，文件才进文件管理器。 */
    void pickImageFromAlbum(int req) {
        cancelToast(); // 不让上一次的成功提示飘在选择器上
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                Intent it = new Intent(MediaStore.ACTION_PICK_IMAGES);
                it.setType("image/*");
                startActivityForResult(it, req);
                return;
            } catch (Exception ignored) { }
        }
        try {
            Intent it = new Intent(Intent.ACTION_PICK);
            it.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*");
            startActivityForResult(it, req);
            return;
        } catch (Exception ignored) { }
        try {
            Intent it = new Intent(Intent.ACTION_GET_CONTENT);
            it.setType("image/*");
            it.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(it, t("选图片")), req);
        } catch (Exception e) {
            toast("打不开相册");
        }
    }

    void pickQrImage() { pickImageFromAlbum(REQ_IMAGE); }

    /** 卡包扫码填充：解析二维码/条码文本填入编辑页字段，停在编辑页核对，不直接落库。
     *  只支持含卡信息的二维码/条码文本；银行卡面拍照 OCR 无离线库，不做假识别。 */
    void fillCardFromQr(String text) {
        if (text == null || cardNumF == null) return;
        String t = text.trim();
        String cardNo = "", expiry = "", cvv = "", holder = "", bank = "";
        // JSON 形式
        if (t.startsWith("{")) {
            try {
                JSONObject o = new JSONObject(t);
                cardNo = firstOf(o, "cardNo", "card_no", "cardNumber", "number", t("卡号"));
                expiry = firstOf(o, "expiry", "expire", "validThru", "有效期");
                cvv = firstOf(o, "cvv", "cvc");
                holder = firstOf(o, "holder", "name", "持卡人");
                bank = firstOf(o, "bank", "title", "卡名", "银行");
            } catch (Exception ignored) {}
        }
        // 标签文本：卡号：xxx / 有效期：MM/YY 等，逐行拆
        if (cardNo.isEmpty()) {
            for (String line : t.split("[\\n;；]")) {
                String ln = line.trim();
                int sep = Math.max(ln.indexOf(':'), ln.indexOf('：'));
                if (sep < 0) sep = ln.indexOf('=');
                if (sep <= 0) continue;
                String k = ln.substring(0, sep).trim().toLowerCase();
                String v = ln.substring(sep + 1).trim();
                if (k.contains(t("卡号")) || k.contains("card")) cardNo = v;
                else if (k.contains("有效期") || k.contains("expir") || k.contains("valid"))
                    expiry = v;
                else if (k.contains("cvv") || k.contains("cvc")) cvv = v;
                else if (k.contains("持卡人") || k.contains("holder") || k.equals("name"))
                    holder = v;
                else if (k.contains("银行") || k.contains("bank") || k.contains("卡名"))
                    bank = v;
            }
        }
        // 纯数字串 / 文本里最长的卡号候选（12–19 位，允许空格横线分组）
        if (cardNo.isEmpty()) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("[0-9][0-9 \\-]{10,28}[0-9]").matcher(t);
            String best = "";
            while (m.find()) {
                String d = m.group().replaceAll("[^0-9]", "");
                if (d.length() >= 12 && d.length() <= 19 && d.length() > best.length())
                    best = d;
            }
            cardNo = best;
        } else {
            cardNo = cardNo.replaceAll("[^0-9]", "");
        }
        if (expiry.isEmpty()) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(0[1-9]|1[0-2])\\s*/\\s*([0-9]{2,4})").matcher(t);
            if (m.find()) expiry = m.group(1) + "/" + m.group(2);
        }
        int filled = 0;
        if (cardNo.length() >= 12 && cardNo.length() <= 19) {
            cardNumF.setText(groupCardNo(cardNo));
            filled++;
        }
        String expVal = expiry;
        if (!cvv.isEmpty()) expVal = expVal.isEmpty() ? "CVV " + cvv
                : expVal + " / CVV " + cvv;
        if (!expVal.isEmpty() && cardExpF != null) {
            cardExpF.setText(expVal);
            filled++;
        }
        if (!bank.isEmpty() && cardTitleF != null
                && cardTitleF.getText().toString().trim().isEmpty()) {
            cardTitleF.setText(bank);
            filled++;
        }
        if (!holder.isEmpty() && cardNoteF != null) {
            String note = cardNoteF.getText().toString().trim();
            cardNoteF.setText(note.isEmpty() ? t("持卡人：") + holder
                    : note + t("；持卡人：") + holder);
            filled++;
        }
        toast(filled > 0 ? t("已填充，核对后保存") : t("没识别到卡信息"));
    }

    String firstOf(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "");
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    String groupCardNo(String digits) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && i % 4 == 0) sb.append(' ');
            sb.append(digits.charAt(i));
        }
        return sb.toString();
    }

    /** 扫码/图片识别结果统一处理。forField 非空=填入该输入框（密码编辑页）。 */
    void handleQrText(String text, EditText forField) {
        if (text == null) return;
        String t = text.trim();
        String low = t.toLowerCase();
        if (low.startsWith("otpauth-migration://")) {
            if (pendingRebindBox != null) {
                pendingRebindBox = null;
                pendingRebindId = null;
                pendingRebindSelf = null;
                toast("迁移码请在验证页添加");
                return;
            }
            if (forField != null) { toast("迁移码请在验证页添加"); return; }
            List<Totp.Parsed> list = Totp.parseMigration(t);
            if (list.isEmpty()) { toast("迁移码解析失败"); return; }
            confirmMigrationImport(list);
            return;
        }
        if (!low.startsWith("otpauth://")) {
            toast("不是验证器二维码");
            return;
        }
        Totp.Parsed p = Totp.parse(t);
        if (p.secret.isEmpty()) { toast("二维码里没有密钥"); return; }
        if (p.hotp) { toast("暂不支持 HOTP 计数器型"); return; }
        if (pendingRebindBox != null) {
            // 失效重新绑定扫码：邮箱/密钥自动填好，保存即绑回不用再选
            LinearLayout box = pendingRebindBox;
            String[] bid = pendingRebindId;
            Vault.Item self = pendingRebindSelf;
            pendingRebindBox = null;
            pendingRebindId = null;
            pendingRebindSelf = null;
            createAndBindTotp(box, bid, self, p,
                    Totp.claimIdentity(p.name,
                            self == null ? "" : self.title,
                            t("验证器")),
                    Totp.claimIdentity(p.account,
                            self == null ? "" : self.user),
                    self == null ? "" : self.url);
            return;
        }
        if (forField != null) {
            forField.setText(p.storeValue());
            forField.setSelection(forField.getText().length());
            toast("已填入密钥");
            return;
        }
        if (totpSecretExists(p.secret)) { toastTotpExists(p.secret); return; }
        Vault.Item i = new Vault.Item();
        i.type = "totp";
        i.title = p.name;
        i.user = p.account; // 邮箱账号扫码自动填好
        i.totp = p.storeValue();
        // 文件夹下扫码/图片识别新增自动归入当前文件夹，全部下为未分类
        if (folderById(totpFolderFilter) != null) i.folderId = totpFolderFilter;
        editItem(i, "totp", true); // 预填确认页，标题可改，保存真落库
    }

    /** 谷歌验证器迁移码：列表确认条数后批量落库去重。 */
    void confirmMigrationImport(List<Totp.Parsed> list) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(t("导入验证器"), 19, INK, true));
        int dup = 0;
        java.util.Set<String> migrationSeen = new java.util.HashSet<>();
        for (Totp.Parsed p : list) {
            if (p.hotp || totpSecretExists(p.secret)
                    || !migrationSeen.add(p.secret)) dup++;
        }
        card.addView(tv(t("扫到 ") + list.size() + t(" 条："), 14, SUB, false),
                lpM(-2, -2, 0, 8, 0, 0));
        // 每条同验证卡层级：标题小字一行、验证码大字、倒计时变红同口径
        LinearLayout rows = col();
        int n = list.size();
        Totp.Parsed[] parsed = new Totp.Parsed[n];
        TextView[] codes = new TextView[n];
        TextView[] counts = new TextView[n];
        for (int k = 0; k < n; k++) {
            Totp.Parsed p = list.get(k);
            parsed[k] = p;
            boolean rowDup = p.hotp || totpSecretExists(p.secret)
                    || list.subList(0, k).stream()
                            .anyMatch(q -> p.secret.equals(q.secret));
            TotpRow tr = totpCardRow(p.name.isEmpty() && p.account.isEmpty()
                            ? t("未命名") : totpDisplayName(p),
                    rowDup ? t("（重复，合并）") : "");
            codes[k] = tr.code;
            counts[k] = tr.count;
            tr.view.setBackground(round(CARD2, 24));
            tr.view.setPadding(dp(18), dp(14), dp(18), dp(14));
            LinearLayout wrap = col();
            wrap.addView(tr.view, lpM(-1, -2, 0, 8, 0, 0));
            rows.addView(wrap);
        }
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(rows);
        card.addView(sv, lpM(-1, n > 3 ? dp(360) : -2, 0, 6, 0, 0));
        if (dup > 0)
            card.addView(tv(t("其中 ") + dup + t(" 条重复，导入时合并。"),
                    13, SUB, false), lpM(-2, -2, 0, 10, 0, 0));
        final Runnable migTick = startCodeTick(parsed, codes, counts);
        dialogTick = migTick;
        Runnable closeMig = () -> {
            handler.removeCallbacks(migTick);
            dismissConfirm();
            restartTotpTick(); // 回验证页续跑原 tick
        };
        LinearLayout btns = row();
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> closeMig.run());
        btns.addView(cancel, new LinearLayout.LayoutParams(0, dp(52), 1));
        int fresh = list.size() - dup;
        TextView ok = pillButton(t("导入 ") + fresh + t(" 条"), ACCENT, WHITE);
        ok.setOnClickListener(v -> {
            handler.removeCallbacks(migTick);
            dismissConfirm();
            int added = 0, merged = 0;
            ImportDedupe.Index index = importIndex();
            for (Totp.Parsed p : list) {
                if (p.hotp) continue;
                Vault.Item i = new Vault.Item();
                i.type = "totp";
                i.title = p.name.isEmpty() ? t("未命名") : p.name;
                i.user = p.account;
                i.totp = p.storeValue();
                if (folderById(totpFolderFilter) != null)
                    i.folderId = totpFolderFilter;
                Vault.Item dupItem = index.find(i, "", "");
                if (dupItem == null) {
                    touchNewItem(i);
                    vault.items.add(i);
                    index.add(i, "");
                    added++;
                } else if (dupItem.deleted) {
                    resurrectItem(dupItem, i);
                    index.add(dupItem, "");
                    added++;
                } else {
                    if (ImportDedupe.merge(dupItem, i, false))
                        touchItem(dupItem);
                    index.add(dupItem, "");
                    merged++;
                }
            }
            if (added > 0 || merged > 0) saveQuiet();
            toast(t("已导入 ") + added + t(" 条")
                    + (merged > 0 ? " · " + t("重复 ") + merged
                            + t(" 条") : ""));
            tab = 1;
            showMain();
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(0, dp(52), 1.2f);
        okLp.setMargins(dp(12), 0, 0, 0);
        btns.addView(ok, okLp);
        card.addView(btns, lpM(-1, -2, 0, 18, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.CENTER;
        cp.setMargins(dp(28), dp(24), dp(28), dp(24));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> closeMig.run());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    /** 图片二维码解码（ZXing，含反色重试）。 */
    String decodeQrImage(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, bounds);
            int sample = 1;
            while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048)
                sample *= 2;
            Bitmap bmp;
            try (InputStream in2 = getContentResolver().openInputStream(uri)) {
                BitmapFactory.Options opt = new BitmapFactory.Options();
                opt.inSampleSize = sample;
                bmp = BitmapFactory.decodeStream(in2, null, opt);
            }
            if (bmp == null) return null;
            int w = bmp.getWidth(), h = bmp.getHeight();
            int[] pixels = new int[w * h];
            bmp.getPixels(pixels, 0, w, 0, 0, w, h);
            bmp.recycle();
            com.google.zxing.RGBLuminanceSource source =
                    new com.google.zxing.RGBLuminanceSource(w, h, pixels);
            Map<com.google.zxing.DecodeHintType, Object> hints =
                    new java.util.EnumMap<>(com.google.zxing.DecodeHintType.class);
            hints.put(com.google.zxing.DecodeHintType.TRY_HARDER, Boolean.TRUE);
            com.google.zxing.MultiFormatReader reader =
                    new com.google.zxing.MultiFormatReader();
            try {
                return reader.decode(new com.google.zxing.BinaryBitmap(
                        new com.google.zxing.common.HybridBinarizer(source)), hints)
                        .getText();
            } catch (Exception e1) {
                try {
                    return reader.decode(new com.google.zxing.BinaryBitmap(
                            new com.google.zxing.common.HybridBinarizer(
                                    source.invert())), hints).getText();
                } catch (Exception e2) {
                    return null;
                }
            }
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- 验证（TOTP）页 ----------
    View totpPage() {
        LinearLayout c = col();
        LinearLayout h = header(t("验证"), null);
        TextView add = fab("＋");
        add.setOnClickListener(v -> showAddTotpOptions());
        h.addView(add);
        c.addView(h);
        // 搜索与密码页同一版式；搜索全局，不被当前文件夹困住
        LinearLayout search = row();
        search.setBackground(round(CARD2, 28));
        search.setPadding(dp(16), 0, dp(16), 0);
        search.addView(icon(R.drawable.ic_search, SUB, 22));
        EditText q = new EditText(this);
        q.setIncludeFontPadding(true);
        q.setHint(t("搜索验证器"));
        q.setText(totpQuery); fontSize(q, 16); q.setTextColor(INK);
        q.setHintTextColor(SUB);
        q.setBackground(null); q.setSingleLine(true);
        q.setPadding(dp(10), 0, 0, 0);
        q.setGravity(Gravity.CENTER_VERTICAL);
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            public void onTextChanged(CharSequence s, int a, int b, int d) {}
            public void afterTextChanged(Editable s) {
                if (s.toString().equals(totpQuery)) return;
                totpQuery = s.toString();
                if (totpSearchRefresh != null)
                    handler.removeCallbacks(totpSearchRefresh);
                totpSearchRefresh = MainActivity.this::refreshTotpListOnly;
                handler.postDelayed(totpSearchRefresh, 120);
            }
        });
        search.addView(q, new LinearLayout.LayoutParams(0, dp(52), 1));
        c.addView(search, lp(-1, dp(52)));
        // 分类文件夹板块整套复制密码页：全部/各文件夹/+ 纯圆钮，
        // 文件夹数据共用一份，隐藏账号开时 chips 照常显示
        LinearLayout folderWrap = col();
        folderWrap.setTag("totpfolderbar");
        c.addView(folderWrap);
        fillFolderBar(folderWrap, true);
        LinearLayout list = col();
        list.setTag("totplist");
        c.addView(list);
        fillTotpList(list);
        return pullRefreshPage(c);
    }

    void refreshTotpListOnly() {
        View bar = pageHost == null ? null
                : pageHost.findViewWithTag("totpfolderbar");
        if (bar instanceof LinearLayout) fillFolderBar((LinearLayout) bar, true);
        View list = pageHost == null ? null
                : pageHost.findViewWithTag("totplist");
        if (list instanceof LinearLayout) fillTotpList((LinearLayout) list);
    }

    void fillTotpList(LinearLayout list) {
        stopTotpTick();
        list.removeAllViews();
        String q = totpQuery.trim().toLowerCase();
        List<Vault.Item> items = new ArrayList<>();
        for (Vault.Item i : vault.items) {
            if (i.deleted || i.totp.isEmpty()) continue;
            if (ExportRecord.isHiddenCredential(i)) continue;
            if (q.isEmpty()) {
                // 点文件夹只筛选该文件夹的验证条目，全部显示所有
                if (!totpFolderFilter.isEmpty()
                        && !totpFolderFilter.equals(
                                i.folderId == null ? "" : i.folderId)) continue;
            } else {
                // 搜索全局跨文件夹，隐藏账号时仍可搜账号/网址真值
                Vault.Folder fo = folderById(i.folderId);
                String hay = i.title + " " + i.user + " " + i.url
                        + " " + (fo == null ? "" : fo.name);
                if (!hay.toLowerCase().contains(q)) continue;
            }
            items.add(i);
        }
        if (items.isEmpty()) {
            if (!q.isEmpty())
                list.addView(tv(t("没搜到"), 15, SUB, false),
                        lpM(-2, -2, 4, 28, 0, 0));
            else if (folderById(totpFolderFilter) != null)
                list.addView(tv(t("这里还没有条目"), 15, SUB, false),
                        lpM(-2, -2, 4, 28, 0, 0));
            return;
        }
        // 卡片只建一次；每秒 tick 只更新码/倒计时文本，不整表重建
        final int n = items.size();
        final TextView[] codeViews = new TextView[n];
        final TextView[] countViews = new TextView[n];
        final Totp.Parsed[] parsed = new Totp.Parsed[n];
        for (int k = 0; k < n; k++) {
            Vault.Item i = items.get(k);
            parsed[k] = Totp.parse(i.totp);
            // 验证卡整套文字状态：小标题+大码+倒计时（共用 totpCardRow）
            TotpRow tr = totpCardRow(totpDisplayName(i), "", i);
            LinearLayout card = tr.view;
            card.setBackground(round(CARD, 28));
            card.setPadding(dp(20), dp(18), dp(20), dp(18));
            codeViews[k] = tr.code;
            countViews[k] = tr.count;
            final Totp.Parsed pp = parsed[k];
            card.setContentDescription(t("复制验证码"));
            card.setOnClickListener(v -> {
                if (selecting) return;
                copyWithFlash(card, CARD, lerpColor(CARD, ACCENT, 0.45f),
                        lerpColor(CARD, DANGER, 0.45f), 28, 0,
                        () -> Totp.code(pp, System.currentTimeMillis() / 1000),
                        "totp", null);
            });
            // 长按出菜单：编辑/复制验证码/移动到文件夹/删除，
            // 点卡复制与动态码 tick 不受影响
            card.setOnLongClickListener(v -> {
                showTotpItemMenu(i, pp);
                return true;
            });
            LinearLayout wrap = col();
            wrap.addView(card, lpM(-1, -2, 0, 12, 0, 0));
            list.addView(wrap);
        }
        totpTick = startCodeTick(parsed, codeViews, countViews);
    }

    /** 验证卡长按菜单：编辑/复制验证码/移动到文件夹/删除，
     *  与密码卡长按菜单同一版式；移动后当前筛选列表所见即所得刷新。 */
    void showTotpItemMenu(Vault.Item i, Totp.Parsed pp) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(20), dp(22), dp(20), dp(16));
        TextView head = tv(i.title.isEmpty() ? t("未命名")
                : displayTotpTitle(i.title), 17, INK, true);
        head.setSingleLine(true);
        head.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(head, lpM(-1, -2, 4, 0, 4, 4));
        card.addView(addOptionRow(R.drawable.ic_edit, t("编辑"), "", v -> {
            dismissConfirm();
            editItem(i, i.type);
        }));
        card.addView(addCopyOptionRow(t("复制验证码"),
                () -> Totp.code(pp, System.currentTimeMillis() / 1000), "totp"));
        String site = Totp.normalizeWebsiteUrl(i.url);
        if (site != null && !site.isEmpty())
            card.addView(addOptionRow(R.drawable.ic_link, t("打开网址"), "",
                    v -> {
                        dismissConfirm();
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse(site)));
                        } catch (Exception e) {
                            toast("打不开网址");
                        }
                    }));
        card.addView(addOptionRow(R.drawable.ic_folder, t("移动到文件夹"), "",
                v -> {
                    dismissConfirm();
                    showFolderPicker(i.folderId, true, fid -> {
                        if (!fid.equals(i.folderId == null ? "" : i.folderId)) {
                            i.folderId = fid;
                            touchItem(i);
                            saveQuiet();
                        }
                        pageCache[0] = null;
                        refreshTotpListOnly();
                        toast("已移动");
                    });
                }));
        card.addView(addOptionRow(R.drawable.ic_trash, t("删除"), "", v -> {
            dismissConfirm();
            deleteItemRecord(i);
            saveQuiet();
            pageCache[0] = null;
            refreshTotpListOnly();
        }));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 14, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }

    void stopTotpTick() {
        if (totpTick != null) { handler.removeCallbacks(totpTick); totpTick = null; }
    }

    // ---------- 通行密钥页 ----------
    View passkeysPage() {
        LinearLayout c = col();
        LinearLayout h = header(t("通行密钥"), null);
        // 头部只留收藏星、系统设置入口；通行密钥页不用小眼睛。
        ImageView favBtn = icon(passkeyFavOnly ? R.drawable.ic_star_filled
                : R.drawable.ic_star, passkeyFavOnly ? ACCENT : SUB, 26);
        favBtn.setPadding(dp(13), dp(13), dp(13), dp(13));
        favBtn.setBackground(round(passkeyFavOnly ? ACCENT_SOFT : CARD2, 26));
        favBtn.setContentDescription(t("收藏"));
        favBtn.setOnClickListener(v -> {
            passkeyFavOnly = !passkeyFavOnly;
            setIcon(favBtn, passkeyFavOnly ? R.drawable.ic_star_filled
                    : R.drawable.ic_star, passkeyFavOnly ? ACCENT : SUB);
            favBtn.setBackground(round(passkeyFavOnly ? ACCENT_SOFT : CARD2, 26));
            refreshPasskeyListOnly();
        });
        h.addView(favBtn, lpM(dp(52), dp(52), 0, 0, 10, 0));
        ImageView systemBtn = icon(R.drawable.ic_autofill, ACCENT, 26);
        systemBtn.setPadding(dp(13), dp(13), dp(13), dp(13));
        systemBtn.setBackground(round(ACCENT_SOFT, 26));
        systemBtn.setContentDescription(t("系统设置启用 Keyo"));
        systemBtn.setOnClickListener(v -> openPasskeySettings());
        h.addView(systemBtn, lp(dp(52), dp(52)));
        c.addView(h);
        // 搜索与密码/验证页同一版式；搜索全局，不被当前文件夹困住
        LinearLayout search = row();
        search.setBackground(round(CARD2, 28));
        search.setPadding(dp(16), 0, dp(16), 0);
        search.addView(icon(R.drawable.ic_search, SUB, 22));
        EditText q = new EditText(this);
        q.setIncludeFontPadding(true);
        q.setHint(t("搜索通行密钥"));
        q.setText(passkeyQuery); fontSize(q, 16); q.setTextColor(INK);
        q.setHintTextColor(SUB);
        q.setBackground(null); q.setSingleLine(true);
        q.setPadding(dp(10), 0, 0, 0);
        q.setGravity(Gravity.CENTER_VERTICAL);
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            public void onTextChanged(CharSequence s, int a, int b, int d) {}
            public void afterTextChanged(Editable s) {
                if (s.toString().equals(passkeyQuery)) return;
                passkeyQuery = s.toString();
                if (passkeySearchRefresh != null)
                    handler.removeCallbacks(passkeySearchRefresh);
                passkeySearchRefresh = MainActivity.this::refreshPasskeyListOnly;
                handler.postDelayed(passkeySearchRefresh, 120);
            }
        });
        search.addView(q, new LinearLayout.LayoutParams(0, dp(52), 1));
        c.addView(search, lp(-1, dp(52)));
        LinearLayout folderWrap = col();
        folderWrap.setTag("passkeyfolderbar");
        c.addView(folderWrap);
        fillFolderBar(folderWrap, 2);
        LinearLayout list = col();
        list.setTag("passkeylist");
        c.addView(list);
        fillPasskeyList(list);
        return pullRefreshPage(c);
    }

    void refreshPasskeyListOnly() {
        View bar = pageHost == null ? null
                : pageHost.findViewWithTag("passkeyfolderbar");
        if (bar instanceof LinearLayout) fillFolderBar((LinearLayout) bar, 2);
        View list = pageHost == null ? null
                : pageHost.findViewWithTag("passkeylist");
        if (list instanceof LinearLayout) fillPasskeyList((LinearLayout) list);
        refreshMultiBar();
    }

    void fillPasskeyList(LinearLayout list) {
        list.removeAllViews();
        List<Vault.Item> items = filtered("passkey");
        if (items.isEmpty()) {
            if (!passkeyQuery.trim().isEmpty()) {
                list.addView(tv(t("没搜到"), 15, SUB, false),
                        lpM(-2, -2, 4, 28, 0, 0));
            } else if (folderById(passkeyFolderFilter) != null
                    || "none".equals(passkeyFolderFilter)
                    || passkeyFavOnly) {
                list.addView(tv(t("这里还没有条目"), 15, SUB, false),
                        lpM(-2, -2, 4, 28, 0, 0));
            } else {
                // 空态不放大卡片：启用入口在右上系统按钮，
                // 这里只留一行提示。
                TextView hint = tv(t("还没有通行密钥，去网站或 App 创建时选择 Keyo"),
                        14, SUB, false);
                hint.setGravity(Gravity.CENTER);
                list.addView(hint, lpM(-1, -2, 4, 28, 4, 0));
            }
            return;
        }
        for (Vault.Item i : items) list.addView(itemCard(i));
    }

    // ---------- 卡包页 ----------
    View cardsPage() {
        LinearLayout c = col();
        LinearLayout h = header(t("卡包"), null);
        TextView add = fab("＋");
        add.setOnClickListener(v -> editItem(null, "card"));
        h.addView(add);
        c.addView(h);
        List<Vault.Item> items = filtered("card");
        // 空态留白，不写说明文字
        for (Vault.Item i : items) {
            LinearLayout card = col();
            boolean sel = selecting && selected.contains(i.id);
            card.setBackground(round(sel ? (isDarkTheme() ? ACCENT_SOFT : ACCENT_DARK) : ACCENT, 28));
            card.setPadding(dp(24), dp(22), dp(24), dp(22));
            LinearLayout head = row();
            head.addView(entryAvatarView(i, 40, true),
                    lpM(dp(40), dp(40), 0, 0, 12, 0));
            head.addView(tv(i.title, 18, WHITE, true),
                    new LinearLayout.LayoutParams(0, -2, 1));
            if (selecting) head.addView(checkCircle(sel, true), lp(dp(30), dp(30)));
            card.addView(head);
            String num = i.user.replaceAll("\\s", "");
            // 隐私隐藏开时尾号也藏，只剩卡名
            String masked = hideAccounts() ? "•••• •••• •••• ••••"
                    : num.length() > 4
                    ? "•••• •••• •••• " + num.substring(num.length() - 4) : num;
            // 化繁为简：卡包卡只留头像+卡名+打码尾号，
            // 有效期/CVV 与复制图标不显示（点卡进编辑可看可复制）
            TextView n = tv(masked, 22, WHITE, true);
            n.setPadding(0, dp(14), 0, 0);
            card.addView(n);
            card.setOnClickListener(v -> {
                if (selecting) {
                    if (!selected.remove(i.id)) selected.add(i.id);
                    boolean nowSel = selected.contains(i.id);
                    card.setBackground(round(nowSel ? (isDarkTheme() ? ACCENT_SOFT : ACCENT_DARK) : ACCENT, 28));
                    LinearLayout headRow = (LinearLayout) card.getChildAt(0);
                    TextView check = (TextView) headRow.getChildAt(2);
                    check.setText(nowSel ? "✓" : "");
                    check.setTextColor(nowSel ? ACCENT : WHITE);
                    check.setBackground(nowSel ? round(WHITE, 14)
                            : roundStroke(0x00000000, 14, ACCENT_SOFT));
                    refreshMultiBar();
                } else editItem(i, "card");
            });
            card.setOnLongClickListener(v -> {
                selecting = true; selected.clear(); selected.add(i.id); renderPage();
                return true;
            });
            LinearLayout wrap = col();
            wrap.addView(card, lpM(-1, -2, 0, 12, 0, 0));
            c.addView(wrap);
        }
        return pullRefreshPage(c);
    }

    // ---------- 生成页 ----------
    /** 预览字号按长度收：卡片高度固定，长密码只在卡内换行，绝不顶布局。 */
    void fitGenText(TextView out, int len, float big) {
        fontSize(out, len <= 20 ? big : len <= 40 ? big - 3 : big - 6);
    }

    int lerpColor(int a, int b, float t) {
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }

    /** 随机密码控件大统一：长度标签+数字胶囊、M3E 粗轨道滑杆、字符选项 chips 一行。
     *  生成页与随机密码弹窗共用这一套，状态同为 genLen/genUpper/genDigit/genSymbol，
     *  改动实时回调 regen 只更新预览文本，不整页重建（保留 v0.8 所见即所得修复）。
     *  chips 只用于字符选项这类多选标签；解锁方式等真开关仍是 M3Switch，不混用。 */
    View genControls(Runnable regen) {
        LinearLayout box = col();
        LinearLayout lenRow = row();
        lenRow.addView(tv(t("长度"), 15, INK, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView lenVal = tv(String.valueOf(genLen), 15, ACCENT, true);
        lenVal.setGravity(Gravity.CENTER);
        lenVal.setBackground(round(ACCENT_SOFT, 14));
        lenVal.setPadding(dp(14), dp(5), dp(14), dp(5));
        lenVal.setMinWidth(dp(52));
        lenVal.setClickable(true);
        lenVal.setContentDescription(t("密码长度"));
        lenRow.addView(lenVal);
        // 双击长度胶囊变输入框：输完回车或失焦生效，8–64 自动收口，
        // 滑杆、预览、落盘同一份状态；生成页与弹窗共用。
        EditText lenInput = new EditText(this);
        lenInput.setTextSize(15);
        lenInput.setTextColor(ACCENT);
        lenInput.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        lenInput.setGravity(Gravity.CENTER);
        lenInput.setBackground(round(ACCENT_SOFT, 14));
        lenInput.setPadding(dp(14), dp(5), dp(14), dp(5));
        lenInput.setMinWidth(dp(72));
        lenInput.setSingleLine(true);
        lenInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        lenInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        lenInput.setSelectAllOnFocus(true);
        lenInput.setVisibility(View.GONE);
        lenRow.addView(lenInput);
        box.addView(lenRow, lpM(-1, -2, 4, 20, 4, 0));
        GenSlider slider = new GenSlider();
        final long[] lastLenTap = {0};
        final boolean[] lenEditing = {false};
        Runnable commitLen = () -> {
            if (!lenEditing[0]) return;
            lenEditing[0] = false;
            int v = genLen;
            try {
                v = Integer.parseInt(lenInput.getText().toString().trim());
            } catch (Exception ignored) { }
            v = Math.max(8, Math.min(64, v));
            lenInput.setVisibility(View.GONE);
            lenVal.setVisibility(View.VISIBLE);
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(
                    lenInput.getWindowToken(), 0);
            if (v != genLen) {
                genLen = v;
                saveGenPrefs();
                slider.frac = (genLen - 8) / 56f;
                slider.invalidate();
                regen.run();
            }
            lenVal.setText(String.valueOf(genLen));
        };
        lenVal.setOnClickListener(v -> {
            long now = System.currentTimeMillis();
            if (now - lastLenTap[0] > 350) {
                lastLenTap[0] = now;
                return;
            }
            lastLenTap[0] = 0;
            lenEditing[0] = true;
            lenInput.setText(String.valueOf(genLen));
            lenVal.setVisibility(View.GONE);
            lenInput.setVisibility(View.VISIBLE);
            lenInput.requestFocus();
            lenInput.selectAll();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(lenInput,
                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
        lenInput.setOnEditorActionListener((v, actionId, event) -> {
            commitLen.run();
            return true;
        });
        lenInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) commitLen.run();
        });
        slider.setContentDescription(t("密码长度"));
        slider.listener = v -> {
            if (v == genLen) return;
            genLen = v;
            saveGenPrefs();
            lenVal.setText(String.valueOf(genLen));
            regen.run();
        };
        box.addView(slider, lpM(-1, dp(48), 0, 4, 0, 0));
        LinearLayout chips = row();
        String[] labels = {t("大写"), t("数字"), t("符号")};
        for (int i = 0; i < 3; i++) {
            LinearLayout.LayoutParams cp =
                    new LinearLayout.LayoutParams(0, dp(48), 1);
            if (i > 0) cp.setMargins(dp(10), 0, 0, 0);
            chips.addView(genChip(labels[i], i, regen), cp);
        }
        box.addView(chips, lpM(-1, -2, 0, 6, 0, 0));
        return box;
    }

    boolean genOption(int idx) {
        return idx == 0 ? genUpper : idx == 1 ? genDigit : genSymbol;
    }

    /** 字符选项胶囊：选中深青绿底白字+小勾，未选 tonal 浅底次级字，点按平滑过渡。 */
    TextView genChip(String label, int idx, Runnable regen) {
        boolean on = genOption(idx);
        TextView chip = tv((on ? "✓ " : "") + label, 15, on ? WHITE : SUB, true);
        chip.setGravity(Gravity.CENTER);
        fitOneLine(chip, 15, 11);
        chip.setBackground(round(on ? ACCENT : CARD2, 24));
        chip.setContentDescription(label + (on ? t("，已选中") : t("，未选中")));
        chip.setOnClickListener(v -> {
            if (idx == 0) genUpper = !genUpper;
            else if (idx == 1) genDigit = !genDigit;
            else genSymbol = !genSymbol;
            boolean now = genOption(idx);
            chip.setText((now ? "✓ " : "") + label);
            chip.setContentDescription(label + (now ? t("，已选中") : t("，未选中")));
            int fromBg = now ? CARD2 : ACCENT, toBg = now ? ACCENT : CARD2;
            int fromFg = now ? SUB : WHITE, toFg = now ? WHITE : SUB;
            GradientDrawable chipBg = round(fromBg, 24);
            chip.setBackground(chipBg);
            Object prev = chip.getTag();
            if (prev instanceof ValueAnimator) ((ValueAnimator) prev).cancel();
            ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(180);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                float t = (Float) a.getAnimatedValue();
                chipBg.setColor(lerpColor(fromBg, toBg, t));
                chip.setTextColor(lerpColor(fromFg, toFg, t));
            });
            chip.setTag(anim);
            anim.start();
            saveGenPrefs();
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            regen.run();
        });
        return chip;
    }

    /** M3 Expressive 粗轨道滑杆：14dp 圆角轨道（已选深青绿/未选 tonal），
     *  竖向胶囊 thumb 带白色描边；拖动 thumb 严格跟随手指，值 8–64 实时回调。 */
    interface GenSliderListener { void onValue(int v); }

    class GenSlider extends View {
        final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        GenSliderListener listener;
        float frac; // 0..1，拖动中连续跟手，松手吸附到整数值位置

        GenSlider() {
            super(MainActivity.this);
            frac = (genLen - 8) / 56f;
            setClickable(true);
            setFocusable(true);
        }
        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), dp(48));
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            android.graphics.Paint p = paint;
            float pad = dp(12), left = pad, right = getWidth() - pad;
            float cy = getHeight() / 2f, trackH = dp(14), r = trackH / 2f;
            float cx = left + frac * (right - left);
            // 未选轨道 tonal 浅色
            p.setColor(CARD);
            canvas.drawRoundRect(left, cy - r, right, cy + r, r, r, p);
            // 已选轨道深青绿
            p.setColor(ACCENT);
            canvas.drawRoundRect(left, cy - r, Math.max(cx, left + trackH), cy + r, r, r, p);
            // 竖向胶囊 thumb：白色描边 + 深青绿芯
            float tw = dp(10), th = dp(34), stroke = dp(3);
            p.setColor(WHITE);
            canvas.drawRoundRect(cx - tw / 2 - stroke, cy - th / 2 - stroke,
                    cx + tw / 2 + stroke, cy + th / 2 + stroke,
                    (tw + stroke * 2) / 2, (tw + stroke * 2) / 2, p);
            p.setColor(ACCENT);
            canvas.drawRoundRect(cx - tw / 2, cy - th / 2, cx + tw / 2, cy + th / 2,
                    tw / 2, tw / 2, p);
        }
        void updateFromX(float x) {
            float pad = dp(12), left = pad, right = getWidth() - pad;
            if (right <= left) return;
            frac = Math.max(0f, Math.min(1f, (x - left) / (right - left)));
            int v = 8 + Math.round(frac * 56);
            invalidate();
            if (listener != null) listener.onValue(v);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_MOVE:
                    if (getParent() != null)
                        getParent().requestDisallowInterceptTouchEvent(true);
                    updateFromX(e.getX());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (getParent() != null)
                        getParent().requestDisallowInterceptTouchEvent(false);
                    frac = (genLen - 8) / 56f; // 松手吸附到整数值，松手即所得
                    invalidate();
                    performClick();
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }
        @Override public boolean performClick() {
            super.performClick();
            return true;
        }
    }

    View generatorPage() {
        LinearLayout c = col();
        c.addView(header(t("生成"), null));
        if (genResult.isEmpty()) genResult = generate();
        LinearLayout card = col();
        card.setBackground(round(CARD, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(24));
        TextView out = tv(genResult, 22, INK, true);
        out.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        out.setTextIsSelectable(true);
        fitGenText(out, genLen, 22);
        card.addView(out);
        // 预览卡固定高：拖长度时卡片不长高缩矮，滑杆位置纹丝不动
        c.addView(card, lp(-1, dp(140)));
        Runnable refresh = () -> {
            genResult = generate();
            fitGenText(out, genLen, 22);
            out.setText(genResult);
        };
        TextView regen = pillButton(t("重新生成"), ACCENT, WHITE);
        regen.setOnClickListener(v -> refresh.run());
        c.addView(regen, lpM(-1, dp(56), 0, 16, 0, 0));
        TextView cp = pillButton(t("复制"), CARD2, ACCENT);
        cp.setOnClickListener(v -> copyWithFlash(cp, CARD2, ACCENT, DANGER,
                28, ACCENT, () -> genResult, "generated", null));
        c.addView(cp, lpM(-1, dp(52), 0, 12, 0, 0));
        // 长度粗滑杆 + 字符 chips：与随机密码弹窗同一套控件同一份状态
        c.addView(genControls(refresh));
        return scrollPage(c);
    }

    String generate() {
        return PasswordGen.generate(secureRandom, genLen,
                genUpper, genDigit, genSymbol);
    }

    String autofillStatus() {
        if (Build.VERSION.SDK_INT < 26) return t("系统版本太低，需 Android 8 以上");
        try {
            AutofillManager am = (AutofillManager) getSystemService(AutofillManager.class);
            if (am == null || !am.isAutofillSupported()) return t("这台设备不支持自动填充");
            if (am.hasEnabledAutofillServices()) return t("已启用");
            return t("未启用，点按设置");
        } catch (Exception e) {
            return t("点按去系统设置选择");
        }
    }


    // ---------- 个人资料：名称 + 头像（只存本机） ----------
    SharedPreferences profilePrefs() {
        return getSharedPreferences("profile", MODE_PRIVATE);
    }
    String profileNameRaw() {
        // 旧配置字段缺失/类型变化给默认值，不许拖垮导出整包
        try {
            String n = profilePrefs().getString("name", "");
            return n == null ? "" : n;
        } catch (Exception e) { return ""; }
    }
    String profileName() {
        String n = profileNameRaw().trim();
        return n.isEmpty() ? t("Keyo 用户") : n;
    }
    File avatarFile() { return new File(getFilesDir(), "avatar.jpg"); }
    File itemAvatarFile(Vault.Item i) {
        String name = i.avatar != null
                && SyncCore.isSafeAvatarName(i.avatar)
                ? i.avatar : i.id + ".jpg";
        return new File(new File(getFilesDir(), "avatars"), name);
    }
    /** 方图圆形裁剪（个人资料/条目头像共用）。 */
    Bitmap circleBitmap(Bitmap src) {
        int size = Math.min(src.getWidth(), src.getHeight());
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        android.graphics.Path clip = new android.graphics.Path();
        clip.addCircle(size / 2f, size / 2f, size / 2f,
                android.graphics.Path.Direction.CW);
        canvas.clipPath(clip);
        canvas.drawBitmap(src, new android.graphics.Rect(
                (src.getWidth() - size) / 2, (src.getHeight() - size) / 2,
                (src.getWidth() + size) / 2, (src.getHeight() + size) / 2),
                new RectF(0, 0, size, size), paint);
        return out;
    }
    Bitmap itemAvatarBitmap(Vault.Item i) {
        if (i == null || i.avatar == null || i.avatar.isEmpty()) return null;
        File f = itemAvatarFile(i);
        if (!f.exists()) return null;
        long stamp = f.lastModified() * 31 + f.length();
        Bitmap cached = entryAvatarCache.get(i.id);
        if (cached != null && entryAvatarStamps.getOrDefault(i.id, -1L) == stamp)
            return cached;
        Bitmap src = BitmapFactory.decodeFile(f.getAbsolutePath());
        if (src == null) return null;
        Bitmap out = circleBitmap(src);
        entryAvatarCache.put(i.id, out);
        entryAvatarStamps.put(i.id, stamp);
        return out;
    }
    /** 条目头像：有图圆形图；无图首字/类型线条图标 tonal 圆。 */
    View entryAvatarView(Vault.Item i, int sizeDp, boolean onDark) {
        FrameLayout box = new FrameLayout(this);
        box.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        Bitmap bmp = itemAvatarBitmap(i);
        if (bmp != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            return box;
        }
        box.setBackground(round(onDark ? SURFACE : ACCENT_SOFT, sizeDp / 2f));
        String title = i == null ? "" : i.title.trim();
        if (!title.isEmpty()) {
            TextView initial = tv(title.substring(0, 1), sizeDp * 0.38f,
                    ACCENT_DARK, true);
            initial.setGravity(Gravity.CENTER);
            box.addView(initial, new FrameLayout.LayoutParams(-1, -1));
        } else {
            int res = i != null && "totp".equals(i.type) ? R.drawable.ic_shield
                    : i != null && "card".equals(i.type) ? R.drawable.ic_wallet
                    : R.drawable.ic_lock;
            ImageView iv = icon(res, ACCENT_DARK, sizeDp);
            int pad = dp(sizeDp * 0.26f);
            iv.setPadding(pad, pad, pad, pad);
            box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        }
        return box;
    }
    void deleteItemAvatar(Vault.Item i) {
        if (i == null) return;
        itemAvatarFile(i).delete();
        new File(new File(getFilesDir(), "avatars"), i.id + ".jpg").delete();
        entryAvatarCache.remove(i.id);
        entryAvatarStamps.remove(i.id);
        i.avatar = "";
    }
    void invalidateProfilePages() {
        pageCache[0] = null;
        pageCache[1] = null;
        pageCache[2] = null;
    }
    /** 头像圆形位图（文件已是 256 方图，显示时圆形裁剪，带缓存）。 */
    Bitmap avatarBitmap() {
        File f = avatarFile();
        if (!f.exists()) { avatarCache = null; avatarCacheStamp = -1; return null; }
        long stamp = f.lastModified() * 31 + f.length();
        if (avatarCache != null && stamp == avatarCacheStamp) return avatarCache;
        Bitmap src = BitmapFactory.decodeFile(f.getAbsolutePath());
        if (src == null) return null;
        Bitmap out = circleBitmap(src);
        avatarCache = out; avatarCacheStamp = stamp;
        return out;
    }
    /** 圆形头像：有图显示图；无图有名称显示首字；都没有显示线条锁。 */
    View avatarView(int sizeDp) { return avatarView(sizeDp, null); }
    /** lp 非空（解锁页）时回落标志/首字/底色跟图标色；自选照片不染色。 */
    View avatarView(int sizeDp, IconPalette.Palette lp) {
        FrameLayout box = new FrameLayout(this);
        box.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        Bitmap bmp = avatarBitmap();
        if (bmp != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            return box;
        }
        // 应用内标志与解锁页同一派生：lp 为空时也按有效图标色算
        if (lp == null)
            lp = IconPalette.lockPalette(effectiveIconColor(), isDarkTheme());
        box.setBackground(round(lp.soft, sizeDp / 2f));
        String raw = profileNameRaw().trim();
        if (!raw.isEmpty()) {
            TextView initial = tv(raw.substring(0, 1), sizeDp * 0.38f,
                    lp != null ? lp.mark : ACCENT_DARK, true);
            initial.setGravity(Gravity.CENTER);
            box.addView(initial, new FrameLayout.LayoutParams(-1, -1));
        } else {
            ImageView iv = icon(R.drawable.ic_keyo_mark,
                    lp != null ? lp.mark : ACCENT_DARK, sizeDp);
            int pad = dp(sizeDp * 0.26f);
            iv.setPadding(pad, pad, pad, pad);
            box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        }
        return box;
    }
    View profileCard() {
        LinearLayout r = row();
        r.setBackground(round(CARD2, 24));
        r.setPadding(dp(16), dp(14), dp(12), dp(14));
        r.setContentDescription(t("编辑资料"));
        r.addView(avatarView(56));
        LinearLayout texts = col();
        TextView name = tv(profileName(), 18, INK, true);
        texts.addView(name);
        texts.addView(tv(t("编辑资料"), 13, ACCENT, false), lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams()).setMargins(dp(14), 0, dp(8), 0);
        r.addView(icon(R.drawable.ic_chevron, OUTLINE, 20));
        r.setOnClickListener(v -> editProfilePage());
        return r;
    }
    void editProfilePage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("编辑资料")));
        LinearLayout center = col();
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        View avatar = avatarView(96);
        avatar.setContentDescription(t("更换头像"));
        avatar.setOnClickListener(v -> pickAvatar());
        // 与条目头像同一套：长按移除恢复默认
        avatar.setOnLongClickListener(v -> {
            if (!avatarFile().exists()) return true;
            if (profileNameField != null)
                profileDraftName = profileNameField.getText().toString();
            avatarFile().delete();
            avatarCache = null; avatarCacheStamp = -1;
            invalidateProfilePages();
            toast("已移除头像");
            editProfilePage();
            return true;
        });
        center.addView(avatar);
        c.addView(center, lpM(-1, -2, 0, 8, 0, 4));
        TextView change = pillButton(t("更换头像"), CARD2, ACCENT);
        change.setOnClickListener(v -> pickAvatar());
        c.addView(change, lpM(-1, dp(52), 0, 14, 0, 0));
        if (avatarFile().exists()) {
            TextView remove = pillButton(t("移除头像"), DANGER_SOFT, DANGER);
            remove.setOnClickListener(v -> {
                if (profileNameField != null)
                    profileDraftName = profileNameField.getText().toString();
                avatarFile().delete();
                avatarCache = null; avatarCacheStamp = -1;
                invalidateProfilePages();
                toast("已移除头像");
                editProfilePage();
            });
            c.addView(remove, lpM(-1, dp(52), 0, 10, 0, 0));
        }
        profileNameField = field(c, t("名称"),
                profileDraftName != null ? profileDraftName : profileNameRaw(), false);
        TextView save = pillButton(t("保存"), ACCENT, WHITE);
        save.setOnClickListener(v -> {
            profilePrefs().edit().putString("name",
                    profileNameField.getText().toString().trim()).apply();
            profileDraftName = null;
            invalidateProfilePages();
            toast("已保存");
            showMain(); // 回来源页（设置）
        });
        c.addView(save, lpM(-1, dp(54), 0, 24, 0, 0));
        overlay(c);
    }
    void pickAvatar() {
        if (profileNameField != null)
            profileDraftName = profileNameField.getText().toString();
        pickImageFromAlbum(REQ_AVATAR);
    }
    /** 头像导入共用：降采样、居中方裁、缩到 256（个人资料/条目同一套）。 */
    Bitmap decodeSquare256(Uri uri) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            int sample = 1;
            while (Math.min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512)
                sample *= 2;
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = sample;
            Bitmap src;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                src = BitmapFactory.decodeStream(in, null, opt);
            }
            if (src == null) return null;
            int side = Math.min(src.getWidth(), src.getHeight());
            Bitmap square = Bitmap.createBitmap(src,
                    (src.getWidth() - side) / 2, (src.getHeight() - side) / 2,
                    side, side);
            return Bitmap.createScaledBitmap(square, 256, 256, true);
        } catch (Exception e) {
            return null;
        }
    }
    boolean writeAvatarJpeg(Bitmap bmp, File dest) {
        try {
            if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
            File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, out);
            }
            if (!tmp.renameTo(dest)) {
                try (InputStream in = new java.io.FileInputStream(tmp);
                     OutputStream out = new FileOutputStream(dest)) {
                    byte[] b = new byte[8192]; int n;
                    while ((n = in.read(b)) > 0) out.write(b, 0, n);
                }
                tmp.delete();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
    boolean saveAvatar(Uri uri) {
        Bitmap bmp = decodeSquare256(uri);
        if (bmp == null) return false;
        boolean ok = writeAvatarJpeg(bmp, avatarFile());
        if (ok) { avatarCache = null; avatarCacheStamp = -1; }
        return ok;
    }
    void openAutofillSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            catch (Exception ignored) { toast(t("打不开系统设置")); }
        }
    }

    // ---------- 设置页（资料卡 + 搜索 + 独立卡分簇，一眼找到功能） ----------
    class SettingEntry {
        final String group, title, sub, keywords;
        final int icon;
        final boolean danger, searchOnly;
        final Runnable action;
        SettingEntry(String group, int icon, String title, String sub,
                String keywords, boolean danger, boolean searchOnly, Runnable action) {
            this.group = group; this.icon = icon; this.title = title; this.sub = sub;
            this.keywords = keywords; this.danger = danger;
            this.searchOnly = searchOnly; this.action = action;
        }
    }
    int deletedItemCount() {
        int n = 0;
        for (Vault.Item i : vault.items)
            if (i.deleted && !ExportRecord.CREDENTIAL_TITLE.equals(i.title))
                n++;
        return n;
    }
    String deletedCountSummary() {
        int n = deletedItemCount();
        return n > 0 ? n + t(" 条已删除，点按恢复")
                : t("没有已删除条目");
    }
    /** 恢复已删除：墓碑条目与文件夹全部复活（真删除也能找回，
     *  恢复后可再删）。数据不见时先来这里，不清数据不卸载。 */
    void restoreDeleted() {
        int n = 0;
        for (Vault.Folder f : vault.folders)
            if (f.deleted) { f.deleted = false; touchFolder(f); }
        for (Vault.Item i : vault.items)
            if (i.deleted) {
                i.deleted = false;
                touchItem(i);
                n++;
            }
        if (n == 0) { toast(t("没有已删除条目")); return; }
        java.util.Arrays.fill(pageCache, null);
        saveQuiet();
        toast(t("已恢复 ") + n + t(" 条"));
        renderPage();
    }

    java.util.List<java.util.List<Vault.Item>> duplicateGroups() {
        java.util.Map<String, String> boundSecrets =
                new java.util.HashMap<>();
        for (Vault.Item i : vault.items)
            boundSecrets.put(i.id, boundTotpSecret(i));
        return ImportDedupe.duplicateGroups(vault.items, boundSecrets);
    }
    int duplicateExtraCount() {
        int n = 0;
        for (java.util.List<Vault.Item> group : duplicateGroups())
            n += Math.max(0, group.size() - 1);
        return n;
    }
    String duplicateSummary() {
        int n = duplicateExtraCount();
        return n > 0 ? n + t(" 条可合并") : t("没有重复条目");
    }
    void mergeDuplicatesConfirm() {
        int n = duplicateExtraCount();
        if (n == 0) { toast(t("没有重复条目")); return; }
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(t("合并重复条目"), 19, INK, true));
        TextView body = tv(n + t(" 条重复将被合并，保留信息最全的一条，其余移到已删除，可恢复。"),
                15, SUB, false);
        body.setLineSpacing(dp(5), 1f);
        card.addView(body, lpM(-1, -2, 0, 10, 0, 0));
        TextView ok = pillButton(t("合并"), ACCENT, WHITE);
        ok.setOnClickListener(v -> {
            dismissConfirm();
            mergeDuplicates();
        });
        card.addView(ok, lpM(-1, dp(52), 0, 18, 0, 0));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 10, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
    }
    void mergeDuplicates() {
        java.util.List<java.util.List<Vault.Item>> groups =
                duplicateGroups();
        int merged = 0;
        java.util.Map<String, Vault.Item> keeperByRemovedId =
                new java.util.HashMap<>();
        for (java.util.List<Vault.Item> group : groups) {
            Vault.Item keeper = null;
            for (Vault.Item i : group) {
                if (keeper == null) { keeper = i; continue; }
                boolean iCredential = i.id.equals(vault.exportRecordId);
                boolean keeperCredential =
                        keeper.id.equals(vault.exportRecordId);
                if (iCredential != keeperCredential) {
                    if (iCredential) keeper = i;
                    continue;
                }
                int score = ImportDedupe.completeness(i)
                        - ImportDedupe.completeness(keeper);
                if (score > 0 || (score == 0
                        && (i.updatedAt > keeper.updatedAt
                                || (i.updatedAt == keeper.updatedAt
                                        && i.rev > keeper.rev))))
                    keeper = i;
            }
            boolean keeperChanged = false;
            for (Vault.Item i : group) {
                if (i == keeper) continue;
                keeperChanged |= ImportDedupe.mergeExisting(keeper, i);
                i.deleted = true;
                touchItem(i);
                keeperByRemovedId.put(i.id, keeper);
                merged++;
            }
            if (keeperChanged) touchItem(keeper);
        }
        for (Vault.Item i : vault.items) {
            Vault.Item keeper = keeperByRemovedId.get(i.totpBindId);
            if (keeper != null && !i.deleted
                    && !keeper.id.equals(i.totpBindId)) {
                i.totpBindId = keeper.id;
                touchItem(i);
            }
        }
        java.util.Arrays.fill(pageCache, null);
        saveQuiet();
        toast(merged > 0 ? t("已合并 ") + merged + t(" 条")
                : t("没有重复条目"));
        renderPage();
    }
    int passkeyCount() {
        int n = 0;
        for (Vault.Item i : vault.items)
            if (!i.deleted && "passkey".equals(i.type)) n++;
        return n;
    }
    String passkeySummary() {
        if (Build.VERSION.SDK_INT < 34)
            return t("需 Android 14 以上");
        Boolean enabled = passkeyProviderEnabled();
        String state = Boolean.TRUE.equals(enabled) ? t("已启用")
                : Boolean.FALSE.equals(enabled) ? t("未启用")
                : t("系统设置启用 Keyo");
        return passkeyCount() + t(" 个 · ") + state;
    }
    /** 系统是否已启用 Keyo 通行密钥提供方。API 34 方法在部分设备
     *  不稳定，反射调用并兜底；查不到返回 null，不假装已启用。 */
    Boolean passkeyProviderEnabled() {
        if (Build.VERSION.SDK_INT < 34) return null;
        ComponentName service = new ComponentName(getPackageName(),
                getPackageName() + ".PasskeyCredentialProviderService");
        Boolean apiResult = null;
        try {
            Object manager = getSystemService("credential");
            if (manager != null) {
                Object result = manager.getClass().getMethod(
                        "isEnabledCredentialProviderService",
                        ComponentName.class).invoke(manager, service);
                if (result instanceof Boolean)
                    apiResult = (Boolean) result;
            }
        } catch (Exception ignored) {}
        if (Boolean.TRUE.equals(apiResult)) return true;
        // HyperOS 有时只改首选服务、不写启用名单；直接核对系统
        // credential_service 名单，名单里有才算真启用。
        boolean readable = false;
        for (String key : new String[]{"credential_service",
                "credential_service_primary"}) {
            try {
                String value = Settings.Secure.getString(
                        getContentResolver(), key);
                if (value == null) continue;
                readable = true;
                for (String part : value.split(":")) {
                    ComponentName component =
                            ComponentName.unflattenFromString(part.trim());
                    if (service.equals(component)) return true;
                }
            } catch (Exception ignored) {}
        }
        if (readable) return false;
        return apiResult;
    }
    void openPasskeySettings() {
        if (Build.VERSION.SDK_INT < 34) {
            toast(t("通行密钥需 Android 14 以上"));
            return;
        }
        Uri packageUri = Uri.parse("package:" + getPackageName());
        Intent[] candidates = {
                // 官方入口必须带 package 数据；不带时 HyperOS 设置页
                // 按 scheme 匹配不到，点按就像没反应。
                new Intent("android.settings.CREDENTIAL_PROVIDER", packageUri),
                new Intent("android.settings.CREDENTIAL_PROVIDER"),
                new Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                        packageUri)
        };
        for (Intent intent : candidates) {
            try {
                if (intent.resolveActivity(getPackageManager()) == null)
                    continue;
                startActivity(intent);
                return;
            } catch (Exception ignored) {
                // 继续试下一个入口，最后明示手动路径
            }
        }
        toast(t("请在系统设置“密码、通行密钥和自动填充”中启用 Keyo"));
    }

    // ---------- 清空数据（初始化，防误触三步） ----------
    java.util.List<File> cacheDirs() {
        java.util.List<File> dirs = new ArrayList<>();
        dirs.add(getCacheDir());
        if (Build.VERSION.SDK_INT >= 21) dirs.add(getCodeCacheDir());
        File ext = getExternalCacheDir();
        if (ext != null) dirs.add(ext);
        return dirs;
    }
    long deleteContents(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) {
            long n = f.length();
            return f.delete() ? n : 0;
        }
        long n = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) n += deleteContents(k);
        f.delete();
        return n;
    }
    /** 确认窗统一壳：压暗 + 底部卡，返回键/点外取消不执行。 */
    LinearLayout wipeSheet(String title, String body) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(title, 19, DANGER, true));
        TextView b = tv(body, 15, SUB, false);
        b.setLineSpacing(dp(5), 1f);
        card.addView(b, lpM(-1, -2, 0, 10, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.BOTTOM;
        cp.setMargins(dp(20), 0, dp(20), dp(28));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheetIn(card);
        return card;
    }
    void wipeCancelButton(LinearLayout card) {
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        card.addView(cancel, lpM(-1, dp(52), 0, 10, 0, 0));
    }
    /** 第一步警告：不可恢复，建议先导出备份。取消不删。 */
    void wipeDataWarn() {
        LinearLayout card = wipeSheet(t("清空数据？"),
                t("将删除全部密码、验证器、卡包、通行密钥、隐藏凭证、头像与设置，回到首次设置主密码状态，不可恢复。建议先导出备份。"));
        TextView next = pillButton(t("继续"), DANGER, WHITE);
        next.setOnClickListener(v -> { dismissConfirm(); wipeDataVerify(); });
        card.addView(next, lpM(-1, dp(52), 0, 18, 0, 0));
        wipeCancelButton(card);
    }
    /** 第二步验证：按当前解锁方式，主密码和/或指纹，验证过才进二次确认。 */
    void wipeDataVerify() {
        boolean pwOn = pwLoginEnabled();
        boolean bioOn = bioEnabled() && Build.VERSION.SDK_INT >= 28
                && bioUnavailableReason().isEmpty();
        LinearLayout card = wipeSheet(t("验证身份"),
                t("验证通过后还要再确认一次，取消不会删除任何数据。"));
        if (pwOn) {
            EditText pw = input("主密码", true);
            card.addView(passwordBox(pw, CARD2), lpM(-1, dp(54), 0, 16, 0, 0));
            TextView ok = pillButton(t("验证主密码"), ACCENT, WHITE);
            ok.setOnClickListener(v -> {
                String s = pw.getText().toString();
                if (s.isEmpty()) { toast("主密码不正确"); return; }
                ok.setEnabled(false);
                new Thread(() -> {
                    boolean good = vault.verifyMaster(s.toCharArray());
                    handler.post(() -> {
                        if (good) { dismissConfirm(); wipeDataConfirm(); }
                        else { ok.setEnabled(true); toast("主密码不正确"); }
                    });
                }).start();
            });
            card.addView(ok, lpM(-1, dp(52), 0, 14, 0, 0));
        }
        if (bioOn) {
            TextView bio = pillButton(t("指纹验证"),
                    pwOn ? CARD2 : ACCENT, pwOn ? ACCENT : WHITE);
            bio.setOnClickListener(v -> {
                String iv = unlockPrefs().getString("bio_iv", "");
                String ct = unlockPrefs().getString("bio_ct", "");
                Bio.unlock(this, iv, ct, bioThemeResId(), bioLogoBitmap(),
                        new Bio.Callback() {
                    public void onSuccess(String master) {
                        new Thread(() -> {
                            boolean good = vault.verifyMaster(
                                    master.toCharArray());
                            handler.post(() -> {
                                if (good) {
                                    dismissConfirm();
                                    wipeDataConfirm();
                                } else toast("指纹已失效");
                            });
                        }).start();
                    }
                    public void onError(String msg, boolean cancelled) {
                        if (!cancelled && msg != null && !msg.isEmpty())
                            toast(msg);
                    }
                });
            });
            card.addView(bio, lpM(-1, dp(52), 0, pwOn ? 10 : 18, 0, 0));
        }
        if (!pwOn && !bioOn)
            card.addView(tv(t("当前没有可用验证方式，无法清空。"),
                    14, DANGER, false), lpM(-1, -2, 0, 14, 0, 0));
        wipeCancelButton(card);
    }
    /** 第三步二次确认：点确认才真删。 */
    void wipeDataConfirm() {
        LinearLayout card = wipeSheet(t("确认清空？"),
                t("全部数据将被删除并初始化，不可恢复。"));
        TextView ok = pillButton(t("确认清空"), DANGER, WHITE);
        ok.setOnClickListener(v -> { dismissConfirm(); wipeAllData(); });
        card.addView(ok, lpM(-1, dp(52), 0, 18, 0, 0));
        wipeCancelButton(card);
    }
    /** 初始化：整库/设置/隐藏凭证/头像/资料/指纹密钥全删，
     *  回到首次设置主密码状态（外观落全新安装动态默认）。 */
    void wipeAllData() {
        if (syncPage != null) syncPage.cancelForExit();
        Session.lock();
        if (Build.VERSION.SDK_INT >= 28) Bio.deleteKey();
        for (String name : new String[]{"appearance", "unlock",
                "profile", "language", "sync"})
            deleteSharedPreferences(name);
        File[] files = getFilesDir().listFiles();
        if (files != null) for (File f : files) deleteContents(f);
        for (File d : cacheDirs()) {
            File[] kids = d == null ? null : d.listFiles();
            if (kids != null) for (File k : kids) deleteContents(k);
        }
        entryAvatarCache.clear();
        entryAvatarStamps.clear();
        avatarCache = null;
        avatarCacheStamp = -1;
        java.util.Arrays.fill(pageCache, null);
        lockDraftPw = null; lockDraftPw2 = null;
        settingsScrollY = 0;
        L10n.clearCache();
        seedFreshAppearanceDefaults();
        syncFollowIcon(false);
        ensureIconComponent();
        applyTheme();
        applyHideAccountsPrivacy();
        root.setBackgroundColor(BG);
        toast(t("已清空，请重新设置主密码"));
        showLock();
    }

    // ---------- 权限子页面（真实状态 + 权限声明） ----------
    void openAppSettings() {
        try {
            startActivity(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) { toast(t("打不开系统设置")); }
    }
    View permissionRow(String title, String status, String purpose,
            Runnable action) {
        LinearLayout card = row();
        card.setBackground(round(CARD2, 20));
        card.setPadding(dp(18), dp(14), dp(16), dp(14));
        card.setMinimumHeight(dp(68));
        LinearLayout texts = col();
        texts.addView(tv(title, 16, INK, true));
        texts.addView(tv(purpose, 13, SUB, false), lpM(-2, -2, 0, 2, 0, 0));
        card.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        TextView st = tv(status, 13, ACCENT, true);
        st.setBackground(round(ACCENT_SOFT, 14));
        st.setPadding(dp(10), dp(5), dp(10), dp(5));
        card.addView(st, lpM(-2, -2, 10, 0, 0, 0));
        if (action != null) card.setOnClickListener(v -> action.run());
        return card;
    }
    void permissionsPage() {
        permissionsPageOpen = true;
        overlayBackAction = () -> {
            permissionsPageOpen = false;
            showMain();
        };
        LinearLayout c = col();
        c.addView(overlayHeader(t("权限")));
        boolean camera = checkSelfPermission(
                android.Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        c.addView(permissionRow(t("相机"),
                camera ? t("已授权") : t("未授权"),
                t("扫码添加验证器、卡片与离线同步配对，不存照片"),
                camera ? this::openAppSettings
                        : () -> requestPermissions(new String[]{
                                android.Manifest.permission.CAMERA}, 41)),
                lpM(-1, -2, 0, 0, 0, 10));
        String bioReason = bioUnavailableReason();
        c.addView(permissionRow(t("指纹 / 生物识别"),
                bioEnabled() ? t("已开启")
                        : bioReason.isEmpty() ? t("可用，未开启")
                        : t("不可用"),
                bioReason.isEmpty()
                        ? t("指纹解锁，开启时才使用")
                        : bioReason,
                () -> { permissionsPageOpen = false; unlockMethodPage(); }),
                lpM(-1, -2, 0, 0, 0, 10));
        c.addView(permissionRow(t("自动填充服务"), autofillStatus(),
                t("在其他应用里填充账号密码，需手动设为首选"),
                this::openAutofillSettings),
                lpM(-1, -2, 0, 0, 0, 10));
        c.addView(permissionRow(t("局域网 / 网络"), t("已授权"),
                t("离线同步只连私网；通行密钥校验与检查更新只读公开信息"),
                this::openAppSettings),
                lpM(-1, -2, 0, 0, 0, 10));
        boolean notify = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(
                        "android.permission.POST_NOTIFICATIONS")
                        == PackageManager.PERMISSION_GRANTED;
        c.addView(permissionRow(t("更新通知"),
                notify ? t("已授权") : t("未授权"),
                t("有新版本时自动推送提醒，不发其他通知"),
                notify ? this::openAppSettings
                        : () -> requestPermissions(new String[]{
                                "android.permission.POST_NOTIFICATIONS"}, 42)),
                lpM(-1, -2, 0, 0, 0, 10));
        boolean canInstall = UpdateDownloader.canInstall(this);
        c.addView(permissionRow(t("安装应用"),
                canInstall ? t("已允许") : t("未允许"),
                t("更新下载好后拉起系统安装界面，安装前由你确认"),
                canInstall ? this::openAppSettings
                        : () -> {
                            try {
                                startActivity(UpdateDownloader
                                        .installSettingsIntent(this));
                            } catch (Exception e) {
                                toast(t("打不开系统设置"));
                            }
                        }),
                lpM(-1, -2, 0, 0, 0, 10));
        c.addView(permissionRow(t("相册与文件"), t("无需授权"),
                t("未声明相册/存储权限，经系统选择器只读你选中的内容"),
                () -> toast(t("无需授权"))),
                lpM(-1, -2, 0, 0, 0, 10));
        c.addView(tv(t("权限声明"), 17, INK, true),
                lpM(-2, -2, 4, 16, 0, 6));
        c.addView(tv(t("以下为安装包实际声明，与上方状态一一对应，不多声明、不藏声明："),
                13, SUB, false), lpM(-2, -2, 4, 0, 4, 10));
        String[][] declared = {
            {"CAMERA", t("相机扫码，运行时申请")},
            {"USE_BIOMETRIC", t("指纹 / 生物识别解锁")},
            {"USE_FINGERPRINT", t("旧系统指纹解锁（Android 9 及以下）")},
            {"INTERNET", t("离线同步、通行密钥校验与检查更新，普通权限")},
            {"POST_NOTIFICATIONS", t("有新版本时自动推送提醒")},
            {"RECEIVE_BOOT_COMPLETED", t("重启后保留每日更新检查")},
            {"REQUEST_INSTALL_PACKAGES",
                    t("更新下载好后拉起系统安装界面")},
            {"BIND_AUTOFILL_SERVICE",
                    t("自动填充服务绑定，由系统授予")},
            {"BIND_CREDENTIAL_PROVIDER_SERVICE",
                    t("通行密钥提供方绑定，由系统授予")},
        };
        for (String[] d : declared)
            c.addView(permissionRow(d[0], t("已声明"), d[1],
                    this::openAppSettings), lpM(-1, -2, 0, 0, 0, 10));
        c.addView(tv(t("未声明：相册、存储、定位、通讯录等均未声明，无需授权。硬件特性（指纹、相机、闪光灯）声明为非必需，没有也能装。"),
                13, SUB, false), lpM(-2, -2, 4, 6, 4, 0));
        overlay(c);
    }
    @Override public void onRequestPermissionsResult(int req,
            String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if ((req == 41 || req == 42) && permissionsPageOpen)
            permissionsPage();
    }

    java.util.List<SettingEntry> settingsEntries() {
        java.util.List<SettingEntry> list = new ArrayList<>();
        // 一级分类标签按加密与否（Jamie 定）：「加密」一类、
        // 「不加密」一类，不混。导入拆两入口各归其类；明文
        // CSV/JSON 固定归「不加密」且产物恒明文，加密 JSON
        // （已加密 · .keyo）与恢复包归「加密」，标签与产物一致。
        // 离线同步/恢复已删除按性质归位，不硬塞进加密类。
        // —— 加密 ——
        list.add(new SettingEntry(t("加密"), R.drawable.ic_package,
                t("导出恢复包"), t("清空后恢复"),
                "导出恢复包 恢复包 加密 备份 keyo zip package key 清空 恢复 换机 数据 export recovery package encrypted backup restore wipe",
                false, false, () -> exportPasswordPage("package")));
        list.add(new SettingEntry(t("加密"), R.drawable.ic_import_encrypted,
                t("导入加密备份"), t("恢复包 · .keyo"),
                "导入加密备份 导入 加密 加密备份 恢复包 keyo zip package key 清空 恢复 换机 数据 import encrypted backup recovery package",
                false, false, () -> pickFile(true)));
        // 导出加密进子页面一页管完：开关默认关、手动决定，隐藏
        // 凭证也在子页管；导入自动解密与开关无关，不用先开启
        list.add(new SettingEntry(t("加密"), R.drawable.ic_encrypt,
                t("导出加密"), exportEncryptSummary(),
                "导出加密 加密 加密导出 加密备份 隐藏凭证 一证永证 自动解密 keyo export encrypt encrypted backup hidden credential auto decrypt",
                false, false, this::exportEncryptPage));
        if (exportEncryptOn()) {
            list.add(new SettingEntry(t("加密"), R.drawable.ic_export_json,
                    t("导出 JSON"),
                    exportRecordState() == ExportRecord.OK
                            ? t("已加密 · .keyo")
                            : t("已加密 · .keyo") + " · " + t("未设凭证"),
                    "导出 json bitwarden monica 加密 加密备份 keyo 数据 export encrypted json",
                    false, false, () -> exportFile("json")));
        }
        // —— 不加密 ——
        list.add(new SettingEntry(t("不加密"), R.drawable.ic_import, t("导入明文"),
                t("CSV · JSON"),
                "导入明文 导入 明文 不加密 文件 csv bitwarden json 数据 import plain unencrypted file data",
                false, false, () -> pickFile(false)));
        list.add(new SettingEntry(t("不加密"), R.drawable.ic_export_csv,
                t("导出 CSV"), t("明文 · 不带头像"),
                "导出 csv 明文 不加密 数据 export plain unencrypted",
                false, false, () -> exportPlainFile("csv")));
        list.add(new SettingEntry(t("不加密"), R.drawable.ic_export_json,
                t("导出 JSON"), t("明文 · 含头像"),
                "导出 json bitwarden monica 明文 不加密 数据 export plain unencrypted",
                false, false, () -> exportPlainFile("json")));
        // —— 同步：本地直连传输，按性质单列 ——
        list.add(new SettingEntry(t("同步"), R.drawable.ic_sync, t("离线同步"),
                t("同一 Wi-Fi · 不经服务器"),
                "离线同步 同步 sync 局域网 wifi 配对 两台手机 offline sync lan pairing",
                false, false,
                () -> { syncPage = new SyncPage(this); syncPage.show(); }));
        // —— 数据管理：预设/找回/清空归一处，清空在组内最后 ——
        list.add(new SettingEntry(t("数据管理"), R.drawable.ic_gear,
                t("设置预设"), t("一键导入应用"),
                "设置预设 预设 导入预设 导出预设 参数 一键应用 换机 数据管理 settings preset import export apply parameters data management",
                false, false, this::settingsPresetPage));
        list.add(new SettingEntry(t("数据管理"), R.drawable.ic_restore,
                t("恢复已删除"), deletedCountSummary(),
                "恢复已删除 数据管理 恢复 删除 找回 数据 restore deleted recover trash data management",
                false, false, this::restoreDeleted));
        list.add(new SettingEntry(t("数据管理"), R.drawable.ic_restore,
                t("合并重复条目"), duplicateSummary(),
                "合并重复条目 重复 去重 合并 账号 验证器 卡包 通行密钥 数据管理 duplicate dedupe merge data management",
                false, false, this::mergeDuplicatesConfirm));
        list.add(new SettingEntry(t("数据管理"), R.drawable.ic_trash,
                t("清空数据"), t("删除全部并初始化"),
                "清空数据 数据管理 清空 初始化 重置 删除全部 wipe reset clear data factory management",
                false, false, this::wipeDataWarn));
        // —— 安全 ——
        list.add(new SettingEntry(t("安全"), R.drawable.ic_keyo_mark, t("解锁方式"),
                unlockMethodLabel(), "解锁 指纹 主密码 登录 安全 unlock fingerprint master password security", false, false,
                this::unlockMethodPage));
        list.add(new SettingEntry(t("安全"), R.drawable.ic_key, t("修改主密码"),
                t("整库重新加密"), "主密码 修改 密码 安全 master password change", false, false,
                this::changeMasterPage));
        // 隐私隐藏账号明确入口：设置→安全，同一份状态，
        // 与外观开关、密码页头部快捷眼双向联动
        list.add(new SettingEntry(t("安全"), R.drawable.ic_eye_off, t("隐藏账号"),
                hideAccountsSummary(),
                "隐藏账号 隐藏邮箱 隐私 邮箱 账号 隐藏 截图 hide account hide accounts privacy email screenshot",
                false, false, this::appearancePage));
        list.add(new SettingEntry(t("安全"), R.drawable.ic_key,
                t("通行密钥"), passkeySummary(),
                "通行密钥 passkey fido2 webauthn 凭据 提供方 系统 安全 credential provider",
                false, false, this::openPasskeySettings));
        list.add(new SettingEntry(t("安全"), R.drawable.ic_lock, t("立即锁定"),
                t("回到解锁页"), "锁定 立即锁定 安全 lock now", true, false,
                () -> { settingsScrollY = 0; Session.lock(); showLock(); }));
        // —— 外观 ——
        list.add(new SettingEntry(t("外观"), R.drawable.ic_palette, t("外观"),
                t("主题 · 颜色 · 菜单栏"),
                "外观 主题 颜色 动态色彩 调色盘 菜单栏 悬浮栏 底部栏 文字撑开 显示文字 通行密钥 菜单 隐藏 appearance theme color dynamic palette menu bar label passkey hide",
                false, false, this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_eye, t("卡片显示"),
                cardDisplaySummary(false),
                "卡片显示 正常显示 隐藏账号时 隐藏时 用户名 账号 手机号 电话 网址 url 邮箱 主页 密码卡 显示 card display normal hidden hide name username account phone telephone website url email",
                false, false, this::cardDisplayPage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_language, t("语言"),
                languageLabel(), "语言 language english 日本語 한국어 跟随系统 follow system",
                false, false, this::languagePage));
        // —— 系统 ——
        list.add(new SettingEntry(t("系统"), R.drawable.ic_autofill, t("系统自动填充"),
                autofillStatus(), "自动填充 填充 系统 autofill fill", false, false,
                this::openAutofillSettings));
        list.add(new SettingEntry(t("系统"), R.drawable.ic_permission,
                t("权限"), t("相机 · 指纹 · 自动填充"),
                "权限 授权 相机 指纹 生物识别 自动填充 局域网 网络 相册 文件 permission permissions camera biometric autofill",
                false, false, this::permissionsPage));
        // —— 关于 ——
        list.add(new SettingEntry(t("关于"), R.drawable.ic_info, t("关于 Keyo"),
                t("作者 Su Wanqing · 版本 1.76"), "关于 版本 作者 Su Wanqing 检查更新 更新 about version update", false, false,
                this::aboutPage));
        list.add(new SettingEntry(t("关于"), R.drawable.ic_sync,
                t("自动下载更新"),
                UpdateDownloader.autoDownloadOn(this)
                        ? t("已开启 · 下载好通知安装")
                        : t("已关闭 · 只提醒不下载"),
                "自动下载 更新 自动更新 下载 安装 通知 auto download update install",
                false, false, this::updateSettingsPage));
        list.add(new SettingEntry(t("关于"), R.drawable.ic_globe, t("官网"),
                "guguli685-creator.github.io/Keyo",
                "官网 网站 主页 下载 介绍 official website homepage site download", false, false,
                () -> openUpdateUrl(
                        "https://guguli685-creator.github.io/Keyo/")));
        list.add(new SettingEntry(t("关于"), R.drawable.ic_link, t("项目地址"),
                "github.com/guguli685-creator/Keyo",
                "项目地址 GitHub 开源 仓库 源码 project github repository source", false, false,
                () -> openUpdateUrl(
                        "https://github.com/guguli685-creator/Keyo")));
        // 子页选项词：只在搜索时出现，组名即所在位置，点结果直达子页
        list.add(new SettingEntry(t("外观"), R.drawable.ic_dynamic, t("动态色彩"),
                t("跟随壁纸颜色"), "动态色彩 壁纸 颜色 主题 外观 appearance dynamic wallpaper", false, true,
                this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_color_wheel, t("主题颜色"),
                t("调色盘自选"), "主题颜色 调色盘 颜色 自定义 外观 appearance palette", false, true,
                this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_app_icon, t("图标"),
                t("桌面图标颜色"), "图标 桌面图标 颜色 跟随动态色彩 icon launcher color appearance", false, true,
                this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_menu_bar, t("菜单栏"),
                t("悬浮栏 · 底部栏"), "菜单栏 悬浮栏 底部栏 导航 外观 menu bar appearance", false, true,
                this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_expand, t("文字撑开"),
                t("悬浮栏文字"), "文字撑开 悬浮栏 文字 外观 expand label appearance", false, true,
                this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_labels, t("显示文字"),
                t("菜单栏文字"), "显示文字 文字 图标 菜单栏 外观 show labels appearance", false, true,
                this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_key,
                t("菜单栏显示"), t("密码 · 验证 · 通行密钥 · 卡包 · 生成 · 设置"),
                "菜单栏显示 密码 验证 通行密钥 卡包 生成 设置 菜单 隐藏 菜单栏 外观 nav menu hide show appearance",
                false, true, this::appearancePage));
        list.add(new SettingEntry(t("安全"), R.drawable.ic_fingerprint, t("指纹解锁"),
                t("生物识别"), "指纹 解锁 生物识别 安全 fingerprint unlock security", false, true,
                this::unlockMethodPage));
        list.add(new SettingEntry(t("安全"), R.drawable.ic_password, t("主密码登录"),
                t("密码解锁"), "主密码 登录 解锁 安全 master password security", false, true,
                this::unlockMethodPage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_dark, t("深色模式"),
                t("浅色 · 深色 · 跟随系统"), "深色模式 暗色 浅色 跟随系统 dark mode light appearance",
                false, true, this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_spark, t("动画效果"),
                t("弹簧与勾选动画"), "动画效果 弹簧 动画 animation spring lottie appearance",
                false, true, this::appearancePage));
        list.add(new SettingEntry(t("外观"), R.drawable.ic_font, t("跟随系统字体"),
                t("系统字体大小"), "字体 跟随系统字体 font system font appearance",
                false, true, this::appearancePage));
        list.add(new SettingEntry(t("加密"), R.drawable.ic_credential, t("隐藏凭证"),
                t("一证永证 · 自动解密"),
                "隐藏凭证 加密 一证永证 自动解密 导出加密 导出密码 hidden credential auto decrypt export sync encryption",
                false, true, this::exportEncryptPage));
        list.add(new SettingEntry(t("密码"), R.drawable.ic_folder, t("分类文件夹"),
                t("密码分类"), "分类文件夹 文件夹 分类 归类 category folder folders",
                false, true, () -> { tab = 0; showMain(); }));
        list.add(new SettingEntry(t("个人资料"), R.drawable.ic_profile, t("个人资料"),
                t("头像 · 名称"), "个人资料 头像 名称 编辑资料 profile avatar name", false, true,
                this::editProfilePage));
        return list;
    }
    boolean settingMatches(SettingEntry e, String q) {
        if (q.isEmpty()) return !e.searchOnly;
        String hay = (e.group + " " + e.title + " " + e.sub + " " + e.keywords)
                .toLowerCase();
        for (String token : q.toLowerCase().trim().split("\\s+"))
            if (!token.isEmpty() && !hay.contains(token)) return false;
        return true;
    }
    /** 设置分组：组标题小字 + 组内一张卡紧凑行、发丝线分隔，
     *  按用途分类一眼定位，不再每功能一张大卡平铺。搜索结果同版式，
     *  组标题即所在位置。 */
    void renderSettingsGroups(LinearLayout container) {
        settingsGroupsContainer = container;
        container.removeAllViews();
        String q = settingsQuery.trim();
        java.util.Map<String, java.util.List<SettingEntry>> clusters =
                new java.util.LinkedHashMap<>();
        for (SettingEntry e : settingsEntries())
            if (settingMatches(e, q))
                clusters.computeIfAbsent(e.group, k -> new ArrayList<>()).add(e);
        if (clusters.isEmpty()) {
            TextView none = tv(t("没搜到"), 15, SUB, false);
            none.setGravity(Gravity.CENTER);
            container.addView(none, lpM(-1, -2, 0, 36, 0, 0));
            return;
        }
        boolean first = true;
        for (java.util.Map.Entry<String, java.util.List<SettingEntry>> en
                : clusters.entrySet()) {
            TextView head = tv(en.getKey(), 13, SUB, true);
            head.setSingleLine(true);
            container.addView(head, lpM(-2, -2, 6, first ? 2 : 22, 0, 8));
            first = false;
            LinearLayout card = col();
            card.setBackground(round(CARD2, 24));
            card.setClipToOutline(true);
            java.util.List<SettingEntry> cluster = en.getValue();
            for (int i = 0; i < cluster.size(); i++) {
                SettingEntry e = cluster.get(i);
                if (i > 0) {
                    View line = new View(this);
                    line.setBackgroundColor((OUTLINE & 0x00FFFFFF) | 0x33000000);
                    card.addView(line, lpM(-1, Math.max(1, dp(0.6f)), 58, 0, 0, 0));
                }
                card.addView(settingRow(e.icon, e.title, e.sub, e.danger,
                        v -> e.action.run()), lp(-1, -2));
            }
            container.addView(card, lp(-1, -2));
        }
    }
    View settingsPage() {
        LinearLayout c = col();
        c.addView(header(t("设置"), null));
        // 搜索框在头像上方：标题 → 搜索 → 个人资料卡 → 功能卡簇
        // 与密码页搜索同一胶囊样式，实时出结果
        LinearLayout search = row();
        search.setBackground(round(CARD2, 28));
        search.setPadding(dp(16), 0, dp(8), 0);
        search.addView(icon(R.drawable.ic_search, SUB, 22));
        EditText q = new EditText(this);
        q.setIncludeFontPadding(true);
        q.setHint(t("搜索设置"));
        q.setText(settingsQuery);
        fontSize(q, 16); q.setTextColor(INK); q.setHintTextColor(SUB);
        q.setBackground(null); q.setSingleLine(true);
        q.setPadding(dp(10), 0, 0, 0);
        q.setGravity(Gravity.CENTER_VERTICAL);
        search.addView(q, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView clear = tv("×", 22, SUB, false);
        clear.setGravity(Gravity.CENTER);
        clear.setContentDescription(t("清除搜索"));
        clear.setVisibility(settingsQuery.isEmpty() ? View.GONE : View.VISIBLE);
        search.addView(clear, lp(dp(44), dp(52)));
        c.addView(search, lpM(-1, dp(52), 0, 0, 0, 14));
        c.addView(profileCard(), lpM(-1, -2, 0, 0, 0, 20));
        LinearLayout groups = col();
        c.addView(groups, lp(-1, -2));
        renderSettingsGroups(groups);
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
            public void onTextChanged(CharSequence s, int a, int b, int n) { }
            public void afterTextChanged(Editable s) {
                settingsQuery = s.toString();
                clear.setVisibility(settingsQuery.isEmpty() ? View.GONE : View.VISIBLE);
                if (settingsSearchRefresh != null)
                    handler.removeCallbacks(settingsSearchRefresh);
                settingsSearchRefresh = () -> renderSettingsGroups(groups);
                handler.postDelayed(settingsSearchRefresh, 120);
            }
        });
        clear.setOnClickListener(v -> q.setText(""));
        ScrollView sv = scrollPage(c);
        settingsScroll = sv;
        if (settingsScrollY > 0) {
            final int y = settingsScrollY;
            sv.post(() -> sv.scrollTo(0, y));
        }
        return sv;
    }

    /** 设置行：组卡内紧凑行，裸线条图标 + 标题/副标题各一行
     *  （长语言自动缩字不换行不截断）+ 右箭头；零阴影。 */
    View settingRow(int iconRes, String title, String sub, boolean danger,
            View.OnClickListener click) {
        LinearLayout r = row();
        r.setPadding(dp(18), dp(12), dp(12), dp(12));
        r.setMinimumHeight(dp(64));
        r.setContentDescription(title);
        // 设置行图标全统一读有效图标色（猫耳标志行与桌面同色）
        r.addView(icon(iconRes, danger ? DANGER : effectiveIconColor(), 24));
        LinearLayout texts = col();
        TextView titleView = tv(title, 17, INK, true);
        fitOneLine(titleView, 17, 13);
        texts.addView(titleView);
        if (!sub.isEmpty()) {
            TextView subView = tv(sub, 13, SUB, false);
            fitOneLine(subView, 13, 10);
            texts.addView(subView, lpM(-2, -2, 0, 2, 0, 0));
        }
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams()).setMargins(dp(16), 0, dp(8), 0);
        r.addView(icon(R.drawable.ic_chevron, OUTLINE, 20));
        r.setOnClickListener(v -> {
            // 进子页/文件选择器前记下滚动位置，返回时恢复原处
            if (settingsScroll != null) settingsScrollY = settingsScroll.getScrollY();
            click.onClick(v);
        });
        return r;
    }


    // ---------- 设置预设：所有功能开关记住，一键导入直接应用 ----------
    /** 生成器长度/选项落盘记住，预设也带这一组。 */
    void loadGenPrefs() {
        SharedPreferences p = appearancePrefs();
        genLen = Math.max(8, Math.min(64, p.getInt("gen_len", 16)));
        genUpper = p.getBoolean("gen_upper", true);
        genDigit = p.getBoolean("gen_digit", true);
        genSymbol = p.getBoolean("gen_symbol", true);
    }
    void saveGenPrefs() {
        appearancePrefs().edit().putInt("gen_len", genLen)
                .putBoolean("gen_upper", genUpper)
                .putBoolean("gen_digit", genDigit)
                .putBoolean("gen_symbol", genSymbol).apply();
    }

    /** 清点当前全部设置（有效值物化，默认值也记下，导入即恢复原样）。
     *  秘密本身不进预设：主密码/指纹密钥/隐藏凭证/条目数据一律不带，
     *  解锁方式只记开关状态。 */
    java.util.Map<String, Object> collectSettingsPreset() {
        SharedPreferences p = appearancePrefs();
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("dynamic_color", p.getBoolean("dynamic_color", false));
        m.put("seed_color", p.getInt("seed_color", DEFAULT_SEED));
        m.put("dark_mode", p.getString("dark_mode", "system"));
        m.put("lang", L10n.choice(this));
        m.put("follow_system_font", p.getBoolean("follow_system_font", true));
        m.put("anim_effects", p.getBoolean("anim_effects", true));
        m.put("nav_style", navStyle());
        m.put("nav_show_text", navShowText());
        m.put("nav_expand", navExpand());
        for (int i = 0; i < 6; i++)
            m.put(NAV_SHOW_KEYS[i], navTabVisible(i));
        m.put("icon_mode", iconMode());
        m.put("icon_index", iconIndex());
        for (int f = 0; f < 4; f++) {
            m.put(CARD_SHOW_KEYS[f], cardShowField(false, f));
            m.put(HIDE_CARD_SHOW_KEYS[f], cardShowField(true, f));
        }
        m.put("hide_accounts", hideAccounts());
        m.put("export_encrypt", exportEncryptOn());
        m.put("auto_download_update",
                UpdateDownloader.autoDownloadOn(this));
        m.put("pw_login", pwLoginEnabled());
        m.put("bio_enabled", bioEnabled());
        m.put("gen_len", genLen);
        m.put("gen_upper", genUpper);
        m.put("gen_digit", genDigit);
        m.put("gen_symbol", genSymbol);
        m.put("profile_name", profilePrefs().getString("name", ""));
        return m;
    }

    String presetLabel(String key) {
        switch (key) {
            case "dynamic_color": return t("动态色彩");
            case "seed_color": return t("主题颜色");
            case "dark_mode": return t("深色模式");
            case "lang": return t("语言");
            case "follow_system_font": return t("跟随系统字体");
            case "anim_effects": return t("动画效果");
            case "nav_style": return t("菜单栏");
            case "nav_show_text": return t("显示文字");
            case "nav_expand": return t("文字撑开");
            case "nav_show_password": return t("菜单栏显示") + " · " + t("密码");
            case "nav_show_totp": return t("菜单栏显示") + " · " + t("验证");
            case "nav_show_passkey": return t("菜单栏显示") + " · " + t("通行密钥");
            case "nav_show_card": return t("菜单栏显示") + " · " + t("卡包");
            case "nav_show_generator": return t("菜单栏显示") + " · " + t("生成");
            case "nav_show_settings": return t("菜单栏显示") + " · " + t("设置");
            case "icon_mode": return t("图标模式");
            case "icon_index": return t("图标颜色");
            case "card_show_title": return t("卡片显示") + " · " + t("用户名");
            case "card_show_user": return t("卡片显示") + " · " + t("账号");
            case "card_show_phone": return t("卡片显示") + " · " + t("手机号");
            case "card_show_url": return t("卡片显示") + " · " + t("网址");
            case "hide_card_show_title": return t("隐藏账号时") + " · " + t("用户名");
            case "hide_card_show_user": return t("隐藏账号时") + " · " + t("账号");
            case "hide_card_show_phone": return t("隐藏账号时") + " · " + t("手机号");
            case "hide_card_show_url": return t("隐藏账号时") + " · " + t("网址");
            case "hide_accounts": return t("隐藏账号");
            case "export_encrypt": return t("导出加密");
            case "auto_download_update": return t("自动下载更新");
            case "pw_login": return t("主密码登录");
            case "bio_enabled": return t("指纹解锁");
            case "gen_len": return t("生成长度");
            case "gen_upper": return t("生成大写");
            case "gen_digit": return t("生成数字");
            case "gen_symbol": return t("生成符号");
            case "profile_name": return t("个人资料名称");
            default: return key;
        }
    }

    String presetValueText(String key, Object v) {
        if (v instanceof Boolean) return (Boolean) v ? t("开") : t("关");
        String s = String.valueOf(v);
        switch (key) {
            case "dark_mode":
                return "light".equals(s) ? t("浅色")
                        : "dark".equals(s) ? t("深色") : t("跟随系统");
            case "lang":
                return "system".equals(s) ? t("跟随系统")
                        : languageNativeName(s);
            case "nav_style":
                return "1".equals(s) ? t("底部栏") : t("悬浮栏");
            case "icon_mode":
                return "dynamic".equals(s) ? t("跟随动态色彩")
                        : "custom".equals(s) ? t("跟随自选颜色")
                        : t("手动选色");
            case "icon_index":
                return t("色档") + " " + (Integer.parseInt(s) + 1);
            case "seed_color":
                return String.format("#%06X", (Integer) v & 0xFFFFFF);
            case "profile_name":
                return s.isEmpty() ? t("默认") : s;
            default: return s;
        }
    }

    void settingsPresetPage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("设置预设")));
        TextView note = tv(t("把所有设置记成一个文件，换机或重装后一键导入直接应用。不含主密码、指纹和条目数据。"),
                14, SUB, false);
        note.setLineSpacing(dp(4), 1f);
        c.addView(note, lpM(-1, -2, 4, 4, 4, 18));
        TextView exportBtn = pillButton(t("导出当前设置预设"), ACCENT, WHITE);
        exportBtn.setOnClickListener(v -> exportSettingsPreset());
        c.addView(exportBtn, lpM(-1, dp(54), 0, 0, 0, 12));
        TextView importBtn = pillButton(t("导入预设一键应用"), CARD2, ACCENT);
        importBtn.setOnClickListener(v -> pickSettingsPreset());
        c.addView(importBtn, lpM(-1, dp(54), 0, 0, 0, 18));
        TextView cover = tv(t("包含：外观与颜色、深色、语言、字体、菜单栏、图标、动画、卡片显示、隐藏账号、导出加密、解锁方式开关、生成器选项、资料名称。"),
                13, SUB, false);
        cover.setLineSpacing(dp(4), 1f);
        c.addView(cover, lpM(-1, -2, 4, 0, 4, 0));
        overlay(c);
    }

    void exportSettingsPreset() {
        try {
            String json = SettingsPreset.build(collectSettingsPreset());
            pendingExportCount = 0;
            pendingExportAvatarCount = 0;
            pendingExportData = json.getBytes(StandardCharsets.UTF_8);
            if (!stagePendingExport(pendingExportData)) {
                toast(t("导出失败：暂存文件写不进去")); return;
            }
        } catch (Exception e) {
            toast(t("导出失败：") + exportErrorText(e)); return;
        }
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("application/json");
        it.putExtra(Intent.EXTRA_TITLE, "keyo-settings-preset.json");
        try {
            startActivityForResult(it, REQ_EXPORT);
        } catch (Exception e) {
            clearStagedExport();
            toast(t("导出失败：打不开保存位置选择器"));
        }
    }

    void pickSettingsPreset() {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        // 不限 MIME：选错类（加密备份/明文）要能选进来，
        // 落地按内容验并指路正确入口，与数据导入同一口径
        it.setType("*/*");
        try {
            startActivityForResult(it, REQ_PRESET_IMPORT);
        } catch (Exception e) { toast("打不开文件选择器"); }
    }

    /** 导入预设：读文件解析后先预览变化清单，一键应用或取消。
     *  选错类按内容指路：加密备份/恢复包→「导入加密备份」，
     *  明文 CSV/JSON→「导入明文」，其余才报不是预设文件。 */
    void handleSettingsPresetUri(Uri uri) {
        new Thread(() -> {
            SettingsPreset.Result result = null;
            String error = null;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("no input stream");
                java.io.ByteArrayOutputStream bos =
                        new java.io.ByteArrayOutputStream();
                byte[] b = new byte[16384];
                int n;
                boolean tooLarge = false;
                while ((n = in.read(b)) > 0) {
                    if (bos.size() == 0) {
                        // 首块先验 magic：.keyo/恢复包 zip 再大
                        // 也只读文件头就指路，不整包读入
                        byte[] head = java.util.Arrays.copyOf(b, n);
                        if (ImportPackage.isZip(head)
                                || ExportCrypto.isEncrypted(head)) {
                            error = t("这是加密备份，请从「导入加密备份」导入");
                            break;
                        }
                    }
                    bos.write(b, 0, n);
                    if (bos.size() > SettingsPreset.MAX_BYTES) {
                        tooLarge = true;
                        break;
                    }
                }
                if (error == null) {
                    String text = new String(bos.toByteArray(),
                            StandardCharsets.UTF_8);
                    if (tooLarge) {
                        // 超限只剩文件头可判：明文大文件指路
                        // 明文入口，其余仍报预设过大
                        error = ExportPayload.isPlainDataText(text)
                                ? t("这是明文，请从「导入明文」导入")
                                : t("预设文件过大");
                    } else {
                        try {
                            result = SettingsPreset.parse(text);
                        } catch (SettingsPreset.PresetException e) {
                            error = ExportPayload.isPlainDataText(text)
                                    ? t("这是明文，请从「导入明文」导入")
                                    : t("这不是设置预设文件");
                        }
                    }
                }
            } catch (Exception e) {
                error = t("导入失败：") + exportErrorText(e);
            }
            final SettingsPreset.Result ready = result;
            final String err = error;
            handler.post(() -> {
                if (err != null) { toast(err); return; }
                presetPreviewPage(ready);
            });
        }).start();
    }

    void presetPreviewPage(SettingsPreset.Result r) {
        overlayBackAction = this::settingsPresetPage;
        java.util.Map<String, Object> current = collectSettingsPreset();
        LinearLayout c = col();
        c.addView(overlayHeader(t("应用设置预设")));
        int changes = 0, same = 0;
        LinearLayout card = col();
        card.setBackground(round(CARD2, 24));
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        for (SettingsPreset.Spec s : SettingsPreset.SPECS) {
            if (!r.values.containsKey(s.key)) continue;
            Object now = current.get(s.key);
            Object next = r.values.get(s.key);
            if (java.util.Objects.equals(now, next)) { same++; continue; }
            changes++;
            TextView row = tv(presetLabel(s.key) + "："
                    + presetValueText(s.key, now) + " → "
                    + presetValueText(s.key, next), 15, INK, false);
            row.setPadding(0, dp(5), 0, dp(5));
            card.addView(row);
        }
        if (changes == 0)
            card.addView(tv(t("与当前设置相同，无需应用"), 15, SUB, false));
        c.addView(card, lpM(-1, -2, 0, 4, 0, 14));
        StringBuilder notes = new StringBuilder();
        if (same > 0) notes.append(t("相同项")).append(" ").append(same).append(" · ");
        if (!r.rejected.isEmpty())
            notes.append(t("非法值已拒绝")).append(" ")
                    .append(String.join("、", r.rejected)).append(" · ");
        if (!r.unknown.isEmpty())
            notes.append(t("未知参数已忽略")).append(" ")
                    .append(r.unknown.size()).append(" · ");
        if (!r.stripped.isEmpty())
            notes.append(t("敏感字段已剥离")).append(" ")
                    .append(r.stripped.size()).append(" · ");
        if (Boolean.TRUE.equals(r.values.get("bio_enabled")) && !bioEnabled())
            notes.append(t("指纹需验证开启，应用后去解锁方式开启")).append(" · ");
        if (notes.length() > 0) {
            TextView note = tv(notes.toString().replaceAll(" · $", ""),
                    13, SUB, false);
            note.setLineSpacing(dp(4), 1f);
            c.addView(note, lpM(-1, -2, 4, 0, 4, 16));
        }
        TextView apply = pillButton(t("一键应用"), ACCENT, WHITE);
        apply.setOnClickListener(v -> applySettingsPreset(r));
        c.addView(apply, lpM(-1, dp(54), 0, 0, 0, 12));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> settingsPresetPage());
        c.addView(cancel, lpM(-1, dp(54), 0, 0, 0, 0));
        overlay(c);
    }

    /** 一键应用：全部落盘后整 app 立即刷新（主题/图标/语言/深色/
     *  菜单栏）。解锁方式只动开关：指纹开启需验证不在此假装开启，
     *  关主密码前必须已有指纹，与解锁方式页同规矩。 */
    void applySettingsPreset(SettingsPreset.Result r) {
        java.util.Map<String, Object> v = r.values;
        SharedPreferences.Editor e = appearancePrefs().edit();
        for (java.util.Map.Entry<String, Object> en : v.entrySet()) {
            String k = en.getKey();
            if (k.equals("lang") || k.equals("pw_login")
                    || k.equals("bio_enabled") || k.equals("profile_name"))
                continue;
            Object val = en.getValue();
            if (val instanceof Boolean) e.putBoolean(k, (Boolean) val);
            else if (val instanceof Integer) e.putInt(k, (Integer) val);
            else if (val instanceof String) e.putString(k, (String) val);
        }
        e.putBoolean("nav_show_settings", true);
        e.apply();
        if (v.containsKey("gen_len")) genLen = (Integer) v.get("gen_len");
        if (v.containsKey("gen_upper")) genUpper = (Boolean) v.get("gen_upper");
        if (v.containsKey("gen_digit")) genDigit = (Boolean) v.get("gen_digit");
        if (v.containsKey("gen_symbol")) genSymbol = (Boolean) v.get("gen_symbol");
        saveGenPrefs();
        if (v.containsKey("lang")) L10n.setChoice(this, (String) v.get("lang"));
        if (v.containsKey("profile_name")) {
            profilePrefs().edit()
                    .putString("name", ((String) v.get("profile_name")).trim())
                    .apply();
            invalidateProfilePages();
        }
        java.util.List<String> skipped = new ArrayList<>();
        if (v.containsKey("bio_enabled")) {
            boolean want = (Boolean) v.get("bio_enabled");
            if (!want && bioEnabled()) disableBioRestoringPw();
            else if (want && !bioEnabled())
                skipped.add(t("指纹解锁"));
        }
        if (v.containsKey("pw_login")) {
            boolean want = (Boolean) v.get("pw_login");
            if (!want && !bioEnabled()) skipped.add(t("主密码登录"));
            else setPwLogin(want);
        }
        applyHideAccountsPrivacy();
        if ("manual".equals(iconMode())) applyIconIndex(iconIndex(), false);
        else syncFollowIcon(false);
        applyTheme();
        mainFrame = null;
        java.util.Arrays.fill(pageCache, null);
        tab = 5;
        settingsScrollY = 0;
        showMain();
        toast(skipped.isEmpty()
                ? t("设置预设已应用")
                : t("设置预设已应用") + " · " + t("需验证开启")
                        + "：" + String.join("、", skipped));
    }

    /** 导出加密开关：默认关，必须用户手动决定。新装/清数据/覆盖
     *  安装一律不自动开启，无引导弹窗；只有用户在设置里手动打开
     *  才生效，导出落盘为 .keyo 加密容器。密码不落盘不存偏好。 */
    boolean exportEncryptOn() {
        return appearancePrefs().getBoolean("export_encrypt", false);
    }
    /** 导出加密子页面：一页管完开关与隐藏凭证。开关默认关、
     *  必须用户手动决定。导入加密文件自动用隐藏凭证解密，
     *  与开关无关，不用先开启。拨动
     *  原地更新，设置行/导出入口副标题同一份状态同步。 */
    void exportEncryptPage() {
        overlayBackAction = null;
        boolean wasStale = clearStaleExportRecord();
        int recState = exportRecordState();
        Vault.Item rec = selectedExportRecord();
        LinearLayout c = col();
        c.addView(overlayHeader(t("导出加密")));
        // 开关卡：标题+状态副标题+右侧真拨动 M3Switch
        LinearLayout swCard = row();
        swCard.setBackground(round(CARD2, 20));
        swCard.setPadding(dp(18), dp(15), dp(16), dp(15));
        swCard.setMinimumHeight(dp(68));
        LinearLayout swTexts = col();
        swTexts.addView(tv(t("导出加密"), 17, INK, true));
        TextView swSub = tv(exportEncryptOn()
                ? t("已开启，可导出加密 JSON") : t("已关闭，加密 JSON 不可用"),
                13, SUB, false);
        swTexts.addView(swSub, lpM(-2, -2, 0, 2, 0, 0));
        swCard.addView(swTexts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) swTexts.getLayoutParams())
                .setMargins(0, 0, dp(8), 0);
        M3Switch sw = new M3Switch(exportEncryptOn());
        sw.setContentDescription(t("导出加密"));
        sw.listener = desired -> {
            appearancePrefs().edit()
                    .putBoolean("export_encrypt", desired).apply();
            swSub.setText(desired
                    ? t("已开启，可导出加密 JSON") : t("已关闭，加密 JSON 不可用"));
            pageCache[5] = null; // 设置行与导出入口副标题同步
            return true;
        };
        swCard.addView(sw, lp(dp(52), dp(32)));
        c.addView(swCard, lp(-1, -2));
        c.addView(tv(t("一证永证——随机生成隐藏凭证，导出加密、导入自动解密都认它。"),
                13, SUB, false), lpM(-2, -2, 4, 14, 4, 0));
        // 隐藏凭证板块，与导出页同一套
        c.addView(credentialSection("settings", this::exportEncryptPage),
                lpM(-1, -2, 0, 16, 0, 0));
        overlay(c);
    }

    // ---------- 导出加密隐藏凭证 ----------
    /** 隐藏凭证状态：NONE/OK/STALE/WEAK，口径见 ExportRecord。
     *  选择只存记录 id 在整库内，不缓存导出密码。 */
    int exportRecordState() {
        return ExportRecord.state(vault.items, vault.exportRecordId);
    }
    Vault.Item selectedExportRecord() {
        return ExportRecord.find(vault.items, vault.exportRecordId);
    }
    String exportRecordName(Vault.Item i) {
        return i == null || i.title == null || i.title.trim().isEmpty()
                ? t("未命名") : i.title.trim();
    }
    /** 设置行副标题：当前凭证名与来源，不用用户猜。 */
    String exportEncryptSummary() {
        String state = exportEncryptOn() ? t("已开启") : t("已关闭");
        int st = exportRecordState();
        if (st == ExportRecord.OK || st == ExportRecord.WEAK)
            return state + " · " + t("隐藏凭证");
        if (st == ExportRecord.STALE)
            return state + " · " + t("凭证已失效");
        return state + " · " + t("未设凭证");
    }
    void setExportRecord(String id, String source) {
        vault.exportRecordId = id == null ? "" : id;
        vault.exportRecordSource = source == null ? "" : source;
        vault.exportRecordRev++;
        vault.exportRecordUpdatedAt = System.currentTimeMillis();
        vault.exportRecordOrigin = deviceId();
        saveQuiet();
        pageCache[5] = null; // 设置页副标题同步
    }
    /** 凭证已失效（记录被删/墓碑）：清掉选择，返回是否刚失效，
     *  调用方提示重选。弱密码不清除，记录改强后自动恢复可用。 */
    boolean clearStaleExportRecord() {
        if (exportRecordState() != ExportRecord.STALE) return false;
        setExportRecord("", "");
        return true;
    }
    /** 旧版选中已有记录迁移为隐藏凭证：复制密码进隐藏凭证记录，
     *  旧导出文件仍可自动解密，用户原记录照常显示。 */
    void migratePickedCredential() {
        if (!ExportRecord.SOURCE_PICKED.equals(vault.exportRecordSource))
            return;
        Vault.Item before = ExportRecord.findCredentialRecord(vault.items);
        String beforePass = before == null ? null : before.pass;
        Vault.Item cred = ExportRecord.migratePickedCredential(
                vault.items, vault.exportRecordId);
        if (cred == null) { setExportRecord("", ""); return; }
        if (before == null) touchNewItem(cred);
        else if (!cred.pass.equals(beforePass)) touchItem(cred);
        setExportRecord(cred.id, ExportRecord.SOURCE_RANDOM);
        pageCache[0] = null;
    }

    /** 关于子页：版本、作者、检查更新在顶部卡片，下接正式说明全文。 */
    void aboutPage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("关于")));
        LinearLayout head = col();
        head.setBackground(round(CARD2, 28));
        head.setPadding(dp(24), dp(22), dp(24), dp(22));
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView logo = icon(R.drawable.ic_keyo_mark, ACCENT, 64);
        head.addView(logo, lpM(dp(64), dp(64), 0, 0, 0, 8));
        TextView name = tv("Keyo", 26, INK, true);
        name.setGravity(Gravity.CENTER);
        head.addView(name, lpM(-1, -2, 0, 0, 0, 4));
        TextView meta = tv(t("版本 ") + UpdateCheck.currentVersion(this)
                + " · " + t("作者 Su Wanqing"), 14, SUB, false);
        meta.setGravity(Gravity.CENTER);
        head.addView(meta, lpM(-1, -2, 0, 0, 0, 6));
        TextView status = tv(t("有新版本会自动推送提醒"),
                13, SUB, false);
        status.setGravity(Gravity.CENTER);
        head.addView(status, lpM(-1, -2, 0, 0, 0, 14));
        TextView check = pillButton(t("检查更新"), ACCENT, WHITE);
        check.setOnClickListener(v -> checkUpdateManual(check, status));
        head.addView(check, lp(-1, dp(52)));
        c.addView(head, lpM(-1, -2, 0, 0, 0, 14));
        LinearLayout about = col();
        about.setBackground(round(CARD2, 28));
        about.setPadding(dp(24), dp(22), dp(24), dp(22));
        TextView body = tv(L10n.aboutBody(this), 14, SUB, false);
        body.setPadding(0, 0, 0, 0);
        body.setLineSpacing(dp(4), 1f);
        about.addView(body);
        c.addView(about, lp(-1, -2));
        overlay(c);
    }

    /** 手动检查更新：点按才联网，只读 GitHub 最新 Release。 */
    void checkUpdateManual(TextView button, TextView status) {
        button.setEnabled(false);
        button.setText(t("检查中…"));
        status.setText(t("正在连接 GitHub…"));
        new Thread(() -> {
            UpdateCheck.Result result = UpdateCheck.fetchLatest(this);
            handler.post(() -> {
                button.setEnabled(true);
                if (!result.error.isEmpty()) {
                    button.setText(t("检查更新"));
                    status.setText(t("检查失败：") + result.error);
                } else if (result.newer) {
                    status.setText(t("发现新版 ") + result.tag);
                    File ready = UpdateDownloader.readyFile(this, result);
                    if (ready != null) {
                        button.setText(t("立即安装 ") + result.tag);
                        button.setOnClickListener(
                                v -> installReady(ready));
                    } else if (UpdateDownloader.autoDownloadOn(this)) {
                        // 自动下载开着：查到新版直接下，下好变安装
                        startUpdateDownload(result, button, status);
                    } else {
                        button.setText(t("下载更新 ") + result.tag);
                        button.setOnClickListener(v ->
                                startUpdateDownload(result, button, status));
                    }
                } else {
                    button.setText(t("检查更新"));
                    status.setText(t("已是最新版本"));
                }
            });
        }, "keyo-update-manual").start();
    }

    void openUpdateUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast(t("打不开下载页面"));
        }
    }

    /** 软件里下载更新：带进度，下好校验通过按钮变「立即安装」。 */
    void startUpdateDownload(UpdateCheck.Result result, TextView button,
            TextView status) {
        button.setEnabled(false);
        button.setText(t("下载中…"));
        new Thread(() -> {
            UpdateDownloader.Outcome outcome = UpdateDownloader.download(
                    this, result, percent -> handler.post(() ->
                            button.setText(t("下载中 ") + percent + "%")));
            handler.post(() -> {
                button.setEnabled(true);
                if (outcome.file != null) {
                    if (status != null) status.setText(
                            t("已下载好，点按安装"));
                    button.setText(t("立即安装 ") + result.tag);
                    button.setOnClickListener(
                            v -> installReady(outcome.file));
                } else {
                    if (status != null) status.setText(
                            t("下载失败：") + outcome.error);
                    button.setText(t("重试下载"));
                    button.setOnClickListener(v ->
                            startUpdateDownload(result, button, status));
                }
            });
        }, "keyo-update-download").start();
    }

    /** 拉起系统安装界面；没允许安装未知应用先去系统设置开。 */
    void installReady(File apk) {
        if (!UpdateDownloader.canInstall(this)) {
            toast(t("先允许 Keyo 安装应用"));
            try {
                startActivity(UpdateDownloader.installSettingsIntent(this));
            } catch (Exception e) {
                toast(t("打不开系统设置"));
            }
            return;
        }
        try {
            startActivity(UpdateDownloader.installIntent(this, apk));
        } catch (Exception e) {
            toast(t("打不开安装界面"));
        }
    }

    /** 自动下载更新开关页：默认开，关了只提醒不下载。 */
    void updateSettingsPage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("自动下载更新")));
        LinearLayout swCard = row();
        swCard.setBackground(round(CARD2, 20));
        swCard.setPadding(dp(18), dp(15), dp(16), dp(15));
        swCard.setMinimumHeight(dp(68));
        LinearLayout swTexts = col();
        swTexts.addView(tv(t("自动下载更新"), 17, INK, true));
        TextView swSub = tv(UpdateDownloader.autoDownloadOn(this)
                ? t("已开启 · 下载好通知安装")
                : t("已关闭 · 只提醒不下载"), 13, SUB, false);
        swTexts.addView(swSub, lpM(-2, -2, 0, 2, 0, 0));
        swCard.addView(swTexts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) swTexts.getLayoutParams())
                .setMargins(0, 0, dp(8), 0);
        M3Switch sw = new M3Switch(UpdateDownloader.autoDownloadOn(this));
        sw.setContentDescription(t("自动下载更新"));
        sw.listener = desired -> {
            appearancePrefs().edit()
                    .putBoolean("auto_download_update", desired).apply();
            swSub.setText(desired
                    ? t("已开启 · 下载好通知安装")
                    : t("已关闭 · 只提醒不下载"));
            pageCache[5] = null;
            return true;
        };
        swCard.addView(sw, lp(dp(52), dp(32)));
        c.addView(swCard, lp(-1, -2));
        c.addView(tv(t("软件每天后台查一次新版，发现新版自动下载好并校验，下载完发通知，点通知安装。安装前系统会让你确认。"),
                13, SUB, false), lpM(-2, -2, 4, 14, 4, 0));
        overlay(c);
    }

    /** 自动推送：解锁进主界面后安排每日后台检查，并至多每 12 小时
     *  在应用内查一次；有新版弹窗提醒，同一版本一天只弹一次。
     *  通知权限只问一次，拒绝后应用内提醒照常。 */
    void maybeAutoUpdate() {
        if (updateAutoStarted || lockShowing) return;
        updateAutoStarted = true;
        UpdateJobService.schedule(this);
        SharedPreferences prefs = getSharedPreferences(
                UpdateJobService.PREFS, Context.MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(
                        "android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("notify_asked", false)) {
            prefs.edit().putBoolean("notify_asked", true).apply();
            handler.postDelayed(() -> {
                if (!lockShowing) requestPermissions(new String[]{
                        "android.permission.POST_NOTIFICATIONS"}, 42);
            }, 800);
        }
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("last_auto_check", 0)
                < 12L * 60 * 60 * 1000) return;
        prefs.edit().putLong("last_auto_check", now).apply();
        new Thread(() -> {
            UpdateCheck.Result result = UpdateCheck.fetchLatest(this);
            if (!result.newer) return;
            if (UpdateDownloader.autoDownloadOn(this))
                UpdateDownloader.download(this, result, null);
            long promptedAt = prefs.getLong("prompted_at", 0);
            if (result.tag.equals(prefs.getString("prompted_tag", ""))
                    && now - promptedAt < 24L * 60 * 60 * 1000) return;
            prefs.edit().putString("prompted_tag", result.tag)
                    .putLong("prompted_at", now).apply();
            handler.post(() -> {
                if (!lockShowing && !overlayShowing)
                    showUpdatePrompt(result);
            });
        }, "keyo-update-auto").start();
    }

    void showUpdatePrompt(UpdateCheck.Result result) {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("软件更新")));
        LinearLayout card = col();
        card.setBackground(round(CARD2, 28));
        card.setPadding(dp(24), dp(22), dp(24), dp(22));
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(icon(R.drawable.ic_keyo_mark, ACCENT, 56),
                lpM(dp(56), dp(56), 0, 0, 0, 10));
        TextView title = tv(t("发现新版 ") + result.tag, 22, INK, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title, lpM(-1, -2, 0, 0, 0, 6));
        TextView sub = tv(t("当前版本 ")
                + UpdateCheck.currentVersion(this)
                + " · " + t("作者 Su Wanqing"), 14, SUB, false);
        sub.setGravity(Gravity.CENTER);
        card.addView(sub, lpM(-1, -2, 0, 0, 0, 16));
        File ready = UpdateDownloader.readyFile(this, result);
        TextView go = pillButton(ready != null
                ? t("立即安装") : t("下载更新"), ACCENT, WHITE);
        if (ready != null) go.setOnClickListener(v -> installReady(ready));
        else go.setOnClickListener(v -> startUpdateDownload(result, go, sub));
        card.addView(go, lp(-1, dp(52)));
        TextView later = pillButton(t("稍后"), CARD, SUB);
        later.setOnClickListener(v -> showMain());
        card.addView(later, lpM(-1, dp(52), 0, 10, 0, 0));
        c.addView(card, lp(-1, -2));
        overlay(c);
    }


    // ---------- 外观（整套搬 m3 外观页：预览/动态色彩/预设色板/全色调色盘） ----------

    String languageNativeName(String lang) {
        if ("zh".equals(lang)) return "简体中文";
        if ("ja".equals(lang)) return "日本語";
        if ("ko".equals(lang)) return "한국어";
        return "English";
    }
    String languageLabel() {
        if ("system".equals(L10n.choice(this)))
            return t("跟随系统") + " · " + languageNativeName(L10n.lang(this));
        return languageNativeName(L10n.choice(this));
    }
    /** 单选行：独立圆角卡 + 选中勾圆，语言页/深色模式共用同一版式。 */
    View choiceRow(String title, boolean selected, Runnable click) {
        LinearLayout r = row();
        r.setBackground(round(selected ? ACCENT_SOFT : CARD2, 20));
        r.setPadding(dp(18), dp(15), dp(16), dp(15));
        r.setMinimumHeight(dp(60));
        r.setContentDescription(title);
        TextView name = tv(title, 17, INK, selected);
        r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(checkCircle(selected, false), lp(dp(30), dp(30)));
        r.setOnClickListener(v -> click.run());
        return r;
    }
    void languagePage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("语言")));
        String[] values = {"system", "zh", "en", "ja", "ko"};
        for (int i = 0; i < values.length; i++) {
            final String value = values[i];
            String title = "system".equals(value) ? t("跟随系统")
                    : languageNativeName(value);
            View row = choiceRow(title, value.equals(L10n.choice(this)), () -> {
                L10n.setChoice(this, value);
                tab = 5;
                // 语言变了菜单标签与槽宽都要按新语言实测重建，
                // 不能复用旧栏保留旧坐标
                mainFrame = null;
                java.util.Arrays.fill(pageCache, null);
                showMain();
                languagePage();
            });
            c.addView(row, lpM(-1, -2, 0, 0, 0, 3));
        }
        overlay(c);
    }

    void appearancePage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("外观")));
        appearancePreviewView = appearancePreview();
        navPreviewViews.clear();
        c.addView(appearancePreviewView, lp(-1, dp(180)));
        boolean dynamic = dynamicColorOn();
        int seed = appearancePrefs().getInt("seed_color", DEFAULT_SEED);
        LinearLayout colorCard = col();
        colorCard.setBackground(round(CARD2, 20));
        colorCard.addView(appearanceSwitchRow());
        c.addView(colorCard, lpM(-1, -2, 0, 20, 0, 0));
        // 色板：5 预设四分色块 + 彩虹自定义
        LinearLayout swatches = row();
        for (int i = 0; i < SEED_PRESETS.length; i++) {
            final int preset = SEED_PRESETS[i];
            View sw = seedSwatch(preset, !dynamic && seed == preset);
            sw.setAlpha(dynamic ? 0.45f : 1f);
            sw.setContentDescription(t("预设颜色"));
            sw.setOnClickListener(v -> {
                appearancePrefs().edit().putInt("seed_color", preset)
                        .putBoolean("dynamic_color", false).apply();
                refreshAppearance(true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(64), 1);
            if (i > 0) lp.setMargins(dp(10), 0, 0, 0);
            swatches.addView(sw, lp);
        }
        boolean customSel = !dynamic && !isPresetSeed(seed);
        FrameLayout custom = new FrameLayout(this);
        GradientDrawable rainbow = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFFF5F57, 0xFFFFBD2E, 0xFF28CA42,
                        0xFF0B57D0, 0xFF984061});
        rainbow.setCornerRadius(dp(20));
        custom.setBackground(rainbow);
        custom.setAlpha(dynamic ? 0.45f : 1f);
        custom.setContentDescription(t("自定义颜色"));
        TextView plus = tv(customSel ? "✓" : "+", 22, WHITE, true);
        plus.setGravity(Gravity.CENTER);
        if (customSel) {
            plus.setBackground(round(WHITE, 14));
            plus.setTextColor(seed);
            FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(dp(28), dp(28));
            pLp.gravity = Gravity.CENTER;
            custom.addView(plus, pLp);
        } else {
            custom.addView(plus, new FrameLayout.LayoutParams(-1, -1));
        }
        custom.setOnClickListener(v -> showCustomColorDialog());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(64), 1);
        cLp.setMargins(dp(10), 0, 0, 0);
        swatches.addView(custom, cLp);
        c.addView(swatches, lpM(-1, -2, 0, 12, 0, 0));
        TextView hint = tv(t("彩虹块自定义"), 13, SUB, false);
        hint.setPadding(dp(4), dp(8), 0, 0);
        c.addView(hint);
        c.addView(iconSection(), lpM(-1, -2, 0, 20, 0, 0));
        // 深色模式：跟随系统（默认）/ 浅色 / 深色，与语言页同一单选版式
        // 深色模式簇：靠大间距分簇，无小标题（与设置页统一）
        String[] darkValues = {"system", "light", "dark"};
        String[] darkNames = {t("跟随系统"), t("浅色"), t("深色")};
        for (int i = 0; i < darkValues.length; i++) {
            final String value = darkValues[i];
            View row = choiceRow(darkNames[i], value.equals(darkModeChoice()), () -> {
                appearancePrefs().edit().putString("dark_mode", value).apply();
                refreshAppearance(true);
            });
            c.addView(row, lpM(-1, -2, 0, i == 0 ? 20 : 0, 0, 3));
        }
        // 跟随系统字体：默认开，关=固定标准字号
        LinearLayout fontCard = col();
        fontCard.setBackground(round(CARD2, 20));
        fontCard.setPadding(dp(16), dp(4), dp(16), dp(4));
        fontCard.addView(followFontSwitchRow());
        c.addView(fontCard, lpM(-1, -2, 0, 17, 0, 0));
        // 动画效果：弹簧 + Lottie 成功反馈，关后回落简单过渡
        LinearLayout animCard = col();
        animCard.setBackground(round(CARD2, 20));
        animCard.setPadding(dp(16), dp(4), dp(16), dp(4));
        animCard.addView(animSwitchRow());
        c.addView(animCard, lpM(-1, -2, 0, 17, 0, 0));
        // 隐私隐藏账号：开后卡片按隐藏组显示，可截图，任务预览不显示内容
        LinearLayout hideCard = col();
        hideCard.setBackground(round(CARD2, 20));
        hideCard.setPadding(dp(16), dp(4), dp(16), dp(4));
        hideCard.addView(hideAccountsSwitchRow());
        c.addView(hideCard, lpM(-1, -2, 0, 17, 0, 0));
        // 菜单栏：样式预览 + 显示文字/文字撑开/通行密钥菜单开关
        LinearLayout navCard = col();
        navCard.setBackground(round(CARD2, 20));
        navCard.setPadding(dp(16), dp(16), dp(16), dp(8));
        LinearLayout options = row();
        final LinearLayout[] optionViews = new LinearLayout[2];
        String[] styleNames = {t("悬浮栏"), t("底部栏")};
        for (int i = 0; i < 2; i++) {
            final int style = i;
            LinearLayout opt = col();
            opt.setGravity(Gravity.CENTER_HORIZONTAL);
            opt.setPadding(dp(8), dp(10), dp(8), dp(10));
            opt.setContentDescription(styleNames[i]);
            View preview = navStylePreview(i);
            navPreviewViews.add(preview);
            opt.addView(preview, lp(-1, dp(64)));
            TextView name = tv(styleNames[i], 14, INK, true);
            name.setGravity(Gravity.CENTER);
            opt.addView(name, lpM(-1, -2, 0, 8, 0, 0));
            opt.setOnClickListener(v -> {
                if (navStyle() != style) {
                    appearancePrefs().edit().putInt("nav_style", style).apply();
                    rebuildNavInPlace();
                    if (appearancePreviewView != null) appearancePreviewView.invalidate();
                    for (int j = 0; j < 2; j++)
                        optionViews[j].setBackground(roundStroke(
                                j == style ? ACCENT_SOFT : BG, 20,
                                j == style ? ACCENT : 0));
                }
            });
            optionViews[i] = opt;
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) olp.setMargins(dp(12), 0, 0, 0);
            options.addView(opt, olp);
        }
        for (int j = 0; j < 2; j++)
            optionViews[j].setBackground(roundStroke(
                    j == navStyle() ? ACCENT_SOFT : BG, 20,
                    j == navStyle() ? ACCENT : 0));
        navCard.addView(options);
        navCard.addView(navShowTextSwitchRow());
        navCard.addView(navExpandSwitchRow());
        c.addView(navCard, lpM(-1, -2, 0, 20, 0, 0));
        c.addView(navShowCard(), lpM(-1, -2, 0, 17, 0, 0));
        overlay(c);
    }

    /** 菜单栏样式可视化预览小图：悬浮胶囊 / 整宽底部栏，主题色实时画。 */
    View navStylePreview(final int style) {
        return new View(this) {
            final android.graphics.Paint paint =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                super.onDraw(c);
                float w = getWidth(), h = getHeight();
                android.graphics.Paint p = paint;
                // 页面底 + 内容示意线
                p.setColor(BG);
                c.drawRoundRect(0, 0, w, h, dp(14), dp(14), p);
                p.setColor(CARD);
                c.drawRoundRect(dp(14), dp(10), w - dp(14), dp(22), dp(6), dp(6), p);
                c.drawRoundRect(dp(14), dp(28), w - dp(34), dp(38), dp(5), dp(5), p);
                if (style == 0) {
                    // 悬浮胶囊：选中撑开（或纯图标）软色块 + 可见项图标点
                    float bw = w - dp(36), bx = dp(18), by = h - dp(24);
                    p.setColor(BAR);
                    c.drawRoundRect(bx, by, bx + bw, by + dp(18), dp(9), dp(9), p);
                    p.setColor(ACCENT_SOFT);
                    float pw = navExpandEffective() ? dp(34) : dp(18);
                    c.drawRoundRect(bx + dp(3), by + dp(3), bx + dp(3) + pw,
                            by + dp(15), dp(6), dp(6), p);
                    int count = navCount();
                    for (int i = 0; i < count; i++) {
                        p.setColor(i == 0 ? ACCENT_DARK : SUB);
                        float cx = bx + dp(12)
                                + i * (bw - dp(24)) / Math.max(1, count - 1)
                                + (navExpandEffective() && i > 0 ? dp(6) : 0);
                        c.drawCircle(Math.min(cx, bx + bw - dp(9)), by + dp(9), dp(3.2f), p);
                    }
                } else {
                    // 底部栏：整宽贴底、图标点上文字线下（关显示文字则纯图标居中）
                    float by = h - dp(navShowText() ? 26 : 22);
                    p.setColor(BAR);
                    c.drawRect(0, by, w, h, p);
                    p.setColor(OUTLINE); p.setAlpha(90);
                    c.drawRect(0, by, w, by + 1, p);
                    p.setAlpha(255);
                    int count = navCount();
                    for (int i = 0; i < count; i++) {
                        float cx = w / (float) count * (i + 0.5f);
                        float dotY = by + dp(navShowText() ? 9 : 11);
                        if (i == 0) {
                            p.setColor(ACCENT_SOFT);
                            c.drawRoundRect(cx - dp(13), dotY - dp(6), cx + dp(13),
                                    dotY + dp(6), dp(6), dp(6), p);
                        }
                        p.setColor(i == 0 ? ACCENT_DARK : SUB);
                        c.drawCircle(cx, dotY, dp(3.2f), p);
                        if (navShowText()) {
                            p.setColor(i == 0 ? INK : SUB);
                            c.drawRoundRect(cx - dp(6), by + dp(18), cx + dp(6),
                                    by + dp(21), dp(1.5f), dp(1.5f), p);
                        }
                    }
                }
            }
        };
    }

    void invalidateNavPreviews() {
        if (appearancePreviewView != null) appearancePreviewView.invalidate();
        for (View v : navPreviewViews) v.invalidate();
    }
    /** 动画效果开关行：默认开（弹簧物理 + Lottie 成功勾选），
     *  关后回落现有简单过渡；系统动画缩放为 0 时同样尊重系统。 */
    View animSwitchRow() {
        LinearLayout r = row();
        r.setPadding(dp(4), dp(12), dp(4), dp(12));
        r.setMinimumHeight(dp(60));
        LinearLayout texts = col();
        texts.addView(tv(t("动画效果"), 16, INK, true));
        texts.addView(tv(t("关=简单过渡"), 13, SUB, false),
                lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams())
                .setMargins(0, 0, dp(8), 0);
        M3Switch sw = new M3Switch(
                appearancePrefs().getBoolean("anim_effects", true));
        sw.setContentDescription(t("动画效果"));
        sw.listener = desired -> {
            appearancePrefs().edit().putBoolean("anim_effects", desired).apply();
            return true;
        };
        r.addView(sw, lp(dp(52), dp(32)));
        return r;
    }
    /** 隐私隐藏账号开关行：默认关；开后密码卡按隐藏组显示字段、验证卡
     *  藏账号段、卡包藏尾号，可截图分享、任务预览不显示内容。
     *  只是显示层，搜索/复制/编辑照常。 */
    View hideAccountsSwitchRow() {
        LinearLayout r = row();
        r.setPadding(dp(4), dp(12), dp(4), dp(12));
        r.setMinimumHeight(dp(60));
        LinearLayout texts = col();
        texts.addView(tv(t("隐藏账号"), 16, INK, true));
        texts.addView(tv(hideAccountsSummary(), 13, SUB, false),
                lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams())
                .setMargins(0, 0, dp(8), 0);
        M3Switch sw = new M3Switch(hideAccounts());
        sw.setContentDescription(t("隐藏账号"));
        sw.listener = desired -> {
            setHideAccounts(desired);
            return true;
        };
        r.addView(sw, lp(dp(52), dp(32)));
        return r;
    }
    /** 卡片显示子页：正常显示 / 隐藏账号时两组，各用户名/账号/
     *  手机号/网址四独立开关分别控制，同一 M3Switch 版式整套复制。
     *  入口在设置主页外观组，搜索「卡片显示/隐藏账号时/url」直达本页。 */
    void cardDisplayPage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("卡片显示")));
        c.addView(cardDisplayGroupCard(false), lp(-1, -2));
        c.addView(cardDisplayGroupCard(true), lpM(-1, -2, 0, 17, 0, 0));
        overlay(c);
    }
    LinearLayout cardDisplayGroupCard(boolean hideGroup) {
        LinearLayout card = col();
        card.setBackground(round(CARD2, 20));
        card.setPadding(dp(16), dp(4), dp(16), dp(4));
        card.addView(tv(t(hideGroup ? "隐藏账号时" : "正常显示"),
                13, SUB, true), lpM(-2, -2, 4, 12, 0, 2));
        card.addView(cardDisplaySwitchRow(hideGroup, 0, t("用户名"), t("条目标题")));
        card.addView(cardDisplaySwitchRow(hideGroup, 1, t("账号"), t("邮箱等")));
        card.addView(cardDisplaySwitchRow(hideGroup, 2, t("手机号"), t("国内 / 国际号")));
        card.addView(cardDisplaySwitchRow(hideGroup, 3, t("网址"), "URL"));
        return card;
    }
    View cardDisplaySwitchRow(boolean hideGroup, int field,
            String title, String sub) {
        LinearLayout r = row();
        r.setPadding(dp(4), dp(12), dp(4), dp(12));
        r.setMinimumHeight(dp(60));
        LinearLayout texts = col();
        TextView titleView = tv(title, 16, INK, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(titleView);
        TextView subView = tv(sub, 13, SUB, false);
        subView.setSingleLine(true);
        subView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(subView, lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams())
                .setMargins(0, 0, dp(8), 0);
        M3Switch sw = new M3Switch(cardShowField(hideGroup, field));
        sw.setContentDescription(
                t(hideGroup ? "隐藏账号时" : "正常显示") + " " + title);
        sw.listener = desired -> setCardDisplay(hideGroup, field, desired);
        r.addView(sw, lp(dp(52), dp(32)));
        return r;
    }
    View followFontSwitchRow() {
        LinearLayout r = row();
        r.setPadding(dp(4), dp(12), dp(4), dp(12));
        r.setMinimumHeight(dp(60));
        LinearLayout texts = col();
        texts.addView(tv(t("跟随系统字体"), 16, INK, true));
        texts.addView(tv(t("关=固定标准字号"), 13, SUB, false),
                lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams())
                .setMargins(0, 0, dp(8), 0);
        M3Switch sw = new M3Switch(followSystemFont());
        sw.setContentDescription(t("跟随系统字体"));
        sw.listener = desired -> {
            appearancePrefs().edit().putBoolean("follow_system_font", desired).apply();
            refreshAppearance(true);
            return true;
        };
        r.addView(sw, lp(dp(52), dp(32)));
        return r;
    }
    /** 显示文字总开关：关=两种菜单栏都只显示图标；文字撑开随之灰显。 */
    View navShowTextSwitchRow() {
        LinearLayout r = row();
        r.setPadding(dp(4), dp(14), dp(4), dp(6));
        r.setMinimumHeight(dp(60));
        LinearLayout texts = col();
        texts.addView(tv(t("显示文字"), 16, INK, true));
        texts.addView(tv(t("关=菜单栏只显示图标"), 13, SUB, false),
                lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams())
                .setMargins(0, 0, dp(8), 0);
        M3Switch sw = new M3Switch(navShowText());
        sw.setContentDescription(t("显示文字"));
        sw.listener = desired -> {
            appearancePrefs().edit().putBoolean("nav_show_text", desired).apply();
            rebuildNavInPlace();
            // 文字撑开灰显/恢复，状态本身不被覆盖
            if (navExpandSwitch != null) {
                navExpandSwitch.setEnabled(desired);
                navExpandSwitch.setAlpha(desired ? 1f : 0.45f);
            }
            if (navExpandRow != null) navExpandRow.setAlpha(desired ? 1f : 0.55f);
            if (navExpandSub != null) navExpandSub.setText(desired
                    ? t("只作用于悬浮栏") : t("显示文字关闭时不生效"));
            invalidateNavPreviews();
            return true;
        };
        r.addView(sw, lp(dp(52), dp(32)));
        return r;
    }
    /** 文字撑开开关行：只作用于悬浮栏，受显示文字总开关管辖。 */
    View navExpandSwitchRow() {
        LinearLayout r = row();
        r.setPadding(dp(4), dp(8), dp(4), dp(10));
        r.setMinimumHeight(dp(60));
        LinearLayout texts = col();
        texts.addView(tv(t("文字撑开"), 16, INK, true));
        navExpandSub = tv(navShowText() ? t("只作用于悬浮栏") : t("显示文字关闭时不生效"),
                13, SUB, false);
        texts.addView(navExpandSub, lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams())
                .setMargins(0, 0, dp(8), 0);
        M3Switch sw = new M3Switch(navExpand());
        sw.setContentDescription(t("文字撑开"));
        sw.setEnabled(navShowText());
        sw.setAlpha(navShowText() ? 1f : 0.45f);
        sw.listener = desired -> {
            appearancePrefs().edit().putBoolean("nav_expand", desired).apply();
            rebuildNavInPlace();
            invalidateNavPreviews();
            return true;
        };
        navExpandSwitch = sw;
        navExpandRow = r;
        r.setAlpha(navShowText() ? 1f : 0.55f);
        r.addView(sw, lp(dp(52), dp(32)));
        return r;
    }

    /** 菜单栏显示分类：六项各一个开关，重复的通行密钥开关
     *  合并到这里，不在菜单栏卡里再放一份。设置始终显示。 */
    LinearLayout navShowCard() {
        LinearLayout card = col();
        card.setBackground(round(CARD2, 20));
        card.setPadding(dp(16), dp(4), dp(16), dp(4));
        card.addView(tv(t("菜单栏显示"), 13, SUB, true),
                lpM(-2, -2, 4, 12, 0, 2));
        String[] names = {t("密码"), t("验证"), t("通行密钥"),
                t("卡包"), t("生成"), t("设置")};
        int[] icons = {R.drawable.ic_lock, R.drawable.ic_shield,
                R.drawable.ic_key, R.drawable.ic_wallet,
                R.drawable.ic_spark, R.drawable.ic_gear};
        for (int i = 0; i < 6; i++)
            card.addView(navShowSwitchRow(i, names[i], icons[i]));
        return card;
    }
    final TextView[] navShowSubs = new TextView[6];
    /** 副标题按当前组合如实说：通行密钥关时条目折回密码页，
     *  密码页也关则条目一并隐藏，不能还写「回到密码页」。 */
    String navShowSubText(int page) {
        if (page == 5) return t("始终显示");
        if (page == 2) return navTabVisible(0)
                ? t("关=回到密码页") : t("关=菜单隐藏");
        if (page == 0 && !navTabVisible(2))
            return t("关=连通行密钥一起隐藏");
        return t("关=菜单隐藏");
    }
    View navShowSwitchRow(final int page, String name, int iconRes) {
        LinearLayout r = row();
        r.setPadding(dp(4), dp(12), dp(4), dp(12));
        r.setMinimumHeight(dp(60));
        r.addView(icon(iconRes, ACCENT, 24), lp(dp(24), dp(24)));
        LinearLayout texts = col();
        texts.addView(tv(name, 16, INK, true));
        TextView sub = tv(navShowSubText(page), 13, SUB, false);
        navShowSubs[page] = sub;
        texts.addView(sub, lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams())
                .setMargins(dp(14), 0, dp(8), 0);
        M3Switch sw = new M3Switch(navTabVisible(page));
        sw.setContentDescription(t("菜单栏显示") + " " + name);
        if (page == 5) {
            sw.setEnabled(false);
            sw.setAlpha(0.45f);
            r.setAlpha(0.65f);
        } else {
            sw.listener = desired -> {
                appearancePrefs().edit()
                        .putBoolean(NAV_SHOW_KEYS[page], desired).apply();
                if (!desired && tab == page) tab = visibleTabs()[0];
                pageCache[0] = null;
                pageCache[2] = null;
                for (int i = 0; i < 6; i++)
                    if (navShowSubs[i] != null)
                        navShowSubs[i].setText(navShowSubText(i));
                rebuildNavInPlace();
                invalidateNavPreviews();
                return true;
            };
        }
        r.addView(sw, lp(dp(52), dp(32)));
        return r;
    }

    /** 动态色彩开关行：真拨动 M3Switch；低版本明确不可用不做假开关。 */
    View appearanceSwitchRow() {
        LinearLayout r = row();
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setMinimumHeight(dp(64));
        // 裸线条图标与设置行统一，无 tonal 圆底
        r.addView(icon(R.drawable.ic_palette, ACCENT, 24), lp(dp(24), dp(24)));
        LinearLayout texts = col();
        texts.addView(tv(t("动态色彩"), 16, INK, true));
        texts.addView(tv(Build.VERSION.SDK_INT >= 31
                ? t("使用壁纸的颜色") : t("系统版本不支持，需 Android 12 以上"),
                13, SUB, false), lpM(-2, -2, 0, 2, 0, 0));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ((LinearLayout.LayoutParams) texts.getLayoutParams())
                .setMargins(dp(14), 0, dp(8), 0);
        M3Switch sw = new M3Switch(dynamicColorOn());
        sw.setContentDescription(t("动态色彩"));
        sw.listener = desired -> {
            if (Build.VERSION.SDK_INT < 31) {
                toast("系统版本不支持动态色彩");
                return false;
            }
            appearancePrefs().edit().putBoolean("dynamic_color", desired).apply();
            refreshAppearance(true);
            return true;
        };
        r.addView(sw, lp(dp(52), dp(32)));
        return r;
    }

    boolean isPresetSeed(int seed) {
        for (int p : SEED_PRESETS) if (p == seed) return true;
        return false;
    }

    /** 四分色块：左上 primary / 右上 container / 左下 surface / 右下深色（搬 m3）。 */
    View seedSwatch(final int seed, final boolean selected) {
        return new View(this) {
            final android.graphics.Paint paint =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                super.onDraw(c);
                float[] hsv = new float[3];
                Color.colorToHSV(seed, hsv);
                float h = hsv[0];
                int[] quads = {hsvC(h, 0.65f, 0.55f), hsvC(h, 0.35f, 0.85f),
                        hsvC(h, 0.14f, 0.92f), hsvC(h, 0.20f, 0.70f)};
                android.graphics.Path clip = new android.graphics.Path();
                clip.addRoundRect(new android.graphics.RectF(0, 0, getWidth(), getHeight()),
                        dp(20), dp(20), android.graphics.Path.Direction.CW);
                c.save();
                c.clipPath(clip);
                float hw = getWidth() / 2f, hh = getHeight() / 2f;
                paint.setColor(quads[0]); c.drawRect(0, 0, hw, hh, paint);
                paint.setColor(quads[1]); c.drawRect(hw, 0, getWidth(), hh, paint);
                paint.setColor(quads[2]); c.drawRect(0, hh, hw, getHeight(), paint);
                paint.setColor(quads[3]); c.drawRect(hw, hh, getWidth(), getHeight(), paint);
                if (selected) {
                    float cx = getWidth() / 2f, cy = getHeight() / 2f;
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    paint.setColor(WHITE);
                    c.drawCircle(cx, cy, dp(14), paint);
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(2.4f));
                    paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                    paint.setColor(seed);
                    android.graphics.Path tick = new android.graphics.Path();
                    tick.moveTo(cx - dp(6), cy);
                    tick.lineTo(cx - dp(2), cy + dp(4.5f));
                    tick.lineTo(cx + dp(6.5f), cy - dp(5));
                    c.drawPath(tick, paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                }
                c.restore();
            }
        };
    }

    /** 顶部预览卡：当前主题色实时画 Keyo 小界面（搬 m3 预览思路）。 */
    View appearancePreview() {
        return new View(this) {
            final android.graphics.Paint paint =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                super.onDraw(c);
                float w = getWidth(), hgt = getHeight();
                paint.setColor(CARD2);
                c.drawRoundRect(0, 0, w, hgt, dp(28), dp(28), paint);
                float ix = dp(28), iy = dp(22), iw = w - dp(56), ih = hgt - dp(44);
                paint.setColor(BG);
                c.drawRoundRect(ix, iy, ix + iw, iy + ih, dp(20), dp(20), paint);
                // 标题条 + 搜索胶囊
                paint.setColor(INK);
                c.drawRoundRect(ix + dp(16), iy + dp(14), ix + dp(76), iy + dp(26), dp(6), dp(6), paint);
                paint.setColor(CARD2);
                c.drawRoundRect(ix + dp(16), iy + dp(36), ix + iw - dp(16), iy + dp(62), dp(13), dp(13), paint);
                // 条目卡
                paint.setColor(CARD);
                c.drawRoundRect(ix + dp(16), iy + dp(72), ix + iw - dp(16), iy + dp(112), dp(16), dp(16), paint);
                paint.setColor(SURFACE);
                c.drawRoundRect(ix + dp(28), iy + dp(80), ix + dp(60), iy + dp(104), dp(10), dp(10), paint);
                paint.setColor(ACCENT);
                c.drawCircle(ix + dp(44), iy + dp(92), dp(7), paint);
                paint.setColor(SUB);
                c.drawRoundRect(ix + dp(70), iy + dp(84), ix + iw - dp(70), iy + dp(92), dp(4), dp(4), paint);
                c.drawRoundRect(ix + dp(70), iy + dp(96), ix + iw - dp(110), iy + dp(102), dp(3), dp(3), paint);
                // 菜单栏预览随样式/显示文字/文字撑开实时变（所见即所得）
                float ny = iy + ih - dp(navStyle() == 1 && !navShowText() ? 28 : 34);
                if (navStyle() == 1) {
                    paint.setColor(BAR);
                    c.drawRect(ix, ny, ix + iw, iy + ih, paint);
                    int count = navCount();
                    for (int i = 0; i < count; i++) {
                        float cx = ix + iw / (float) count * (i + 0.5f);
                        float dotY = ny + dp(navShowText() ? 11 : 14);
                        if (i == 0) {
                            paint.setColor(ACCENT_SOFT);
                            c.drawRoundRect(cx - dp(16), dotY - dp(7), cx + dp(16),
                                    dotY + dp(7), dp(7), dp(7), paint);
                        }
                        paint.setColor(i == 0 ? ACCENT_DARK : SUB);
                        c.drawCircle(cx, dotY, dp(4.5f), paint);
                        if (navShowText()) {
                            paint.setColor(i == 0 ? INK : SUB);
                            c.drawRoundRect(cx - dp(7), ny + dp(22), cx + dp(7),
                                    ny + dp(26), dp(2), dp(2), paint);
                        }
                    }
                } else {
                    float bw = navExpandEffective() ? iw - dp(60) : iw - dp(96);
                    float bx = ix + (iw - bw) / 2f;
                    paint.setColor(BAR);
                    c.drawRoundRect(bx, ny, bx + bw, ny + dp(26), dp(13), dp(13), paint);
                    paint.setColor(ACCENT_SOFT);
                    float pw = navExpandEffective() ? dp(50) : dp(26);
                    c.drawRoundRect(bx + dp(4), ny + dp(4), bx + dp(4) + pw,
                            ny + dp(22), dp(9), dp(9), paint);
                    int count = navCount();
                    for (int i = 0; i < count; i++) {
                        paint.setColor(i == 0 ? ACCENT_DARK : SUB);
                        float cx = bx + dp(17)
                                + i * (bw - dp(34)) / Math.max(1, count - 1)
                                + (navExpandEffective() && i > 0 ? dp(8) : 0);
                        c.drawCircle(Math.min(cx, bx + bw - dp(13)), ny + dp(13), dp(5), paint);
                    }
                }
            }
        };
    }

    /** 全色调色盘：外圈色相环 + 内方饱和/明度区，点/拖即选（整套搬 m3）。 */
    class ColorPaletteView extends View {
        final float[] hsv;
        Runnable onChange;
        int dragMode; // 1=色相环 2=饱和明度方
        final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final int[] wheel = new int[13];
        ColorPaletteView(float[] hsv) {
            super(MainActivity.this);
            this.hsv = hsv;
            for (int i = 0; i < 13; i++)
                wheel[i] = Color.HSVToColor(new float[]{i * 30f % 360f, 1f, 1f});
        }
        float cx() { return getWidth() / 2f; }
        float cy() { return getHeight() / 2f; }
        float ringOuter() { return Math.min(getWidth(), getHeight()) / 2f - dp(6); }
        float ringThick() { return dp(30); }
        float ringInner() { return ringOuter() - ringThick(); }
        float sqHalf() { return ringInner() * 0.68f; }
        @Override protected void onDraw(android.graphics.Canvas c) {
            super.onDraw(c);
            android.graphics.Paint p = paint;
            float cx = cx(), cy = cy();
            p.setShader(new android.graphics.SweepGradient(cx, cy, wheel, null));
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(ringThick());
            c.drawCircle(cx, cy, ringOuter() - ringThick() / 2f, p);
            p.setShader(null);
            p.setStyle(android.graphics.Paint.Style.FILL);
            float half = sqHalf();
            float l = cx - half, t = cy - half, r = cx + half, b = cy + half;
            int pure = Color.HSVToColor(new float[]{hsv[0], 1f, 1f});
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(l, t, r, b, dp(14), dp(14),
                    android.graphics.Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            p.setShader(new android.graphics.LinearGradient(l, t, r, t,
                    0xFFFFFFFF, pure, android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(l, t, r, b, p);
            p.setShader(new android.graphics.LinearGradient(l, t, l, b,
                    0x00000000, 0xFF000000, android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(l, t, r, b, p);
            c.restore();
            p.setShader(null);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(1f);
            p.setColor(OUTLINE);
            c.drawRoundRect(l, t, r, b, dp(14), dp(14), p);
            double rad = Math.toRadians(hsv[0]);
            float mr = ringOuter() - ringThick() / 2f;
            drawMarker(c, p, cx + (float) Math.cos(rad) * mr,
                    cy + (float) Math.sin(rad) * mr, pure, dp(13));
            drawMarker(c, p, l + hsv[1] * (r - l), t + (1f - hsv[2]) * (b - t),
                    Color.HSVToColor(hsv), dp(11));
        }
        void drawMarker(android.graphics.Canvas c, android.graphics.Paint p,
                float x, float y, int fill, float radius) {
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(fill);
            c.drawCircle(x, y, radius, p);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(dp(3));
            p.setColor(WHITE);
            c.drawCircle(x, y, radius, p);
            p.setStrokeWidth(1f);
            p.setColor(0x66000000);
            c.drawCircle(x, y, radius + dp(2), p);
        }
        void applyTouch(float x, float y) {
            if (dragMode == 1) {
                double deg = Math.toDegrees(Math.atan2(y - cy(), x - cx()));
                hsv[0] = (float) ((deg + 360) % 360);
            } else if (dragMode == 2) {
                float half = sqHalf();
                hsv[1] = Math.max(0f, Math.min(1f, (x - (cx() - half)) / (half * 2f)));
                hsv[2] = Math.max(0f, Math.min(1f, 1f - (y - (cy() - half)) / (half * 2f)));
            }
            invalidate();
            if (onChange != null) onChange.run();
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    if (getParent() != null)
                        getParent().requestDisallowInterceptTouchEvent(true);
                    float dist = (float) Math.hypot(e.getX() - cx(), e.getY() - cy());
                    dragMode = dist > ringInner() - dp(4) ? 1 : 2;
                    applyTouch(e.getX(), e.getY());
                    return true;
                }
                case MotionEvent.ACTION_MOVE:
                    if (dragMode != 0) applyTouch(e.getX(), e.getY());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragMode = 0;
                    if (getParent() != null)
                        getParent().requestDisallowInterceptTouchEvent(false);
                    performClick();
                    return true;
            }
            return super.onTouchEvent(e);
        }
        @Override public boolean performClick() { return super.performClick(); }
    }

    /** 自定义颜色弹窗：色轮 + 预览 + hex + 常用色点，应用后全 app 变色（搬 m3）。 */
    void showCustomColorDialog() {
        final float[] hsv = new float[3];
        Color.colorToHSV(appearancePrefs().getInt("seed_color", DEFAULT_SEED), hsv);
        final int[] current = {Color.HSVToColor(hsv)};
        final boolean[] syncing = {false};
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(t("自定义颜色"), 19, INK, true));
        final ColorPaletteView palette = new ColorPaletteView(hsv);
        card.addView(palette, lpM(-1, dp(280), 0, 8, 0, 16));
        LinearLayout mid = row();
        final View preview = new View(this) {
            final android.graphics.Paint paint =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                super.onDraw(c);
                paint.setColor(current[0]);
                c.drawRoundRect(0, 0, getWidth(), getHeight(), dp(14), dp(14), paint);
            }
        };
        mid.addView(preview, lpM(dp(64), dp(52), 0, 0, 12, 0));
        final EditText hex = new EditText(this);
        hex.setIncludeFontPadding(true);
        hex.setSingleLine(true);
        hex.setTextColor(INK);
        hex.setHintTextColor(SUB);
        hex.setHint("#RRGGBB");
        fontSize(hex, 16);
        hex.setBackground(round(CARD2, 16));
        hex.setPadding(dp(16), 0, dp(16), 0);
        hex.setGravity(Gravity.CENTER_VERTICAL);
        hex.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hex.setText(String.format("#%06X", current[0] & 0xFFFFFF));
        mid.addView(hex, new LinearLayout.LayoutParams(0, dp(52), 1));
        card.addView(mid, lp(-1, -2));
        Runnable syncFromHsv = () -> {
            current[0] = Color.HSVToColor(hsv);
            preview.invalidate();
            palette.invalidate();
            if (!syncing[0]) {
                syncing[0] = true;
                hex.setTextColor(INK);
                hex.setText(String.format("#%06X", current[0] & 0xFFFFFF));
                hex.setSelection(hex.getText().length());
                syncing[0] = false;
            }
        };
        palette.onChange = syncFromHsv;
        hex.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
            public void onTextChanged(CharSequence s, int a, int b, int n) { }
            public void afterTextChanged(Editable e) {
                if (syncing[0]) return;
                Integer parsed = parseHexColor(e.toString());
                if (parsed == null) {
                    hex.setTextColor(e.toString().trim().length() >= 7 ? DANGER : INK);
                    return;
                }
                hex.setTextColor(INK);
                current[0] = parsed;
                Color.colorToHSV(parsed, hsv);
                preview.invalidate();
                palette.invalidate();
            }
        });
        int[] common = {SEED_PRESETS[0], SEED_PRESETS[1], SEED_PRESETS[2],
                SEED_PRESETS[3], SEED_PRESETS[4], 0xFFF57C00, 0xFFC2185B, 0xFF455A64};
        LinearLayout dots = row();
        dots.setGravity(Gravity.CENTER);
        for (int col : common) {
            final int cc = col;
            View dot = new View(this) {
                final android.graphics.Paint paint =
                        new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(android.graphics.Canvas c) {
                    super.onDraw(c);
                    paint.setColor(cc);
                    c.drawCircle(getWidth() / 2f, getHeight() / 2f,
                            Math.min(getWidth(), getHeight()) / 2f - dp(2), paint);
                }
            };
            dot.setOnClickListener(v -> {
                Color.colorToHSV(cc, hsv);
                syncFromHsv.run();
            });
            dots.addView(dot, new LinearLayout.LayoutParams(0, dp(36), 1));
        }
        card.addView(dots, lpM(-1, -2, 0, 16, 0, 0));
        LinearLayout btns = row();
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        btns.addView(cancel, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView apply = pillButton(t("应用"), ACCENT, WHITE);
        apply.setOnClickListener(v -> {
            Integer parsed = parseHexColor(hex.getText().toString());
            if (parsed == null) {
                hex.setTextColor(DANGER);
                hex.requestFocus();
                return;
            }
            dismissConfirm();
            appearancePrefs().edit().putInt("seed_color", parsed)
                    .putBoolean("dynamic_color", false).apply();
            refreshAppearance(true);
        });
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(0, dp(52), 1.2f);
        applyLp.setMargins(dp(12), 0, 0, 0);
        btns.addView(apply, applyLp);
        card.addView(btns, lpM(-1, -2, 0, 18, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.CENTER;
        cp.setMargins(dp(28), dp(24), dp(28), dp(24));
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    Integer parseHexColor(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() != 6) return null;
        try { return 0xFF000000 | Integer.parseInt(s, 16); }
        catch (Throwable e) { return null; }
    }

    /** 解锁方式页：主密码登录 / 指纹解锁两个独立开关，选择权全给用户。
     *  唯一底线是至少保留一种：关最后一个会被阻止或自动恢复另一种。 */
    void unlockMethodPage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("解锁方式")));
        boolean pwOn = pwLoginEnabled();
        boolean bioOn = bioEnabled();
        String reason = bioUnavailableReason();
        unlockPwSwitch = new M3Switch(pwOn);
        unlockPwSwitch.setContentDescription(t("主密码登录"));
        unlockPwSwitch.listener = desired -> onPwLoginSwitch(desired);
        unlockPwSub = tv("", 13, SUB, false);
        c.addView(unlockSwitchRow(t("主密码登录"), unlockPwSub, unlockPwSwitch, true, null));
        unlockBioSwitch = new M3Switch(bioOn);
        unlockBioSwitch.setContentDescription(t("指纹解锁"));
        unlockBioSwitch.listener = desired -> onBioSwitch(desired);
        // 指纹不可用时开关不可拨（已开启的仍可关），原因写在副标题
        boolean bioOperable = reason.isEmpty() || bioOn;
        unlockBioSwitch.setEnabled(bioOperable);
        unlockBioSub = tv("", 13, SUB, false);
        c.addView(unlockSwitchRow(t("指纹解锁"), unlockBioSub, unlockBioSwitch, bioOperable,
                bioOperable ? null : v -> toast(reason)));
        refreshUnlockSubs();
        TextView note = tv(t("至少保留一种解锁方式。"), 13, SUB, false);
        c.addView(note, lpM(-2, -2, 4, 20, 4, 0));
        overlay(c);
    }

    void refreshUnlockSubs() {
        if (unlockPwSub != null)
            unlockPwSub.setText(pwLoginEnabled() ? t("解锁页可输主密码") : t("解锁页不显示主密码"));
        if (unlockBioSub != null) {
            String reason = bioUnavailableReason();
            unlockBioSub.setText(!reason.isEmpty() ? reason
                    : bioEnabled() ? t("解锁页自动弹指纹") : t("开启后解锁页自动弹指纹"));
        }
    }

    /** 主密码登录开关。返回 false=拨动被阻止，开关弹回原状态。 */
    boolean onPwLoginSwitch(boolean desired) {
        if (desired) {
            // 已在解锁后的设置里，直接开
            setPwLogin(true);
            refreshUnlockSubs();
            return true;
        }
        if (!bioEnabled()) {
            toast(bioUnavailableReason().isEmpty()
                    ? t("先开启指纹，才能关闭主密码登录")
                    : t("指纹不可用，无法关闭主密码登录"));
            return false;
        }
        confirmClosePwLogin();
        return false; // 确认后才真正关，开关先弹回
    }

    /** 指纹解锁开关。返回 false=拨动被阻止/转入开启流程，开关弹回原状态。 */
    boolean onBioSwitch(boolean desired) {
        if (desired) {
            String reason = bioUnavailableReason();
            if (!reason.isEmpty()) { toast(reason); return false; }
            enableBioPage(); // 验主密码→指纹框，成功后回本页开关为开
            return false;
        }
        boolean restored = disableBioRestoringPw();
        if (restored && unlockPwSwitch != null) unlockPwSwitch.setChecked(true, true);
        refreshUnlockSubs();
        toast(restored ? t("指纹已关闭，主密码登录已恢复") : t("已关闭指纹"));
        return true;
    }

    void confirmClosePwLogin() {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(t("关闭主密码登录？"), 19, INK, true));
        TextView body = tv(t("关后只能指纹解锁。指纹重录、传感器失效或换机后将无法解锁保险箱，")
                + t("数据可能找不回。"), 14, SUB, false);
        body.setLineSpacing(dp(4), 1f);
        card.addView(body, lpM(-1, -2, 0, 12, 0, 0));
        LinearLayout btns = row();
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        btns.addView(cancel, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView ok = pillButton(t("关闭"), DANGER_SOFT, DANGER);
        ok.setOnClickListener(v -> {
            dismissConfirm();
            setPwLogin(false);
            if (unlockPwSwitch != null) unlockPwSwitch.setChecked(false, true);
            refreshUnlockSubs();
            toast("主密码登录已关闭");
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(0, dp(52), 1);
        okLp.setMargins(dp(12), 0, 0, 0);
        btns.addView(ok, okLp);
        card.addView(btns, lpM(-1, -2, 0, 20, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.CENTER;
        cp.setMargins(dp(28), 0, dp(28), 0);
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    void dismissConfirm() {
        if (dialogTick != null) {
            handler.removeCallbacks(dialogTick);
            dialogTick = null;
        }
        if (confirmView != null) {
            root.removeView(confirmView);
            confirmView = null;
        }
    }

    View unlockSwitchRow(String title, TextView sub, M3Switch sw, boolean enabled,
            View.OnClickListener rowClick) {
        LinearLayout r = row();
        r.setBackground(round(CARD2, 24));
        r.setPadding(dp(20), dp(18), dp(20), dp(18));
        r.setAlpha(enabled ? 1f : 0.45f);
        LinearLayout texts = col();
        texts.addView(tv(title, 17, INK, true));
        texts.addView(sub);
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(sw, lp(dp(52), dp(32)));
        if (rowClick != null) r.setOnClickListener(rowClick);
        LinearLayout wrap = col();
        wrap.addView(r, lpM(-1, -2, 0, 10, 0, 0));
        return wrap;
    }

    /** M3 开关：点按切换、按住拖动跟手，松手过半落定。
     *  listener 返回 false 时弹回原状态（被阻止/需确认/转流程）。 */
    interface SwitchListener { boolean onChange(boolean desired); }

    class M3Switch extends View {
        final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        SwitchListener listener;
        boolean checked;
        float frac; // 0=关 1=开，滑块位置
        float downX, startFrac;
        boolean moved;
        ValueAnimator anim;

        M3Switch(boolean on) {
            super(MainActivity.this);
            checked = on;
            frac = on ? 1f : 0f;
            setClickable(true);
            setFocusable(true);
        }
        void setChecked(boolean on, boolean animate) {
            checked = on;
            if (animate) animateTo(on ? 1f : 0f);
            else { if (anim != null) anim.cancel(); frac = on ? 1f : 0f; invalidate(); }
        }
        SpringAnimation spring;
        final FloatValueHolder fracHolder = new FloatValueHolder(0f);
        void animateTo(float target) {
            if (animOn()) {
                if (anim != null) anim.cancel();
                fracHolder.setValue(frac);
                spring = springTo(spring, fracHolder, frac, target,
                        700f, 0.62f, 0.001f, (a, val, vel) -> {
                            frac = val;
                            invalidate();
                        });
                return;
            }
            if (spring != null) spring.cancel();
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(frac, target);
            anim.setDuration(180);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> { frac = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }
        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(dp(52), dp(32));
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            android.graphics.Paint p = paint;
            p.setColor(lerpColor(CARD, ACCENT, frac));
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(),
                    getHeight() / 2f, getHeight() / 2f, p);
            float cx = dp(16) + frac * dp(20);
            float r = dp(8) + frac * dp(3);
            p.setColor(lerpColor(SUB, WHITE, frac));
            canvas.drawCircle(cx, getHeight() / 2f, r, p);
        }
        int lerpColor(int a, int b, float t) {
            t = Math.max(0f, Math.min(1f, t));
            int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
            int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
            int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
            return Color.rgb(r, g, bl);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!isEnabled()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (getParent() != null)
                        getParent().requestDisallowInterceptTouchEvent(true);
                    if (anim != null) anim.cancel();
                    if (spring != null) spring.cancel();
                    downX = e.getX(); startFrac = frac; moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getX() - downX;
                    if (Math.abs(dx) > dp(4)) moved = true;
                    if (moved) {
                        frac = Math.max(0f, Math.min(1f, startFrac + dx / dp(20)));
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP: {
                    boolean desired = moved ? frac >= 0.5f : !checked;
                    if (desired == checked) {
                        animateTo(checked ? 1f : 0f);
                    } else if (listener == null || listener.onChange(desired)) {
                        checked = desired;
                        animateTo(desired ? 1f : 0f);
                    } else {
                        animateTo(checked ? 1f : 0f);
                    }
                    performClick();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    animateTo(checked ? 1f : 0f);
                    return true;
            }
            return super.onTouchEvent(e);
        }
        @Override public boolean performClick() { return super.performClick(); }
    }

    /** 开启指纹：先验主密码，再弹指纹框绑定本机密钥。 */
    void enableBioPage() {
        overlayBackAction = this::unlockMethodPage;
        LinearLayout c = col();
        LinearLayout head = overlayHeader(t("开启指纹"));
        head.getChildAt(0).setOnClickListener(v -> unlockMethodPage());
        c.addView(head);
        c.addView(tv(t("先输一次主密码确认，验证通过后弹指纹框开启。"), 14, SUB, false));
        EditText pw = field(c, t("主密码"), "", true);
        TextView btn = pillButton(t("验证并开启指纹"), ACCENT, WHITE);
        btn.setOnClickListener(v -> {
            String s = pw.getText().toString();
            if (s.isEmpty()) { toast("先输主密码"); return; }
            btn.setEnabled(false); btn.setText(t("验证中…"));
            new Thread(() -> {
                boolean ok = vault.verifyMaster(s.toCharArray());
                handler.post(() -> {
                    if (!ok) {
                        btn.setEnabled(true); btn.setText(t("验证并开启指纹"));
                        toast("主密码不正确");
                        return;
                    }
                    if (Build.VERSION.SDK_INT < 28) {
                        btn.setEnabled(true); btn.setText(t("验证并开启指纹"));
                        toast(bioUnavailableReason());
                        return;
                    }
                    Bio.enroll(this, s, bioThemeResId(), bioLogoBitmap(), new Bio.EnrollCallback() {
                        public void onSuccess(String iv, String ct) {
                            enableBioStored(iv, ct);
                            toast("指纹已开启");
                            unlockMethodPage();
                        }
                        public void onError(String msg, boolean cancelled) {
                            btn.setEnabled(true); btn.setText(t("验证并开启指纹"));
                            if (!cancelled) toast(msg);
                        }
                    });
                });
            }).start();
        });
        c.addView(btn, lpM(-1, dp(56), 0, 24, 0, 0));
        overlay(c);
    }

    void changeMasterPage() {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("修改主密码")));
        if (bioEnabled())
            c.addView(tv(t("改完会弹指纹同步更新；取消则关闭指纹。"), 13, SUB, false));
        EditText pw = field(c, t("新主密码"), "", true);
        EditText pw2 = field(c, t("再输一次"), "", true);
        TextView save = pillButton(t("保存"), ACCENT, WHITE);
        save.setOnClickListener(v -> {
            String s = pw.getText().toString();
            if (s.length() < 6) { toast("至少 6 位"); return; }
            if (!s.equals(pw2.getText().toString())) { toast("两次不一致"); return; }
            new Thread(() -> {
                try {
                    vault.changeMaster(s.toCharArray());
                    handler.post(() -> {
                        if (bioEnabled() && Build.VERSION.SDK_INT >= 28) {
                            // 指纹密文里是旧主密码，必须验指纹同步更新；取消则关指纹
                            Bio.enroll(this, s, bioThemeResId(), bioLogoBitmap(), new Bio.EnrollCallback() {
                                public void onSuccess(String iv, String ct) {
                                    enableBioStored(iv, ct);
                                    toast("已修改，指纹已同步");
                                    showMain();
                                }
                                public void onError(String msg, boolean cancelled) {
                                    boolean restored = disableBioRestoringPw();
                                    toast(restored
                                            ? t("已修改，指纹已关闭，主密码登录已恢复")
                                            : t("已修改，指纹已关闭，需重新开启"));
                                    showMain();
                                }
                            });
                        } else {
                            boolean restored = bioEnabled() && disableBioRestoringPw();
                            toast(restored ? t("已修改，主密码登录已恢复") : t("已修改"));
                            showMain();
                        }
                    });
                } catch (Exception e) {
                    handler.post(() -> toast("修改失败"));
                }
            }).start();
        });
        c.addView(save, lpM(-1, dp(56), 0, 24, 0, 0));
        overlay(c);
    }

    // ---------- 导入导出 ----------
    /** 导入按加密与否拆两入口：encrypted=true 只收加密备份
     *  （.keyo / Keyo-package.zip），false 只收明文 CSV/JSON。
     *  选择器 MIME 先分流，落盘后按内容 magic 再验一遍，
     *  选错类明确指路到另一入口，不混类导入。类别落偏好，
     *  选文件期间进程被回收回来仍认得。 */
    void pickFile(boolean encrypted) {
        cancelToast();
        appearancePrefs().edit()
                .putBoolean("pending_import_encrypted", encrypted)
                .apply();
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("*/*");
        it.putExtra(Intent.EXTRA_MIME_TYPES, encrypted
                ? new String[]{"application/zip",
                        "application/x-zip-compressed",
                        "multipart/x-zip",
                        "application/octet-stream"}
                : new String[]{"text/csv",
                        "text/comma-separated-values",
                        "application/json", "text/json",
                        "text/plain"});
        try {
            startActivityForResult(it, REQ_IMPORT);
        } catch (Exception e) { toast("打不开文件选择器"); }
    }

    /** 待落盘导出暂存私有目录：选保存位置期间进程被回收，
     *  回来仍能写完整文件，不写空文件冒充备份。落盘/取消即删。 */
    File pendingExportFile() {
        return new File(getFilesDir(), "pending-export.bin");
    }
    boolean stagePendingExport(byte[] data) {
        try (FileOutputStream out =
                new FileOutputStream(pendingExportFile())) {
            out.write(data);
            out.getFD().sync();
            appearancePrefs().edit()
                    .putInt("pending_export_count", pendingExportCount)
                    .putInt("pending_export_avatars",
                            pendingExportAvatarCount)
                    .apply();
            return true;
        } catch (Exception e) { return false; }
    }
    byte[] readStagedExport() {
        try {
            File f = pendingExportFile();
            if (!f.exists() || f.length() == 0) return null;
            return java.nio.file.Files.readAllBytes(f.toPath());
        } catch (Exception e) { return null; }
    }
    void stagePendingExportCounts() {
        appearancePrefs().edit()
                .putInt("pending_export_count", pendingExportCount)
                .putInt("pending_export_avatars",
                        pendingExportAvatarCount)
                .apply();
    }
    void clearStagedExport() {
        pendingExportData = null;
        pendingExport = "";
        try { pendingExportFile().delete(); } catch (Exception ignored) { }
    }

    void exportFile(String kind) {
        // 加密类入口：开关开（用户手动打开）才出现，先验凭证，
        // 加密成 .keyo 容器再选保存位置，绝不先写明文
        if (exportEncryptOn()) { exportPasswordPage(kind); return; }
        exportPlainFile(kind);
    }

    /** 不加密类入口：产物恒明文，不受导出加密开关影响。 */
    void exportPlainFile(String kind) {
        // 明文 JSON 带齐头像+资料，缺文件可跳过继续；明文 CSV
        // 纯文本不带头像（设置行已注明），不查头像文件
        if ("json".equals(kind))
            checkExportAvatars(false, () -> doPlainExport(kind));
        else doPlainExport(kind);
    }

    void doPlainExport(String kind) {
        try {
            // 明文导出绝不包含系统凭证记录，否则凭证直接泄露
            pendingExport = "csv".equals(kind)
                    ? toCsv(false) : toBitwardenJson(false);
            int expect = ExportPayload.total(
                    ExportPayload.counts(vault.items, false));
            int expectAvatars = "json".equals(kind)
                    ? ExportPayload.avatarCountAvailable(vault.items,
                            false, avatarProvider(), exportProfile())
                    : 0;
            int actual = ExportPayload.payloadCount(kind,
                    pendingExport);
            if (actual != expect) {
                toast(t("导出失败：条数不一致，应导出 ") + expect
                        + t(" 条，载荷 ") + actual);
                return;
            }
            int actualAvatars = ExportPayload.payloadAvatarCount(
                    kind, pendingExport);
            if (actualAvatars != expectAvatars) {
                toast(t("导出失败：头像数不一致，应导出 ")
                        + expectAvatars + t(" 个，载荷 ")
                        + actualAvatars);
                return;
            }
            pendingExportCount = expect;
            pendingExportAvatarCount = expectAvatars;
            pendingExportData = pendingExport
                    .getBytes(StandardCharsets.UTF_8);
            if (!stagePendingExport(pendingExportData)) {
                toast(t("导出失败：暂存文件写不进去")); return;
            }
        } catch (Exception e) {
            toast(t("导出失败：") + exportErrorText(e)); return;
        }
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("csv".equals(kind) ? "text/csv" : "application/json");
        it.putExtra(Intent.EXTRA_TITLE,
                "csv".equals(kind) ? "keyo.csv" : "keyo-bitwarden.json");
        try {
            startActivityForResult(it, REQ_EXPORT);
        } catch (Exception e) {
            clearStagedExport();
            toast(t("导出失败：打不开保存位置选择器"));
        }
    }

    /** 配置计数读取：旧配置类型变化给默认值，不拖垮导出。 */
    int safeIntPref(String key) {
        try { return appearancePrefs().getInt(key, 0); }
        catch (Exception e) { return 0; }
    }

    /** 导出异常转人话：带具体原因，不许只弹「导出失败」。 */
    String exportErrorText(Exception e) {
        String m = e == null ? null : e.getMessage();
        return m != null && !m.trim().isEmpty() ? m
                : e == null ? "" : e.getClass().getSimpleName();
    }

    /** 隐藏凭证板块（子页与导出页共用）：凭证只有随机生成一条
     *  路，默认隐藏，只在这里显示管理。密码默认遮罩圆点不回显，
     *  小眼睛点开明文、再点隐藏，离开页面重建即恢复遮罩；
     *  锁定不可编辑；已有凭证不给随机生成，清除后才出现生成凭证。 */
    View credentialSection(String returnKind, Runnable onChange) {
        LinearLayout card = col();
        card.setBackground(round(CARD2, 20));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        Vault.Item cred = ExportRecord.findCredentialRecord(vault.items);
        boolean current = cred != null
                && cred.id.equals(vault.exportRecordId);
        card.addView(tv(t("隐藏凭证"), 16, INK, true));
        if (cred == null) {
            card.addView(tv(t("生成一条凭证，只在设置里显示，导出加密、导入自动解密都认它。"),
                    13, SUB, false), lpM(-2, -2, 0, 4, 0, 0));
            TextView gen = pillButton(t("生成凭证"),
                    ACCENT_SOFT, ACCENT);
            gen.setMinimumHeight(dp(48));
            gen.setOnClickListener(v -> {
                Vault.Item made = ExportRecord
                        .createCredentialRecord(vault.items,
                                PasswordGen.generateStrong(
                                        secureRandom, 20));
                touchNewItem(made);
                setExportRecord(made.id, ExportRecord.SOURCE_RANDOM);
                pageCache[0] = null;
                onChange.run();
            });
            card.addView(gen, lpM(-1, dp(48), 0, 12, 0, 0));
            return card;
        }
        card.addView(tv(current
                ? t("当前凭证 · 导入自动解密")
                : t("已有凭证记录，未设为当前凭证"),
                13, SUB, false), lpM(-2, -2, 0, 4, 0, 0));
        // 凭证密码锁定不可编辑，默认遮罩，小眼睛切换明文
        FrameLayout box = new FrameLayout(this);
        box.setBackground(round(CARD, 16));
        EditText pw = input("", true);
        pw.setText(cred.pass);
        pw.setBackground(null);
        pw.setPadding(dp(16), 0, dp(TrailingIcons.textPaddingDp(2)), 0);
        pw.setKeyListener(null);
        pw.setFocusable(false);
        pw.setFocusableInTouchMode(false);
        pw.setCursorVisible(false);
        pw.setLongClickable(false);
        box.addView(pw, new FrameLayout.LayoutParams(-1, -1));
        ImageView cp = copyButton(t("复制导出密码"),
                () -> cred.pass, "password");
        addTrailing(box, cp, 0);
        addTrailing(box, eyeToggle(pw), 1);
        card.addView(box, lpM(-1, dp(54), 0, 12, 0, 0));
        card.addView(tv(t("清除后旧导出文件不再自动解密，可先复制留底。"),
                13, DANGER, false), lpM(-2, -2, 0, 10, 0, 0));
        LinearLayout btns = row();
        if (!current) {
            TextView use = pillButton(t("设为凭证"),
                    ACCENT_SOFT, ACCENT);
            use.setMinimumHeight(dp(48));
            use.setOnClickListener(v -> {
                setExportRecord(cred.id, ExportRecord.SOURCE_RANDOM);
                onChange.run();
            });
            btns.addView(use, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        // 已有凭证不给随机生成/刷新：清除（删凭证记录）后
        // 进入无凭证状态，才出现「生成凭证」
        TextView clear = pillButton(t("清除凭证"), CARD, SUB);
        clear.setMinimumHeight(dp(48));
        clear.setOnClickListener(v -> {
            deleteItemRecord(cred);
            setExportRecord("", "");
            pageCache[0] = null;
            onChange.run();
        });
        LinearLayout.LayoutParams clearLp =
                new LinearLayout.LayoutParams(0, dp(48), 1);
        if (!current) clearLp.setMargins(dp(10), 0, 0, 0);
        btns.addView(clear, clearLp);
        card.addView(btns, lpM(-1, dp(48), 0, 12, 0, 0));
        return card;
    }

    /** 导出加密页：一证永证，随机生成隐藏凭证。
     *  无凭证不许加密导出，先引导生成。导出用当前凭证
     *  密码加密，下次导入凭同一凭证自动解密。
     *  kind=package 为恢复包：产物 Keyo-package.zip 内含
     *  .keyo + key，清空数据后靠 key 解密恢复；包内 key
     *  等同密码，导出前明确警告、用户确认才导出。 */
    void exportPasswordPage(String kind) {
        boolean recovery = "package".equals(kind);
        overlayBackAction = null;
        boolean wasStale = clearStaleExportRecord();
        LinearLayout c = col();
        c.addView(overlayHeader(t(recovery ? "导出恢复包" : "导出加密")));
        c.addView(tv(t(recovery
                ? "Keyo-package.zip 内含加密备份与 key，清空数据后导入自动恢复。"
                : "一证永证——随机生成隐藏凭证，导出加密、导入自动解密都认它。"),
                14, SUB, false));
        if (recovery) {
            TextView warn = tv(t("警告：包内 key 等同密码，拿到包就能解密全部数据。妥善保管，不要发群、不要发给任何人。"),
                    13, DANGER, false);
            warn.setLineSpacing(dp(4), 1f);
            c.addView(warn, lpM(-1, -2, 4, 10, 4, 0));
        }
        if (wasStale)
            c.addView(tv(t("凭证已失效，请重新生成。"), 13, DANGER,
                    false), lpM(-2, -2, 4, 10, 0, 0));
        c.addView(credentialSection(kind, () -> exportPasswordPage(kind)),
                lpM(-1, -2, 0, 16, 0, 0));
        c.addView(tv(exportCountSummary(true), 13, SUB, false),
                lpM(-2, -2, 4, 14, 4, 0));
        TextView error = tv("", 13, DANGER, false);
        error.setVisibility(View.GONE);
        c.addView(error, lpM(-2, -2, 4, 10, 0, 0));
        TextView btn = pillButton(t("继续导出"), ACCENT, WHITE);
        btn.setOnClickListener(v -> {
            Runnable proceed = () -> checkExportAvatars(true,
                    () -> startEncryptedExport(kind, btn, error));
            if (recovery) recoveryExportWarn(proceed);
            else proceed.run();
        });
        c.addView(btn, lpM(-1, dp(56), 0, 24, 0, 0));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> showMain());
        c.addView(cancel, lpM(-1, dp(52), 0, 12, 0, 0));
        overlay(c);
    }

    /** 恢复包导出警告确认：包内 key 等同密码，用户确认才导出。 */
    void recoveryExportWarn(Runnable proceed) {
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(t("导出恢复包？"), 19, INK, true));
        TextView body = tv(t("包内 key 等同密码，拿到 Keyo-package.zip 就能解密全部数据。妥善保管，不要发群、不要发给任何人。"),
                14, SUB, false);
        body.setLineSpacing(dp(4), 1f);
        card.addView(body, lpM(-1, -2, 0, 12, 0, 0));
        LinearLayout btns = row();
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        btns.addView(cancel, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView ok = pillButton(t("确认导出"), ACCENT, WHITE);
        ok.setOnClickListener(v -> {
            dismissConfirm();
            proceed.run();
        });
        LinearLayout.LayoutParams okLp =
                new LinearLayout.LayoutParams(0, dp(52), 1);
        okLp.setMargins(dp(12), 0, 0, 0);
        btns.addView(ok, okLp);
        card.addView(btns, lpM(-1, -2, 0, 20, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.CENTER;
        cp.setMargins(dp(28), 0, dp(28), 0);
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    void startEncryptedExport(String kind, TextView btn,
            TextView error) {
            Vault.Item cur = selectedExportRecord();
            if (!ExportRecord.usable(cur)) {
                error.setText(exportRecordState() == ExportRecord.WEAK
                        ? t("凭证密码至少 8 位，请清除后重新生成")
                        : t("先生成凭证"));
                error.setVisibility(View.VISIBLE);
                return;
            }
            error.setVisibility(View.GONE);
            btn.setEnabled(false);
            btn.setText(t("加密中…"));
            boolean recovery = "package".equals(kind);
            String payloadKind = recovery ? "json" : kind;
            char[] password = cur.pass.toCharArray();
            File packDir = new File(getFilesDir(), "export-pack-tmp");
            new Thread(() -> {
                try {
                    // v4 二进制打包：条目文字引用头像哈希，头像独立
                    // 二进制文件去重；边打包边分块加密写暂存文件，
                    // 不整包塞内存。内层包含凭证记录，导入恢复后
                    // 可自动解密
                    ExportPack.deleteTree(packDir);
                    ExportPack.AvatarCollector collector =
                            new ExportPack.AvatarCollector(packDir);
                    String plain = "csv".equals(kind)
                            ? ExportPayload.toCsvPacked(vault.items,
                                    vault.folders, true,
                                    avatarProvider(), exportProfile(),
                                    collector)
                            : ExportPayload.toJsonPacked(vault.items,
                                    vault.folders, true,
                                    vault.exportRecordId,
                                    vault.exportRecordSource,
                                    avatarProvider(), exportProfile(),
                                    collector);
                    int expect = ExportPayload.total(ExportPayload
                            .counts(vault.items, true));
                    int expectAvatars = ExportPayload
                            .avatarCountAvailable(vault.items, true,
                                    avatarProvider(), exportProfile());
                    int actual = ExportPayload.payloadCount(payloadKind,
                            plain);
                    if (actual != expect)
                        throw new Exception(t("条数不一致，应导出 ")
                                + expect + t(" 条，载荷 ") + actual);
                    int actualAvatars = ExportPayload
                            .payloadAvatarCount(payloadKind, plain);
                    if (actualAvatars != expectAvatars)
                        throw new Exception(t("头像数不一致，应导出 ")
                                + expectAvatars + t(" 个，载荷 ")
                                + actualAvatars);
                    if (collector.refs != expectAvatars)
                        throw new Exception(t("头像数不一致，应导出 ")
                                + expectAvatars + t(" 个，载荷 ")
                                + collector.refs);
                    pendingExportCount = expect;
                    pendingExportAvatarCount = expectAvatars;
                    stagePendingExportCounts();
                    String stamp = new java.text.SimpleDateFormat(
                            "yyyyMMdd-HHmm", java.util.Locale.US)
                            .format(new java.util.Date());
                    try (FileOutputStream fos = new FileOutputStream(
                            pendingExportFile())) {
                        if (recovery) {
                            // 恢复包：zip 内 .keyo 边分块加密边写
                            // 条目 + key 凭证文本，流式打包写暂存；
                            // key 不进日志，警告确认已在导出前完成
                            ExportPackage.writeRecoveryPackage(fos,
                                    "keyo-json-" + stamp + ".keyo",
                                    password, zipOut -> {
                                        OutputStream enc = ExportCrypto
                                                .encryptingStream(zipOut,
                                                        password);
                                        ExportPack.writePack(enc,
                                                payloadKind,
                                                plain.getBytes(
                                                        StandardCharsets.UTF_8),
                                                collector.files);
                                        enc.close();
                                    });
                        } else {
                            OutputStream enc = ExportCrypto
                                    .encryptingStream(fos, password);
                            ExportPack.writePack(enc, payloadKind,
                                    plain.getBytes(
                                            StandardCharsets.UTF_8),
                                    collector.files);
                            enc.close();
                        }
                        fos.getFD().sync();
                    } catch (Exception e) {
                        throw new Exception(t("暂存文件写不进去：")
                                + exportErrorText(e));
                    }
                    handler.post(() -> {
                        pendingExportData = null;
                        pendingExport = "";
                        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        it.addCategory(Intent.CATEGORY_OPENABLE);
                        it.setType(recovery ? "application/zip"
                                : "application/octet-stream");
                        it.putExtra(Intent.EXTRA_TITLE, recovery
                                ? ExportPackage.PACKAGE_NAME
                                : "keyo-" + kind + "-" + stamp + ".keyo");
                        try {
                            startActivityForResult(it, REQ_EXPORT);
                            showMain();
                        } catch (Exception e) {
                            clearStagedExport();
                            toast(t("导出失败：打不开保存位置选择器"));
                            showMain();
                        }
                    });
                } catch (Exception e) {
                    handler.post(() -> {
                        btn.setEnabled(true);
                        btn.setText(t("继续导出"));
                        toast(t("导出失败：") + exportErrorText(e));
                    });
                } finally {
                    java.util.Arrays.fill(password, '\0');
                    ExportPack.deleteTree(packDir);
                }
            }).start();
    }

    /** 导入加密备份输密码页：开关关着也能导入，恢复不被开关拦。
     *  密码错/篡改/截断明确提示且不改现有数据，取消无残留提示。 */
    void importPasswordPage(byte[] data) {
        importPasswordPage(data, null);
    }

    void importPasswordPage(byte[] data, File packFile) {
        importPasswordPage(data, packFile, null);
    }

    /** packFile 非空为 v4 二进制打包文件，流式解密解包；
     *  data 非空为旧版 v1-v3 容器字节。取消删暂存文件。
     *  notice 非空为进页先明示的原因（如 zip 内 key 不匹配，
     *  转手动输密码兜底）。 */
    void importPasswordPage(byte[] data, File packFile,
            String notice) {
        overlayBackAction = null;
        LinearLayout c = col();
        c.addView(overlayHeader(t("导入加密备份")));
        c.addView(tv(t("输入导出时设置的密码。"), 14, SUB, false));
        EditText pw = field(c, t("导出密码"), "", true);
        TextView error = tv(notice == null ? "" : notice,
                13, DANGER, false);
        error.setVisibility(notice == null
                ? View.GONE : View.VISIBLE);
        c.addView(error, lpM(-2, -2, 4, 10, 0, 0));
        TextView btn = pillButton(t("解密并导入"), ACCENT, WHITE);
        btn.setOnClickListener(v -> {
            String s = pw.getText().toString();
            if (s.isEmpty()) {
                error.setText(t("先输导出密码"));
                error.setVisibility(View.VISIBLE);
                pw.requestFocus();
                return;
            }
            error.setVisibility(View.GONE);
            btn.setEnabled(false);
            btn.setText(t("解密中…"));
            char[] password = s.toCharArray();
            new Thread(() -> {
                try {
                    final UnpackedImport unpacked = packFile != null
                            ? unpackPack(packFile, password) : null;
                    final String text = unpacked != null ? unpacked.text
                            : new String(ExportCrypto.decrypt(data,
                                    password).payload,
                                    StandardCharsets.UTF_8);
                    handler.post(() -> {
                        try {
                            int added = unpacked != null
                                    ? importUnpacked(unpacked)
                                    : importText(text);
                            if (packFile != null) packFile.delete();
                            toast(importResultText(added));
                        } catch (Exception e) {
                            toast(t("导入失败：") + e.getMessage());
                        }
                        showMain();
                        renderPage();
                    });
                } catch (Exception e) {
                    handler.post(() -> {
                        btn.setEnabled(true);
                        btn.setText(t("解密并导入"));
                        error.setText(t("密码不对，或文件已损坏"));
                        error.setVisibility(View.VISIBLE);
                        pw.requestFocus();
                    });
                } finally {
                    java.util.Arrays.fill(password, '\0');
                }
            }).start();
        });
        c.addView(btn, lpM(-1, dp(56), 0, 24, 0, 0));
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> {
            if (packFile != null) packFile.delete();
            showMain();
        });
        c.addView(cancel, lpM(-1, dp(52), 0, 12, 0, 0));
        overlay(c);
        pw.post(pw::requestFocus);
    }

    /** v4 解包结果：条目文字 + 头像文件映射，导入后删临时目录。 */
    static final class UnpackedImport {
        final ExportPack.Result result;
        final File dir;
        final String text;
        UnpackedImport(ExportPack.Result r, File d, String t) {
            result = r; dir = d; text = t;
        }
    }

    /** 流式解密解包 v4：密码错/篡改/截断在此抛错，
     *  尚未 importText，现有数据不动。 */
    UnpackedImport unpackPack(File packFile, char[] password)
            throws Exception {
        File dir = new File(getFilesDir(), "import-pack-tmp");
        ExportPack.deleteTree(dir);
        try (InputStream in = ExportCrypto.decryptingStream(
                new FileInputStream(packFile), password)) {
            ExportPack.Result r = ExportPack.readPack(in, dir);
            String text = new String(java.nio.file.Files
                    .readAllBytes(r.dataFile.toPath()),
                    StandardCharsets.UTF_8);
            return new UnpackedImport(r, dir, text);
        } catch (Exception e) {
            ExportPack.deleteTree(dir);
            throw e;
        }
    }

    int importUnpacked(UnpackedImport u) throws Exception {
        importAvatarFiles = u.result.avatars;
        try {
            return importText(u.text);
        } finally {
            importAvatarFiles = null;
            ExportPack.deleteTree(u.dir);
        }
    }

    /** 载荷生成统一走 ExportPayload（纯逻辑可测）：login/totp/
     *  card/文件夹全装，隐藏凭证仅加密导出带。 */
    /** 头像字节按记录里保存时自动记录的路径取（用户选图保存
     *  时 i.avatar 已写入文件名，用户无感不填路径）。 */
    /** 头像打包限尺寸：最长边 256、JPEG 压缩、单头像上限 64KB。
     *  保存时本就是 256 方图，旧大图/异常文件导出前降采样，
     *  超限只缩图不丢条目；缩不了回原字节不卡导出。 */
    byte[] shrinkAvatarBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return bytes;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length,
                    bounds);
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            if (longest <= 256 && bytes.length <= 65536) return bytes;
            Bitmap src = BitmapFactory.decodeByteArray(bytes, 0,
                    bytes.length);
            if (src == null) return bytes;
            int side = Math.min(256, Math.max(src.getWidth(),
                    src.getHeight()));
            float scale = side / (float) Math.max(src.getWidth(),
                    src.getHeight());
            Bitmap scaled = Bitmap.createScaledBitmap(src,
                    Math.max(1, Math.round(src.getWidth() * scale)),
                    Math.max(1, Math.round(src.getHeight() * scale)),
                    true);
            int[] qualities = {80, 65, 50};
            byte[] out = bytes;
            for (int q : qualities) {
                java.io.ByteArrayOutputStream buf =
                        new java.io.ByteArrayOutputStream();
                scaled.compress(Bitmap.CompressFormat.JPEG, q, buf);
                out = buf.toByteArray();
                if (out.length <= 65536) break;
            }
            return out.length < bytes.length ? out : bytes;
        } catch (Exception e) { return bytes; }
    }

    ExportPayload.AvatarProvider avatarProvider() {
        return i -> {
            try {
                File f = itemAvatarFile(i);
                return i.avatar != null && !i.avatar.isEmpty()
                        && f.exists()
                        ? shrinkAvatarBytes(java.nio.file.Files
                                .readAllBytes(f.toPath()))
                        : null;
            } catch (Exception e) { return null; }
        };
    }

    ExportPayload.Profile exportProfile() {
        byte[] bytes = null;
        try {
            File f = avatarFile();
            if (f.exists())
                bytes = shrinkAvatarBytes(java.nio.file.Files
                        .readAllBytes(f.toPath()));
        } catch (Exception e) { bytes = null; }
        return new ExportPayload.Profile(profileNameRaw(), bytes);
    }

    /** 头像一致性门：记录引用在但文件丢了，点名哪条并给选择——
     *  跳过这些头像继续导出（条目照常），或取消，不一刀切卡死。 */
    void checkExportAvatars(boolean includeCredential,
            Runnable proceed) {
        java.util.List<String> missing = ExportPayload.missingAvatars(
                vault.items, includeCredential, avatarProvider(),
                exportProfile(), avatarFile().exists());
        if (missing.isEmpty()) { proceed.run(); return; }
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x66000000);
        LinearLayout card = col();
        card.setBackground(round(SURFACE, 28));
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        card.addView(tv(t("头像文件缺失"), 19, INK, true));
        StringBuilder names = new StringBuilder();
        for (String name : missing) {
            if (names.length() > 0) names.append("、");
            names.append(name == null || name.isEmpty()
                    ? t("未命名") : name);
        }
        TextView body = tv(names + "\n"
                + t("跳过这些头像继续导出？条目本身照常导出。"),
                14, SUB, false);
        body.setLineSpacing(dp(4), 1f);
        card.addView(body, lpM(-1, -2, 0, 12, 0, 0));
        LinearLayout btns = row();
        TextView cancel = pillButton(t("取消"), CARD2, SUB);
        cancel.setOnClickListener(v -> dismissConfirm());
        btns.addView(cancel, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView skip = pillButton(t("跳过继续"), ACCENT, WHITE);
        skip.setOnClickListener(v -> {
            dismissConfirm();
            proceed.run();
        });
        LinearLayout.LayoutParams skipLp =
                new LinearLayout.LayoutParams(0, dp(52), 1);
        skipLp.setMargins(dp(12), 0, 0, 0);
        btns.addView(skip, skipLp);
        card.addView(btns, lpM(-1, -2, 0, 20, 0, 0));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2);
        cp.gravity = Gravity.CENTER;
        cp.setMargins(dp(28), 0, dp(28), 0);
        dim.addView(card, cp);
        dim.setOnClickListener(v -> dismissConfirm());
        card.setOnClickListener(v -> { });
        confirmView = dim;
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    String toCsv(boolean includeCredential) {
        // 加密 CSV 内层带头像+资料；明文 CSV 纯文本不带
        return ExportPayload.toCsv(vault.items, vault.folders,
                includeCredential, avatarProvider(), exportProfile(),
                includeCredential);
    }

    String toBitwardenJson(boolean includeCredential) throws Exception {
        // 明文/加密 JSON 都带齐条目头像+资料头像名称
        return ExportPayload.toJson(vault.items, vault.folders,
                includeCredential, vault.exportRecordId,
                vault.exportRecordSource, avatarProvider(),
                exportProfile());
    }

    /** 导出条数说明：导出前让用户看见装了多少条，不静默空备份。
     *  附预估文件大小：头像按限尺寸后字节并按哈希去重（v4 二进制
     *  打包共用头像只存一份）、文本按压缩约三成估。 */
    String exportCountSummary(boolean includeCredential) {
        int[] c = ExportPayload.counts(vault.items, includeCredential);
        return t("将导出 ") + ExportPayload.total(c) + t(" 条")
                + " · " + t("头像 ")
                + ExportPayload.avatarCountAvailable(vault.items,
                        includeCredential, avatarProvider(),
                        exportProfile()) + t(" 个")
                + "（" + t("密码") + c[0] + " · " + t("验证") + c[1]
                + " · " + t("卡包") + c[2]
                + " · " + t("通行密钥") + (c.length > 4 ? c[4] : 0)
                + "）"
                + " · " + t("预估约 ")
                + formatBytes(estimateExportBytes(includeCredential));
    }

    long estimateExportBytes(boolean includeCredential) {
        long avatarBytes = 0, textBytes = 512;
        java.util.Set<String> seenAvatars = new java.util.HashSet<>();
        ExportPayload.AvatarProvider provider = avatarProvider();
        for (Vault.Item i : vault.items) {
            if (i.deleted) continue;
            if (!includeCredential
                    && ExportRecord.isHiddenCredential(i)) continue;
            textBytes += len(i.title) + len(i.user) + len(i.pass)
                    + len(i.url) + len(i.totp) + len(i.phone)
                    + len(i.passkeyCredentialId) + len(i.passkeyPrivateKey)
                    + len(i.passkeyPublicKey) + len(i.noteText()) + 160;
            if (i.avatar != null && !i.avatar.isEmpty()) {
                byte[] b = provider.avatarBytes(i);
                if (b != null) avatarBytes += dedupAvatarBytes(b,
                        seenAvatars);
            }
        }
        ExportPayload.Profile profile = exportProfile();
        if (profile.avatar != null)
            avatarBytes += dedupAvatarBytes(profile.avatar,
                    seenAvatars);
        // 头像 JPEG 二进制原样存（去重后），文本压缩约三成
        return avatarBytes + textBytes / 3 + 256;
    }

    long dedupAvatarBytes(byte[] b, java.util.Set<String> seen) {
        try {
            return seen.add(ExportPack.sha256Hex(b)) ? b.length : 0;
        } catch (Exception e) { return b.length; }
    }

    static int len(String s) { return s == null ? 0 : s.length() * 2; }

    String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024)
            return Math.max(1, Math.round(bytes / 1024.0)) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB",
                bytes / 1048576.0);
    }

    List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQ) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"'); i++;
                    } else inQ = false;
                } else cell.append(ch);
            } else if (ch == '"') inQ = true;
            else if (ch == ',') { row.add(cell.toString()); cell.setLength(0); }
            else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString()); cell.setLength(0);
                rows.add(row); row = new ArrayList<>();
            } else cell.append(ch);
        }
        if (cell.length() > 0 || !row.isEmpty()) { row.add(cell.toString()); rows.add(row); }
        return rows;
    }

    /** 导入认领凭证：系统凭证记录导入后仍隐藏；本机无可用凭证
     *  （或同 id）时自动设为当前凭证，已有可用凭证不被覆盖。 */
    void adoptImportedCredential(Vault.Item candidate, String source) {
        if (candidate == null) return;
        if (ExportRecord.isCredentialRecord(candidate)) {
            candidate.systemCredential = true;
            if (ExportRecord.shouldAdoptImported(vault.items,
                    vault.exportRecordId, candidate))
                setExportRecord(candidate.id, ExportRecord.SOURCE_RANDOM);
        } else if (ExportRecord.SOURCE_PICKED.equals(source)
                && ExportRecord.state(vault.items, vault.exportRecordId)
                        != ExportRecord.OK) {
            // 旧版选中记录导入：复制密码进隐藏凭证，原记录照常显示
            Vault.Item cred = ExportRecord.migratePickedCredential(
                    vault.items, candidate.id);
            if (cred != null) {
                touchItem(cred);
                setExportRecord(cred.id, ExportRecord.SOURCE_RANDOM);
            }
        }
    }

    String boundTotpSecret(Vault.Item i) {
        if (i == null || i.totpBindId == null
                || i.totpBindId.isEmpty()) return "";
        Vault.Item bound = findItemById(i.totpBindId);
        return bound == null || bound.deleted ? ""
                : Totp.parse(bound.totp).secret;
    }

    ImportDedupe.Index importIndex() {
        ImportDedupe.Index index = new ImportDedupe.Index();
        for (Vault.Item i : vault.items)
            index.add(i, boundTotpSecret(i));
        return index;
    }

    /** 可见重复合并：补齐/并集，较新备份覆盖；有变化才 touch，
     *  完全相同重复导入幂等。返回实际保留条目。 */
    Vault.Item mergeImportedDuplicate(Vault.Item dup, Vault.Item src,
            long srcUpdatedAt, String avatar) {
        boolean changed = ImportDedupe.merge(dup, src,
                srcUpdatedAt > dup.updatedAt);
        if (attachImportedAvatar(dup, avatar)) changed = true;
        if (changed) {
            touchItem(dup);
            lastImportUpdated++;
        }
        lastImportDuplicates++;
        return dup;
    }

    String importResultText(int added) {
        if (added > 0 || lastImportUpdated > 0
                || lastImportAvatars > 0) {
            StringBuilder sb = new StringBuilder();
            if (added > 0) sb.append(t("导入 ")).append(added)
                    .append(t(" 条"));
            if (lastImportUpdated > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(t("更新 ")).append(lastImportUpdated)
                        .append(t(" 条"));
            }
            if (lastImportDuplicates > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(t("重复 ")).append(lastImportDuplicates)
                        .append(t(" 条"));
            }
            if (sb.length() == 0) sb.append(t("导入 0 条"));
            return sb.toString() + importAvatarSuffix();
        }
        if (lastImportTotal > 0)
            return t("文件含 ") + lastImportTotal + t(" 条，均已存在");
        return t("没有新条目，或格式不对");
    }

    /** 导入撞上墓碑：复活原记录并更新为备份内容，计新增。
     *  删掉后靠备份恢复是正道，不能被去重静默吞掉。 */
    void resurrectItem(Vault.Item dst, Vault.Item src) {
        dst.type = src.type; dst.title = src.title; dst.user = src.user;
        dst.phone = src.phone; dst.pass = src.pass; dst.url = src.url;
        dst.totp = src.totp; dst.fav = src.fav;
        dst.folderId = src.folderId; dst.totpBindId = src.totpBindId;
        dst.systemCredential = src.systemCredential;
        dst.passkeyCredentialId = src.passkeyCredentialId;
        dst.passkeyRpId = src.passkeyRpId;
        dst.passkeyUserId = src.passkeyUserId;
        dst.passkeyDisplayName = src.passkeyDisplayName;
        dst.passkeyPrivateKey = src.passkeyPrivateKey;
        dst.passkeyPublicKey = src.passkeyPublicKey;
        dst.passkeyCounter = src.passkeyCounter;
        dst.passkeyAlgorithm = src.passkeyAlgorithm;
        dst.passkeyBackupEligible = src.passkeyBackupEligible;
        dst.passkeyBackupState = src.passkeyBackupState;
        dst.notes.clear(); dst.notes.addAll(src.notes);
        dst.syncNote();
        if (!src.avatar.isEmpty()) dst.avatar = src.avatar;
        dst.deleted = false;
        touchItem(dst);
    }

    Vault.Item findTotpBySecret(String secret, boolean deleted) {
        for (Vault.Item i : vault.items)
            if (i.deleted == deleted && !i.totp.isEmpty()
                    && secret.equals(Totp.parse(i.totp).secret))
                return i;
        return null;
    }


    // ---------- 导入头像挂回（按记录 id 对应原位置） ----------
    byte[] decodeAvatarB64(String b64) {
        if (b64 == null || b64.trim().isEmpty()) return null;
        try {
            byte[] bytes = java.util.Base64.getDecoder()
                    .decode(b64.trim());
            if (bytes.length < 4 || bytes.length > 2 * 1024 * 1024
                    || (bytes[0] & 0xff) != 0xff
                    || (bytes[1] & 0xff) != 0xd8) return null;
            return bytes;
        } catch (Exception e) { return null; }
    }
    /** 头像写回私有目录，记录路径重新指向恢复文件；本机已有
     *  头像文件时保留本机，不静默覆盖丢失。 */
    /** 头像字段解析：v4 的 sha256 引用查解包文件，
     *  旧版/明文 JSON 的 base64 照常解。 */
    byte[] decodeAvatarValue(String v) {
        if (ExportPack.isRef(v)) {
            File f = importAvatarFiles == null ? null
                    : importAvatarFiles.get(ExportPack.refHash(v));
            if (f == null || !f.exists()) return null;
            try {
                byte[] bytes = java.nio.file.Files
                        .readAllBytes(f.toPath());
                if (bytes.length < 4
                        || bytes.length > 2 * 1024 * 1024
                        || (bytes[0] & 0xff) != 0xff
                        || (bytes[1] & 0xff) != 0xd8) return null;
                return bytes;
            } catch (Exception e) { return null; }
        }
        return decodeAvatarB64(v);
    }
    boolean attachImportedAvatar(Vault.Item target, String b64) {
        byte[] bytes = decodeAvatarValue(b64);
        if (target == null || bytes == null) return false;
        File existing = itemAvatarFile(target);
        if (target.avatar != null && !target.avatar.isEmpty()
                && existing.exists() && existing.length() > 0)
            return false;
        try {
            if (target.avatar == null || target.avatar.isEmpty()
                    || !SyncCore.isSafeAvatarName(target.avatar))
                target.avatar = target.id + ".jpg";
            File dest = itemAvatarFile(target);
            if (dest.getParentFile() != null)
                dest.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(dest)) {
                out.write(bytes);
            }
            entryAvatarCache.remove(target.id);
            entryAvatarStamps.remove(target.id);
            lastImportAvatars++;
            return true;
        } catch (Exception e) { return false; }
    }
    void restoreImportedProfile(String name, String avatarB64) {
        if (name != null && !name.trim().isEmpty()
                && profileNameRaw().trim().isEmpty())
            profilePrefs().edit().putString("name", name.trim()).apply();
        byte[] bytes = decodeAvatarValue(avatarB64);
        if (bytes == null) return;
        File f = avatarFile();
        if (f.exists() && f.length() > 0) return;
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(bytes);
            avatarCache = null;
            avatarCacheStamp = -1;
            lastImportAvatars++;
            invalidateProfilePages();
        } catch (Exception ignored) { }
    }
    void adoptImportedId(Vault.Item i, String id) {
        if (id == null || !id.matches("[A-Za-z0-9-]{8,64}")) return;
        for (Vault.Item ex : vault.items)
            if (id.equals(ex.id)) return; // 含墓碑，不撞 id
        i.id = id;
    }
    String importAvatarSuffix() {
        return lastImportAvatars > 0
                ? " · " + t("头像 ") + lastImportAvatars + t(" 个") : "";
    }

    int importText(String text) throws Exception {
        int added = 0;
        lastImportTotal = 0;
        lastImportDuplicates = 0;
        lastImportUpdated = 0;
        lastImportAvatars = 0;
        Vault.Item importedCredential = null;
        String importedCredentialSource = "";
        ImportDedupe.Index index = importIndex();
        if (text.trim().startsWith("{")) {
            JSONObject root = new JSONObject(text);
            JSONArray arr = root.optJSONArray("items");
            if (arr == null) return 0;
            JSONObject prof = root.optJSONObject("passvaultProfile");
            if (prof != null)
                restoreImportedProfile(prof.optString("name"),
                        prof.optString("avatar"));
            // 分类文件夹映射：导出 id -> 本机文件夹（按名复用，不重复建）
            java.util.Map<String, Vault.Folder> folderMap =
                    new java.util.HashMap<>();
            JSONArray farr = root.optJSONArray("folders");
            if (farr != null) for (int k = 0; k < farr.length(); k++) {
                JSONObject fo = farr.getJSONObject(k);
                Vault.Folder f = findOrCreateFolder(fo.optString("name"),
                        fo.optString("passvaultIcon", "folder"),
                        fo.optInt("passvaultColor", 0));
                if (f != null) folderMap.put(fo.optString("id"), f);
            }
            // 先还原独立验证条目（含文件夹归属），绑定还原才能找回带归属的目标。
            // 重复按密钥认领并合并身份/参数/收藏/备注，不静默跳过。
            JSONArray tarr = root.optJSONArray("passvaultTotps");
            if (tarr != null) for (int k = 0; k < tarr.length(); k++) {
                JSONObject o = tarr.getJSONObject(k);
                Totp.Parsed pp = Totp.parse(o.optString("totp"));
                if (pp.secret.isEmpty()) continue;
                lastImportTotal++;
                String totpAvatar = o.optString("passvaultAvatar");
                String totpFolderId = "";
                Vault.Folder mappedT = folderMap.get(
                        o.optString("folderId"));
                if (mappedT != null) totpFolderId = mappedT.id;
                JSONObject pfT = o.optJSONObject("passvaultFolder");
                if (pfT != null) {
                    Vault.Folder f = findOrCreateFolder(
                            pfT.optString("name"),
                            pfT.optString("icon", "folder"),
                            pfT.optInt("color", 0));
                    if (f != null) totpFolderId = f.id;
                }
                Vault.Item ti = new Vault.Item();
                ti.type = "totp";
                ti.url = Totp.claimIdentity(
                        Totp.normalizeWebsiteUrl(o.optString("url")));
                ti.title = Totp.claimIdentity(o.optString("title"),
                        pp.name, Totp.hostIdentity(ti.url), t("未命名"));
                ti.user = Totp.claimIdentity(o.optString("user"),
                        o.optString("account"), pp.account);
                ti.totp = pp.storeValue();
                ti.fav = o.optBoolean("favorite");
                ExportPayload.applyImportedNotes(ti, o);
                ti.folderId = totpFolderId;
                long srcUpdatedAt = ImportDedupe.parseUpdatedAt(
                        o.optString("passvaultUpdatedAt"));
                Vault.Item dup = index.find(ti, "",
                        o.optString("passvaultId"));
                if (dup == null) {
                    adoptImportedId(ti, o.optString("passvaultId"));
                    attachImportedAvatar(ti, totpAvatar);
                    touchNewItem(ti);
                    vault.items.add(ti); added++;
                    index.add(ti, "");
                } else if (dup.deleted) {
                    resurrectItem(dup, ti);
                    attachImportedAvatar(dup, totpAvatar);
                    added++;
                    index.add(dup, "");
                } else {
                    mergeImportedDuplicate(dup, ti, srcUpdatedAt,
                            totpAvatar);
                    index.add(dup, "");
                }
            }
            // 通行密钥独立数组：按 credentialId 去重合并，私钥不丢。
            JSONArray parr = root.optJSONArray("passvaultPasskeys");
            if (parr != null) for (int k = 0; k < parr.length(); k++) {
                JSONObject o = parr.getJSONObject(k);
                Vault.Item pi = new Vault.Item();
                pi.type = "passkey";
                ExportPayload.applyPasskeyJson(pi, o);
                if (pi.passkeyCredentialId.isEmpty()
                        || pi.passkeyPrivateKey.isEmpty()) continue;
                lastImportTotal++;
                pi.title = Totp.claimIdentity(o.optString("title"),
                        pi.passkeyRpId, t("通行密钥"));
                pi.user = o.optString("user");
                pi.url = Totp.claimIdentity(
                        Totp.normalizeWebsiteUrl(o.optString("url")),
                        pi.passkeyRpId.isEmpty() ? ""
                                : "https://" + pi.passkeyRpId);
                pi.fav = o.optBoolean("favorite");
                ExportPayload.applyImportedNotes(pi, o);
                Vault.Folder mappedP = folderMap.get(
                        o.optString("folderId"));
                if (mappedP != null) pi.folderId = mappedP.id;
                JSONObject pfP = o.optJSONObject("passvaultFolder");
                if (pfP != null) {
                    Vault.Folder f = findOrCreateFolder(
                            pfP.optString("name"),
                            pfP.optString("icon", "folder"),
                            pfP.optInt("color", 0));
                    if (f != null) pi.folderId = f.id;
                }
                String passkeyAvatar = o.optString("passvaultAvatar");
                long srcUpdatedAt = ImportDedupe.parseUpdatedAt(
                        o.optString("passvaultUpdatedAt"));
                Vault.Item dup = index.find(pi, "",
                        o.optString("passvaultId"));
                if (dup == null) {
                    adoptImportedId(pi, o.optString("passvaultId"));
                    attachImportedAvatar(pi, passkeyAvatar);
                    touchNewItem(pi);
                    vault.items.add(pi); added++;
                    index.add(pi, "");
                } else if (dup.deleted) {
                    resurrectItem(dup, pi);
                    attachImportedAvatar(dup, passkeyAvatar);
                    added++;
                    index.add(dup, "");
                } else {
                    mergeImportedDuplicate(dup, pi, srcUpdatedAt,
                            passkeyAvatar);
                    index.add(dup, "");
                }
            }
            for (int k = 0; k < arr.length(); k++) {
                JSONObject o = arr.getJSONObject(k);
                if (o.optInt("type", 1) != 1) continue;
                JSONObject login = o.optJSONObject("login");
                if (login == null) continue;
                Vault.Item i = new Vault.Item();
                i.title = o.optString("name");
                i.note = o.optString("notes");
                JSONArray na = o.optJSONArray("passvaultNotes");
                if (na != null) {
                    for (int m = 0; m < na.length(); m++) {
                        String n = na.optString(m);
                        if (!n.trim().isEmpty()) i.notes.add(n);
                    }
                }
                if (i.notes.isEmpty() && !i.note.trim().isEmpty()) i.notes.add(i.note);
                i.syncNote();
                // 还原绑定：按密钥认领已有验证条目并合并身份，
                // 没有就重建；登录重复时绑定也落到已有登录，不留孤儿。
                String boundSecret = "";
                JSONObject bind = o.optJSONObject("passvaultTotpBind");
                if (bind != null && !bind.optString("totp").isEmpty()) {
                    Totp.Parsed bp = Totp.parse(bind.optString("totp"));
                    boundSecret = bp.secret;
                    Vault.Item candidate = new Vault.Item();
                    candidate.type = "totp";
                    String loginUrl = "";
                    JSONArray loginUris = login.optJSONArray("uris");
                    if (loginUris != null && loginUris.length() > 0)
                        loginUrl = loginUris.getJSONObject(0)
                                .optString("uri");
                    candidate.url = Totp.claimIdentity(
                            Totp.normalizeWebsiteUrl(
                                    bind.optString("url")),
                            Totp.normalizeWebsiteUrl(loginUrl));
                    candidate.title = Totp.claimIdentity(
                            bind.optString("title"), bp.name, i.title,
                            Totp.hostIdentity(candidate.url),
                            t("未命名"));
                    candidate.user = Totp.claimIdentity(
                            bind.optString("user"), bp.account,
                            login.optString("username"));
                    candidate.totp = bp.storeValue();
                    Vault.Item target = index.find(candidate, "",
                            bind.optString("passvaultId"));
                    if (target == null) {
                        target = candidate;
                        adoptImportedId(target,
                                bind.optString("passvaultId"));
                        touchNewItem(target);
                        vault.items.add(target);
                    } else if (target.deleted) {
                        resurrectItem(target, candidate);
                    } else if (ImportDedupe.merge(target, candidate,
                            ImportDedupe.parseUpdatedAt(bind.optString(
                                    "passvaultUpdatedAt"))
                                    > target.updatedAt)) {
                        touchItem(target);
                    }
                    index.add(target, "");
                    i.totpBindId = target.id;
                }
                i.fav = o.optBoolean("favorite");
                String avatarB64 = o.optString("passvaultAvatar");
                Vault.Folder mapped = folderMap.get(o.optString("folderId"));
                if (mapped != null) i.folderId = mapped.id;
                JSONObject pf = o.optJSONObject("passvaultFolder");
                if (pf != null) {
                    Vault.Folder f = findOrCreateFolder(pf.optString("name"),
                            pf.optString("icon", "folder"), pf.optInt("color", 0));
                    if (f != null) i.folderId = f.id;
                }
                i.user = login.optString("username");
                // 手机号：扩展字段优先，其次 Bitwarden 自定义字段 phone
                String rawPhone = o.optString("passvaultPhone");
                if (rawPhone.isEmpty()) {
                    JSONArray cf = o.optJSONArray("fields");
                    if (cf != null) for (int m = 0; m < cf.length(); m++) {
                        JSONObject fo = cf.optJSONObject(m);
                        if (fo == null) continue;
                        String fn = fo.optString("name").trim().toLowerCase();
                        if (fn.equals("phone") || fn.equals("mobile")
                                || fn.equals("手机号") || fn.equals("电话")) {
                            rawPhone = fo.optString("value");
                            break;
                        }
                    }
                }
                String checkedPhone = PhoneCheck.normalizeIfValid(rawPhone);
                i.phone = checkedPhone != null ? checkedPhone : rawPhone.trim();
                i.pass = login.optString("password");
                i.totp = Totp.parse(login.optString("totp")).storeValue();
                JSONArray uris = login.optJSONArray("uris");
                if (uris != null && uris.length() > 0)
                    i.url = uris.getJSONObject(0).optString("uri");
                i.systemCredential = o.optBoolean("passvaultCredential",
                        false)
                        || (ExportRecord.CREDENTIAL_TITLE.equals(i.title)
                                && ExportRecord.CREDENTIAL_USER
                                        .equals(i.user));
                lastImportTotal++;
                long srcUpdatedAt = ImportDedupe.parseUpdatedAt(
                        o.optString("passvaultUpdatedAt"));
                if (srcUpdatedAt == 0)
                    srcUpdatedAt = ImportDedupe.parseUpdatedAt(
                            o.optString("revisionDate"));
                Vault.Item dup = index.find(i, boundSecret,
                        o.optString("passvaultId"));
                Vault.Item actualLogin;
                if (dup == null) {
                    adoptImportedId(i, o.optString("passvaultId"));
                    attachImportedAvatar(i, avatarB64);
                    touchNewItem(i);
                    vault.items.add(i); added++;
                    actualLogin = i;
                } else if (dup.deleted) {
                    resurrectItem(dup, i);
                    attachImportedAvatar(dup, avatarB64);
                    added++;
                    actualLogin = dup;
                } else {
                    actualLogin = mergeImportedDuplicate(dup, i,
                            srcUpdatedAt, avatarB64);
                }
                index.add(actualLogin, boundSecret);
                if (actualLogin.systemCredential)
                    importedCredential = actualLogin;
                // Bitwarden 通行密钥挂在 login.fido2Credentials，
                // 按 credentialId 独立认领去重，不随登录重复丢弃。
                JSONArray fido = login.optJSONArray("fido2Credentials");
                if (fido != null) for (int m = 0; m < fido.length(); m++) {
                    JSONObject fo = fido.optJSONObject(m);
                    if (fo == null) continue;
                    Vault.Item pi = new Vault.Item();
                    pi.type = "passkey";
                    ExportPayload.applyPasskeyJson(pi, fo);
                    if (pi.passkeyCredentialId.isEmpty()
                            || pi.passkeyPrivateKey.isEmpty()) continue;
                    lastImportTotal++;
                    pi.title = Totp.claimIdentity(i.title,
                            pi.passkeyRpId, t("通行密钥"));
                    pi.user = Totp.claimIdentity(
                            fo.optString("userName"), i.user);
                    pi.url = Totp.claimIdentity(i.url,
                            pi.passkeyRpId.isEmpty() ? ""
                                    : "https://" + pi.passkeyRpId);
                    pi.folderId = actualLogin.folderId;
                    long pkUpdatedAt = ImportDedupe.parseUpdatedAt(
                            fo.optString("creationDate"));
                    Vault.Item pkDup = index.find(pi, "", "");
                    if (pkDup == null) {
                        touchNewItem(pi);
                        vault.items.add(pi); added++;
                        index.add(pi, "");
                    } else if (pkDup.deleted) {
                        resurrectItem(pkDup, pi);
                        added++;
                        index.add(pkDup, "");
                    } else {
                        mergeImportedDuplicate(pkDup, pi,
                                pkUpdatedAt, "");
                        index.add(pkDup, "");
                    }
                }
            }
            // 卡包还原（v1.47 起载荷带卡包，旧备份无此数组照常）
            JSONArray carr = root.optJSONArray("passvaultCards");
            if (carr != null) for (int k = 0; k < carr.length(); k++) {
                JSONObject o = carr.getJSONObject(k);
                Vault.Item ci = new Vault.Item();
                ci.type = "card";
                ci.title = o.optString("title");
                ci.user = o.optString("number");
                ci.pass = o.optString("expiry");
                ci.fav = o.optBoolean("favorite");
                ExportPayload.applyImportedNotes(ci, o);
                Vault.Folder mapped = folderMap.get(o.optString("folderId"));
                if (mapped != null) ci.folderId = mapped.id;
                JSONObject pf = o.optJSONObject("passvaultFolder");
                if (pf != null) {
                    Vault.Folder f = findOrCreateFolder(pf.optString("name"),
                            pf.optString("icon", "folder"),
                            pf.optInt("color", 0));
                    if (f != null) ci.folderId = f.id;
                }
                lastImportTotal++;
                String cardAvatar = o.optString("passvaultAvatar");
                Vault.Item dup = index.find(ci, "",
                        o.optString("passvaultId"));
                if (dup == null) {
                    adoptImportedId(ci, o.optString("passvaultId"));
                    attachImportedAvatar(ci, cardAvatar);
                    touchNewItem(ci);
                    vault.items.add(ci); added++;
                    index.add(ci, "");
                } else if (dup.deleted) {
                    resurrectItem(dup, ci);
                    attachImportedAvatar(dup, cardAvatar);
                    added++;
                    index.add(dup, "");
                } else {
                    mergeImportedDuplicate(dup, ci,
                            ImportDedupe.parseUpdatedAt(
                                    o.optString("passvaultUpdatedAt")),
                            cardAvatar);
                    index.add(dup, "");
                }
            }
            JSONObject ec = root.optJSONObject(
                    "passvaultExportCredential");
            if (ec != null) {
                importedCredentialSource = ec.optString("source");
                if (importedCredential == null
                        && ExportRecord.SOURCE_PICKED
                                .equals(importedCredentialSource)) {
                    for (Vault.Item ex : vault.items)
                        if (!ex.deleted && "login".equals(ex.type)
                                && ex.title.equals(ec.optString("title"))
                                && ex.user.equals(
                                        ec.optString("username"))) {
                            importedCredential = ex;
                            break;
                        }
                }
            }
        } else {
            List<List<String>> rows = parseCsv(text);
            // 表头映射列位：兼容自家列序与 Bitwarden CSV（folder 在前等）
            java.util.Map<String, Integer> col = new java.util.HashMap<>();
            if (!rows.isEmpty())
                for (int k = 0; k < rows.get(0).size(); k++)
                    col.put(rows.get(0).get(k).trim().toLowerCase(), k);
            java.util.function.BiFunction<List<String>, String[], String> cell =
                    (row, names) -> {
                        for (String n : names) {
                            Integer idx = col.get(n);
                            if (idx != null && idx < row.size()) return row.get(idx);
                        }
                        return null;
                    };
            // 绑定两遍处理：login 行可能在 totp 行前，先收集待绑定，
            // totp 行（新建/复活/重复已存在）登记导出 id -> 实际条目
            java.util.Map<String, Vault.Item> csvTotpByExportedId =
                    new java.util.HashMap<>();
            java.util.List<Vault.Item> pendingBindLogins =
                    new java.util.ArrayList<>();
            java.util.List<String> pendingBindIds =
                    new java.util.ArrayList<>();
            for (int r = 1; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                if (row.size() < 4) continue;
                Vault.Item i = new Vault.Item();
                String v;
                v = cell.apply(row, new String[]{"name", "title"});
                i.title = v != null ? v : row.get(0);
                v = cell.apply(row, new String[]{"url", "login_uri", "uris"});
                i.url = v != null ? v : row.get(1);
                v = cell.apply(row, new String[]{"username", "login_username"});
                i.user = v != null ? v : row.get(2);
                v = cell.apply(row, new String[]{"phone", "mobile",
                        "telephone", "手机号", "电话"});
                if (v != null) {
                    String cp = PhoneCheck.normalizeIfValid(v);
                    i.phone = cp != null ? cp : v.trim();
                }
                v = cell.apply(row, new String[]{"password", "login_password"});
                i.pass = v != null ? v : row.get(3);
                v = cell.apply(row, new String[]{"note", "notes"});
                if (v == null && row.size() > 4) v = row.get(4);
                if (v != null) {
                    i.note = v;
                    if (!i.note.trim().isEmpty()) i.notes.add(i.note);
                    i.syncNote();
                }
                v = cell.apply(row, new String[]{"favorite", "favourite"});
                if (v == null && row.size() > 5) v = row.get(5);
                if (v != null) i.fav = "1".equals(v) || "true".equalsIgnoreCase(v);
                v = cell.apply(row, new String[]{"folder", "folders"});
                if (v == null && row.size() > 6) v = row.get(6);
                if (v != null && !v.trim().isEmpty()) {
                    String fIcon = cell.apply(row,
                            new String[]{"folder_icon"});
                    String fColor = cell.apply(row,
                            new String[]{"folder_color"});
                    Vault.Folder f = findOrCreateFolder(v,
                            fIcon == null || fIcon.trim().isEmpty()
                                    ? "folder" : fIcon.trim(),
                            ExportPayload.parseFolderColor(fColor));
                    if (f != null) i.folderId = f.id;
                }
                // 新格式 type,totp 两列：totp 行还原为验证条目并保留文件夹；
                // 旧 CSV 无此列照常按 login 导入，兼容不破
                String rowType = cell.apply(row, new String[]{"type"});
                String rowTotp = cell.apply(row, new String[]{"totp"});
                String rowId = cell.apply(row, new String[]{"id"});
                String rowAvatar = cell.apply(row,
                        new String[]{"avatar"});
                if ("profile".equals(rowType)) {
                    restoreImportedProfile(i.title,
                            rowAvatar == null ? "" : rowAvatar);
                    continue;
                }
                if ("folder".equals(rowType)) {
                    // 空文件夹也恢复；已有同名不覆盖本机图标/颜色
                    String fIcon = cell.apply(row,
                            new String[]{"folder_icon"});
                    String fColor = cell.apply(row,
                            new String[]{"folder_color"});
                    findOrCreateFolder(i.title,
                            fIcon == null || fIcon.trim().isEmpty()
                                    ? "folder" : fIcon.trim(),
                            ExportPayload.parseFolderColor(fColor));
                    continue;
                }
                if (rowTotp != null && !rowTotp.trim().isEmpty())
                    i.totp = Totp.parse(rowTotp).storeValue();
                String rowUpdated = cell.apply(row,
                        new String[]{"updated_at", "revision_date"});
                long srcUpdatedAt = ImportDedupe.parseUpdatedAt(
                        rowUpdated);
                if ("totp".equals(rowType)) {
                    i.type = "totp";
                    Totp.Parsed rowParsed = Totp.parse(i.totp);
                    i.url = Totp.claimIdentity(
                            Totp.normalizeWebsiteUrl(i.url));
                    i.user = Totp.claimIdentity(i.user, rowParsed.account);
                    i.title = Totp.claimIdentity(i.title, rowParsed.name,
                            Totp.hostIdentity(i.url), t("未命名"));
                    i.phone = ""; i.pass = "";
                    if (rowParsed.secret.isEmpty()) continue;
                    lastImportTotal++;
                    Vault.Item dup = index.find(i, "", rowId);
                    Vault.Item actualTotp;
                    if (dup == null) {
                        adoptImportedId(i, rowId);
                        attachImportedAvatar(i,
                                rowAvatar == null ? "" : rowAvatar);
                        touchNewItem(i);
                        vault.items.add(i); added++;
                        actualTotp = i;
                    } else if (dup.deleted) {
                        resurrectItem(dup, i);
                        attachImportedAvatar(dup,
                                rowAvatar == null ? "" : rowAvatar);
                        added++;
                        actualTotp = dup;
                    } else {
                        actualTotp = mergeImportedDuplicate(dup, i,
                                srcUpdatedAt,
                                rowAvatar == null ? "" : rowAvatar);
                    }
                    if (rowId != null && !rowId.trim().isEmpty())
                        csvTotpByExportedId.put(
                                rowId.trim(), actualTotp);
                    index.add(actualTotp, "");
                    continue;
                }
                if ("passkey".equals(rowType)) {
                    i.type = "passkey";
                    String pkJson = cell.apply(row,
                            new String[]{"passkey_json"});
                    if (pkJson == null || pkJson.trim().isEmpty())
                        continue;
                    try {
                        ExportPayload.applyPasskeyJson(i,
                                new JSONObject(pkJson));
                    } catch (Exception e) { continue; }
                    if (i.passkeyCredentialId.isEmpty()
                            || i.passkeyPrivateKey.isEmpty()) continue;
                    i.title = Totp.claimIdentity(i.title,
                            i.passkeyRpId, t("通行密钥"));
                    i.url = Totp.claimIdentity(
                            Totp.normalizeWebsiteUrl(i.url),
                            i.passkeyRpId.isEmpty() ? ""
                                    : "https://" + i.passkeyRpId);
                    i.pass = ""; i.phone = ""; i.totp = "";
                    lastImportTotal++;
                    Vault.Item dup = index.find(i, "", rowId);
                    if (dup == null) {
                        adoptImportedId(i, rowId);
                        attachImportedAvatar(i,
                                rowAvatar == null ? "" : rowAvatar);
                        touchNewItem(i);
                        vault.items.add(i); added++;
                        index.add(i, "");
                    } else if (dup.deleted) {
                        resurrectItem(dup, i);
                        attachImportedAvatar(dup,
                                rowAvatar == null ? "" : rowAvatar);
                        added++;
                        index.add(dup, "");
                    } else {
                        mergeImportedDuplicate(dup, i, srcUpdatedAt,
                                rowAvatar == null ? "" : rowAvatar);
                        index.add(dup, "");
                    }
                    continue;
                }
                if ("card".equals(rowType)) i.type = "card";
                if (i.title.isEmpty() && i.user.isEmpty()) continue;
                String credCell = cell.apply(row,
                        new String[]{"credential"});
                i.systemCredential = "1".equals(credCell)
                        || (ExportRecord.CREDENTIAL_TITLE.equals(i.title)
                                && ExportRecord.CREDENTIAL_USER
                                        .equals(i.user));
                lastImportTotal++;
                Vault.Item dup = index.find(i, "", rowId);
                Vault.Item actualCsv;
                if (dup == null) {
                    adoptImportedId(i, rowId);
                    attachImportedAvatar(i,
                            rowAvatar == null ? "" : rowAvatar);
                    touchNewItem(i);
                    vault.items.add(i); added++;
                    actualCsv = i;
                } else if (dup.deleted) {
                    resurrectItem(dup, i);
                    attachImportedAvatar(dup,
                            rowAvatar == null ? "" : rowAvatar);
                    added++;
                    actualCsv = dup;
                } else {
                    actualCsv = mergeImportedDuplicate(dup, i,
                            srcUpdatedAt,
                            rowAvatar == null ? "" : rowAvatar);
                }
                index.add(actualCsv, boundTotpSecret(actualCsv));
                if (actualCsv.systemCredential)
                    importedCredential = actualCsv;
                // 绑定关系延迟解析（新建/复活/重复合并都绑到实际条目；
                // 旧 CSV 无 totp_bind 列 cell 为 null，不动原绑定）
                if ("login".equals(i.type)) {
                    String bindCell = cell.apply(row,
                            new String[]{"totp_bind"});
                    if (bindCell != null
                            && !bindCell.trim().isEmpty()) {
                        pendingBindLogins.add(actualCsv);
                        pendingBindIds.add(bindCell.trim());
                    }
                }
            }
            for (Vault.Item changed : ExportPayload.resolveCsvBinds(
                    pendingBindLogins, pendingBindIds,
                    csvTotpByExportedId, vault.items))
                touchItem(changed);
        }
        adoptImportedCredential(importedCredential,
                importedCredentialSource);
        pageCache[0] = null; pageCache[1] = null; pageCache[2] = null; pageCache[3] = null;
        saveQuiet(); // 文件夹可能新建，即使条目全重复也要落库
        return added;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SCAN || req == REQ_SCAN_FIELD) {
            EditText field = pendingScanField;
            pendingScanField = null;
            if (res != RESULT_OK && "rebind".equals(pendingScanMode)) {
                pendingRebindBox = null;
                pendingRebindId = null;
                pendingRebindSelf = null;
            }
            if (res == RESULT_OK && data != null) {
                if ("sync".equals(pendingScanMode)) {
                    if (syncPage != null)
                        syncPage.onScanResult(data.getStringExtra("qr_text"));
                } else if (req == REQ_SCAN_FIELD
                        && "card".equals(pendingScanMode))
                    fillCardFromQr(data.getStringExtra("qr_text"));
                else
                    handleQrText(data.getStringExtra("qr_text"),
                            req == REQ_SCAN_FIELD ? field : null);
            }
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) {
            if (req == REQ_EXPORT) clearStagedExport();
            return;
        }
        if (req == REQ_AVATAR) {
            Uri avatarUri = data.getData();
            new Thread(() -> {
                boolean ok = saveAvatar(avatarUri);
                handler.post(() -> {
                    toast(ok ? t("头像已更新") : t("头像导入失败"));
                    if (ok) { invalidateProfilePages(); editProfilePage(); }
                });
            }).start();
            return;
        }
        if (req == REQ_ENTRY_AVATAR) {
            Uri avatarUri = data.getData();
            new Thread(() -> {
                Bitmap bmp = decodeSquare256(avatarUri);
                handler.post(() -> {
                    if (bmp == null) { toast("头像导入失败"); return; }
                    entryAvatarDraft = bmp;
                    entryAvatarRemoved = false;
                    if (entryAvatarRefresh != null) entryAvatarRefresh.run();
                    toast("头像已更新");
                });
            }).start();
            return;
        }
        if (req == REQ_IMAGE) {
            Uri imgUri = data.getData();
            toast("识别中…");
            new Thread(() -> {
                String text = decodeQrImage(imgUri);
                handler.post(() -> {
                    cancelToast(); // 识别中只在解码期间显示，结果一到立即消失
                    if (text == null) toast("没识别到二维码");
                    else handleQrText(text, null);
                });
            }).start();
            return;
        }
        Uri uri = data.getData();
        if (req == REQ_PRESET_IMPORT) {
            handleSettingsPresetUri(uri);
            return;
        }
        if (req == REQ_EXPORT) {
            File staged = pendingExportFile();
            boolean hasStaged = staged.exists() && staged.length() > 0;
            if (!hasStaged && (pendingExportData == null
                    || pendingExportData.length == 0)) {
                // 待落盘数据丢了（进程回收等）：不写空文件冒充备份
                toast(t("导出中断，请重新导出"));
                clearStagedExport();
                return;
            }
            try (OutputStream out = getContentResolver()
                    .openOutputStream(uri)) {
                if (out == null) throw new java.io.IOException(
                        "no output stream");
                if (hasStaged) {
                    // 流式拷贝暂存文件，大包不整包塞内存
                    try (InputStream in = new FileInputStream(staged)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0)
                            out.write(buf, 0, n);
                    }
                } else {
                    out.write(pendingExportData);
                }
                out.flush();
                int n = pendingExportCount > 0 ? pendingExportCount
                        : safeIntPref("pending_export_count");
                int av = pendingExportAvatarCount > 0
                        ? pendingExportAvatarCount
                        : safeIntPref("pending_export_avatars");
                toast(n > 0 ? t("已导出 ") + n + t(" 条")
                        + (av > 0 ? " · " + t("头像 ") + av
                                + t(" 个") : "") : t("已导出"));
            } catch (Exception e) {
                toast(t("保存失败：该位置不可写，请换个位置"));
            }
            clearStagedExport();
        } else if (req == REQ_IMPORT) {
            // 流式落暂存文件再分辨格式，大文件不整包塞内存
            File importFile = new File(getFilesDir(),
                    "import-tmp.bin");
            try (InputStream in = getContentResolver()
                    .openInputStream(uri);
                    FileOutputStream fos =
                            new FileOutputStream(importFile)) {
                if (in == null) throw new java.io.IOException(
                        "no input stream");
                byte[] b = new byte[65536];
                int n;
                long total = 0;
                while ((n = in.read(b)) > 0) {
                    total += n;
                    if (total > 512L * 1024 * 1024)
                        throw new Exception(t("文件过大，无法导入"));
                    fos.write(b, 0, n);
                }
            } catch (Exception e) {
                importFile.delete();
                toast(t("导入失败：") + exportErrorText(e));
                return;
            }
            // 按入口类别验内容：加密入口只收加密备份/恢复包，
            // 明文入口只收 CSV/JSON，选错类指路另一入口
            boolean wantEncrypted = appearancePrefs()
                    .getBoolean("pending_import_encrypted", true);
            byte[] head = readHead(importFile);
            boolean isZip = ImportPackage.isZip(head);
            boolean isEnc = ExportCrypto.isEncrypted(head);
            // 设置预设是第三类文件：明文/加密入口选入都指路
            // 「设置预设」走预览确认，绝不自动应用、不动数据。
            // 按内容 format 判（改名也认）；预设上限 1MB，
            // 超限文件不整包读入嗅探。
            if (!isZip && !isEnc
                    && importFile.length()
                            <= SettingsPreset.MAX_BYTES) {
                String sniff = null;
                try {
                    sniff = new String(java.nio.file.Files
                            .readAllBytes(importFile.toPath()),
                            StandardCharsets.UTF_8);
                } catch (Exception ignored) { }
                if (SettingsPreset.isPresetText(sniff)) {
                    importFile.delete();
                    toast(t("这是设置预设，请从「设置预设」导入"));
                    return;
                }
            }
            if (wantEncrypted && !isZip && !isEnc) {
                importFile.delete();
                toast(t("这是明文，请从「导入明文」导入"));
                return;
            }
            if (!wantEncrypted && (isZip || isEnc)) {
                importFile.delete();
                toast(t("这是加密备份，请从「导入加密备份」导入"));
                return;
            }
            // Keyo-package.zip（keyo+key 打包）：清空数据/换机后
            // 无隐藏凭证时的恢复备用方案，按内容 magic 识别
            if (isZip) {
                importPackageFile(importFile);
                return;
            }
            handleImportDataFile(importFile, null);
        }
    }

    byte[] readHead(File file) {
        byte[] head = new byte[5];
        try (InputStream in = new FileInputStream(file)) {
            int got = 0, n;
            while (got < head.length
                    && (n = in.read(head, got,
                            head.length - got)) > 0)
                got += n;
        } catch (Exception ignored) { }
        return head;
    }

    /** Keyo-package.zip 导入：提取数据文件（优先 .keyo），
     *  key 只读进内存解密、不落盘；无 key 走隐藏凭证自动/手动。
     *  空库/无凭证也能靠 key 解密，包内隐藏凭证导入后恢复为
     *  当前凭证（adoptImportedCredential），继续一证永证。 */
    void importPackageFile(File zipFile) {
        File dataOut = new File(getFilesDir(),
                "import-package-data.bin");
        new Thread(() -> {
            ImportPackage.Result result = null;
            Exception failure = null;
            try {
                result = ImportPackage.extract(zipFile, dataOut);
            } catch (Exception e) { failure = e; }
            final ImportPackage.Result ready = result;
            final Exception error = failure;
            handler.post(() -> {
                zipFile.delete();
                if (error != null) {
                    dataOut.delete();
                    toast(t("导入失败：")
                            + packageErrorText(error));
                    return;
                }
                if (!ExportCrypto.isEncrypted(
                        readHead(ready.dataFile))) {
                    // 压缩包里装的是明文，不归加密类，指路明文入口
                    if (ready.key != null)
                        java.util.Arrays.fill(ready.key, '\0');
                    ready.dataFile.delete();
                    toast(t("压缩包里不是加密备份，请从「导入明文」导入"));
                    return;
                }
                handleImportDataFile(ready.dataFile, ready.key);
            });
        }).start();
    }

    String packageErrorText(Exception e) {
        if (e instanceof ImportPackage.PackageException) {
            int code = ((ImportPackage.PackageException) e).code;
            if (code == ImportPackage.ERR_NO_DATA)
                return t("压缩包里没有可导入的数据文件");
            if (code == ImportPackage.ERR_UNSAFE)
                return t("压缩包内文件路径不安全，已拒绝");
            if (code == ImportPackage.ERR_TOO_LARGE)
                return t("压缩包过大，无法导入");
            return t("压缩包已损坏，无法导入");
        }
        return exportErrorText(e);
    }

    /** 数据文件导入共用链：packageKey 非空为 zip 内 key，
     *  优先用它解密（空库无凭证也走通），失败明示不匹配并
     *  转手动输密码；为空走隐藏凭证自动/手动。key 用完擦除。 */
    void handleImportDataFile(File importFile, char[] packageKey) {
            int containerVersion = ExportCrypto.versionOf(
                    readHead(importFile));
            if (containerVersion == ExportCrypto.VERSION_PACK) {
                // v4 二进制打包：zip 内 key 优先解密（清空/换机
                // 无凭证的恢复备用），否则隐藏凭证自动解密
                // （无论开关开闭），解不开转手动输密码；
                // 解包完成前不动现有数据
                boolean usePackageKey = packageKey != null
                        && packageKey.length > 0;
                boolean wasStale = !usePackageKey
                        && clearStaleExportRecord();
                Vault.Item cred = usePackageKey ? null
                        : ExportRecord.state(vault.items,
                                vault.exportRecordId)
                                == ExportRecord.OK
                        ? ExportRecord.find(vault.items,
                                vault.exportRecordId) : null;
                if (!usePackageKey && cred == null) {
                    if (wasStale)
                        toast(t("凭证已失效，请手动输密码"));
                    importPasswordPage(null, importFile);
                    return;
                }
                char[] password = usePackageKey ? packageKey
                        : cred.pass.toCharArray();
                new Thread(() -> {
                    UnpackedImport unpacked = null;
                    try {
                        unpacked = unpackPack(importFile, password);
                    } catch (Exception ignored) { }
                    final UnpackedImport ready = unpacked;
                    handler.post(() -> {
                        java.util.Arrays.fill(password, '\0');
                        if (ready == null) {
                            if (usePackageKey) {
                                toast(t("key 文件与加密文件不匹配"));
                                importPasswordPage(null, importFile,
                                        t("key 文件与加密文件不匹配"));
                            } else {
                                importPasswordPage(null, importFile);
                            }
                            return;
                        }
                        importFile.delete();
                        try {
                            int added = importUnpacked(ready);
                            toast(t(usePackageKey
                                    ? "已用 key 文件解密 · "
                                    : "已用隐藏凭证解密 · ")
                                    + importResultText(added));
                        } catch (Exception e) {
                            toast(t("导入失败：") + e.getMessage());
                        }
                        renderPage();
                    });
                }).start();
                return;
            }
            try {
                byte[] importData = java.nio.file.Files
                        .readAllBytes(importFile.toPath());
                // 旧版 v1-v3 加密容器：zip 内 key 优先解密，
                // 否则隐藏凭证自动解密，解不开转手动。明文照常。
                if (ExportCrypto.isEncrypted(importData)) {
                    boolean usePackageKey = packageKey != null
                            && packageKey.length > 0;
                    boolean wasStale = !usePackageKey
                            && clearStaleExportRecord();
                    new Thread(() -> {
                        ExportCrypto.Result auto = null;
                        boolean keyFailed = false;
                        if (usePackageKey) {
                            try {
                                auto = ExportCrypto.decrypt(
                                        importData, packageKey);
                            } catch (Exception e) {
                                keyFailed = true;
                            } finally {
                                java.util.Arrays.fill(packageKey,
                                        '\0');
                            }
                        } else {
                            auto = ExportRecord.tryAutoDecrypt(
                                    importData, vault.items,
                                    vault.exportRecordId);
                        }
                        final ExportCrypto.Result result = auto;
                        final boolean failed = keyFailed;
                        handler.post(() -> {
                            if (result == null) {
                                if (failed) {
                                    toast(t("key 文件与加密文件不匹配"));
                                    importPasswordPage(importData,
                                            null,
                                            t("key 文件与加密文件不匹配"));
                                } else {
                                    if (wasStale)
                                        toast(t("凭证已失效，请手动输密码"));
                                    importPasswordPage(importData);
                                }
                                return;
                            }
                            try {
                                int added = importText(new String(
                                        result.payload,
                                        StandardCharsets.UTF_8));
                                toast(t(usePackageKey
                                        ? "已用 key 文件解密 · "
                                        : "已用隐藏凭证解密 · ")
                                        + importResultText(added));
                            } catch (Exception e) {
                                toast(t("导入失败：") + e.getMessage());
                            }
                            renderPage();
                        });
                    }).start();
                    return;
                }
                String text = new String(importData,
                        StandardCharsets.UTF_8);
                int added = importText(text);
                toast(lastImportTotal == 0 && added == 0
                        ? t("格式不对，只支持 CSV / Bitwarden JSON / 加密备份 / Keyo-package.zip")
                        : importResultText(added));
                renderPage();
            } catch (Exception e) {
                toast("导入失败：" + e.getMessage());
            } finally {
                importFile.delete();
                if (packageKey != null)
                    java.util.Arrays.fill(packageKey, '\0');
            }
    }
}
