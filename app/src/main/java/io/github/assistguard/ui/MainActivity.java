package io.github.assistguard.ui;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import io.github.assistguard.core.AiTarget;
import io.github.assistguard.core.AssistantLockGuard;
import io.github.assistguard.core.DiagLog;
import io.github.assistguard.core.Prefs;
import io.github.assistguard.core.VisTriggerEngine;
import io.github.assistguard.service.AssistAccessibilityService;
import io.github.assistguard.service.GuardForegroundService;

public class MainActivity extends Activity implements DiagLog.Listener {
    private static volatile boolean mainWindowFocused = false;

    public static boolean isMainWindowFocused() {
        return mainWindowFocused;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean darkMode;
    private boolean suppressSwitchEvents = false;

    private int colorBg;
    private int colorCard;
    private int colorStroke;
    private int colorTextPrimary;
    private int colorTextSecondary;
    private int colorAccent;
    private int colorGreenBg;
    private int colorGreenFg;
    private int colorWarnBg;
    private int colorWarnFg;
    private int colorDangerBg;
    private int colorDangerFg;
    private int colorCodeBg;

    private TextView pillSecure;
    private TextView pillVis;
    private TextView pillA11y;
    private TextView pillBattery;
    private LinearLayout boxConflictWarn;
    private LinearLayout boxColorOsPermWarn;
    private TextView tvTargetValue;
    private TextView tvLogBox;
    private Button btnCapture;

    private Switch swAntiTamper;
    private Switch swAutoHeal;
    private Switch swKeepAlive;
    private Switch swInterceptVoice;
    private Switch swInterceptScreen;
    private Switch swVolCombo;
    private Switch swVolUpLong;
    private Switch swVolDownLong;
    private Switch swVibrate;
    private Switch swHideRecents;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DiagLog.init(this);
        VisTriggerEngine.ensureHiddenApiBypass();

        initThemeColors();
        configureSystemBars();
        setContentView(buildRootView());
        DiagLog.addListener(this);

        bootstrapGuardOnLaunch();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyHideRecents(Prefs.isHideRecents(this));
        refreshAllStates();
        handler.postDelayed(this::refreshAllStates, 600L);
    }

    @Override
    protected void onPause() {
        mainWindowFocused = false;
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        mainWindowFocused = hasFocus;
    }

    @Override
    protected void onDestroy() {
        DiagLog.removeListener(this);
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onLogUpdated() {
        if (tvLogBox != null) {
            tvLogBox.setText(DiagLog.dumpText());
        }
        refreshStatusPillsOnly();
    }

    private void bootstrapGuardOnLaunch() {
        if (AssistantLockGuard.hasWriteSecureSettings(this)) {
            if (Prefs.isAntiTamperLock(this)) {
                AssistantLockGuard.enforceLockedAssistant(this, "启动自检");
            }
            if (Prefs.isAutoHealA11y(this) && !AssistAccessibilityService.isRunning()) {
                AssistantLockGuard.healAccessibility(this, "启动自动激活无障碍", false);
            }
        }
        if (Prefs.isKeepAliveFgs(this)) {
            GuardForegroundService.ensureStarted(this);
        }
        refreshAllStates();
    }

    private void initThemeColors() {
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        darkMode = (uiMode == Configuration.UI_MODE_NIGHT_YES);
        if (darkMode) {
            colorBg = Color.parseColor("#0F172A");
            colorCard = Color.parseColor("#1E293B");
            colorStroke = Color.parseColor("#334155");
            colorTextPrimary = Color.parseColor("#F8FAFC");
            colorTextSecondary = Color.parseColor("#94A3B8");
            colorAccent = Color.parseColor("#3B82F6");
            colorGreenBg = Color.parseColor("#14532D");
            colorGreenFg = Color.parseColor("#86EFAC");
            colorWarnBg = Color.parseColor("#78350F");
            colorWarnFg = Color.parseColor("#FDE68A");
            colorDangerBg = Color.parseColor("#7F1D1D");
            colorDangerFg = Color.parseColor("#FCA5A5");
            colorCodeBg = Color.parseColor("#0B1120");
        } else {
            colorBg = Color.parseColor("#F1F5F9");
            colorCard = Color.parseColor("#FFFFFF");
            colorStroke = Color.parseColor("#E2E8F0");
            colorTextPrimary = Color.parseColor("#0F172A");
            colorTextSecondary = Color.parseColor("#475569");
            colorAccent = Color.parseColor("#1D4ED8");
            colorGreenBg = Color.parseColor("#DCFCE7");
            colorGreenFg = Color.parseColor("#166534");
            colorWarnBg = Color.parseColor("#FEF3C7");
            colorWarnFg = Color.parseColor("#92400E");
            colorDangerBg = Color.parseColor("#FEE2E2");
            colorDangerFg = Color.parseColor("#991B1B");
            colorCodeBg = Color.parseColor("#F8FAFC");
        }
    }

    private void configureSystemBars() {
        getWindow().setStatusBarColor(colorBg);
        getWindow().setNavigationBarColor(colorBg);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (!darkMode) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    private View buildRootView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(colorBg);
        scroll.setFillViewport(true);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, dp(14), pad, dp(28));

        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            container.setPadding(pad, top + dp(14), pad, bottom + dp(28));
            return insets;
        });

        // Header
        TextView title = new TextView(this);
        title.setText("小布解锁助手 · AssistGuard");
        title.setTextColor(colorTextPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        container.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("免 Root 专治 ColorOS 17 小布锁定 · 毫秒防篡改 · VIS 原生直调 · 零闪烁按键");
        subtitle.setTextColor(colorTextSecondary);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subtitle.setPadding(0, dp(4), 0, dp(14));
        container.addView(subtitle);

        // Card 1: Status & Quick Fix
        LinearLayout card1 = createCard("1. 状态总览与一键修复");
        pillSecure = createStatusRow(card1, "WRITE_SECURE_SETTINGS 授权");
        pillVis = createStatusRow(card1, "系统默认数字助理 (VIS)");
        pillA11y = createStatusRow(card1, "无障碍拦截与按键引擎");
        pillBattery = createStatusRow(card1, "后台省电白名单");

        // Dynamic warning: GVoice Air conflict
        boxConflictWarn = new LinearLayout(this);
        boxConflictWarn.setOrientation(LinearLayout.VERTICAL);
        boxConflictWarn.setBackground(createRoundedBg(colorWarnBg, Color.TRANSPARENT, dp(10)));
        boxConflictWarn.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams conflictLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        conflictLp.topMargin = dp(8);
        boxConflictWarn.setLayoutParams(conflictLp);
        TextView tvConflict = new TextView(this);
        tvConflict.setText("⚠️ 检测到 GVoice Air 无障碍同时开启，可能引发音量键与小布双倍触发，建议前往无障碍关闭 GVoice Air。");
        tvConflict.setTextColor(colorWarnFg);
        tvConflict.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        boxConflictWarn.addView(tvConflict);
        LinearLayout conflictBtnRow = createButtonRow();
        conflictBtnRow.addView(createActionButton("前往无障碍关闭 GVoice Air", false, v ->
                AssistantLockGuard.openAccessibilitySettings(this)));
        boxConflictWarn.addView(conflictBtnRow);
        boxConflictWarn.setVisibility(View.GONE);
        card1.addView(boxConflictWarn);

        // Dynamic warning: ColorOS Developer Options "禁止权限监控"
        boxColorOsPermWarn = new LinearLayout(this);
        boxColorOsPermWarn.setOrientation(LinearLayout.VERTICAL);
        boxColorOsPermWarn.setBackground(createRoundedBg(colorWarnBg, Color.TRANSPARENT, dp(10)));
        boxColorOsPermWarn.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams permLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        permLp.topMargin = dp(8);
        boxColorOsPermWarn.setLayoutParams(permLp);
        TextView tvPermWarn = new TextView(this);
        tvPermWarn.setText("⚠️ ColorOS 17 必看：OPPO 已将「禁止权限监控」改名为「禁用系统优化」（位于开发者选项 → 应用分类末尾、停用子进程限制下方；中文系统默认隐藏，需先执行 adb shell settings put secure system_opt_enable 1 显示；授权完可随时关回）。");
        tvPermWarn.setTextColor(colorWarnFg);
        tvPermWarn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        boxColorOsPermWarn.addView(tvPermWarn);
        LinearLayout permBtnRow = createButtonRow();
        permBtnRow.addView(createActionButton("打开开发者选项 (开启“禁用系统优化”)", false, v ->
                AssistantLockGuard.openDeveloperOptions(this)));
        boxColorOsPermWarn.addView(permBtnRow);
        boxColorOsPermWarn.setVisibility(View.GONE);
        card1.addView(boxColorOsPermWarn);

        LinearLayout fixRow1 = createButtonRow();
        fixRow1.addView(createActionButton("一键锁定/唤醒 Google", true, v -> {
            if (!AssistantLockGuard.hasWriteSecureSettings(this)) {
                toast("请先使用下方 ADB 命令完成一次免 Root 授权");
                return;
            }
            new Thread(() -> {
                boolean ok = AssistantLockGuard.rebindGoogleVis(getApplicationContext(), "手动一键锁定并唤醒");
                runOnUiThread(() -> {
                    toast(ok ? "已锁定并重新唤醒 Google VIS 服务" : "锁定失败，请查看诊断日志");
                    refreshAllStates();
                });
            }, "assistguard-rebind").start();
        }));
        fixRow1.addView(createSpacer(dp(8)));
        fixRow1.addView(createActionButton("一键开启/自愈无障碍", true, v -> {
            if (AssistantLockGuard.hasWriteSecureSettings(this)) {
                boolean ok = AssistantLockGuard.healAccessibility(this, "手动一键自愈", true);
                toast(ok ? "已激活无障碍服务" : "激活失败，正在跳转系统设置");
                if (!ok) {
                    AssistantLockGuard.openAccessibilitySettings(this);
                }
                handler.postDelayed(this::refreshAllStates, 500L);
            } else {
                AssistantLockGuard.openAccessibilitySettings(this);
            }
        }));
        card1.addView(fixRow1);

        LinearLayout fixRow2 = createButtonRow();
        fixRow2.addView(createActionButton("系统隐藏默认助理页", false, v ->
                AssistantLockGuard.openHiddenDefaultAssistantPage(this)));
        fixRow2.addView(createSpacer(dp(8)));
        fixRow2.addView(createActionButton("申请省电白名单", false, v ->
                AssistantLockGuard.requestIgnoreBatteryOptimization(this)));
        card1.addView(fixRow2);
        container.addView(card1);

        // Card 2: Instant Test
        LinearLayout card2 = createCard("2. 立即体验测试 (原生 VIS 秒弹悬浮栏 & 圈选)");
        TextView testHint = createHintText("原生 VIS ~210ms 秒弹 Gemini 底部悬浮栏（自动修复僵死绑定），支持 22ms 谷歌圈选与 Live 屏幕共享。");
        card2.addView(testHint);

        LinearLayout testRow = createButtonRow();
        testRow.addView(createActionButton("测试当前目标 AI", true, v ->
                VisTriggerEngine.triggerAsync(this, Prefs.getVoiceTarget(this), "主界面测试", false, res ->
                        toast((res.ok ? "成功: " : "失败: ") + res.channel + " (" + res.elapsedMs + "ms)"))));
        testRow.addView(createSpacer(dp(8)));
        testRow.addView(createActionButton("测试 谷歌圈选 (CTS)", true, v ->
                VisTriggerEngine.triggerAsync(this, Prefs.TARGET_CTS, "主界面圈选测试", false, res ->
                        toast((res.ok ? "成功: " : "失败: ") + res.channel + " (" + res.elapsedMs + "ms)"))));
        card2.addView(testRow);

        LinearLayout testRow2 = createButtonRow();
        testRow2.addView(createActionButton("直达 Gemini Live", false, v ->
                VisTriggerEngine.triggerAsync(this, Prefs.TARGET_GEMINI_LIVE, "主界面Live直达", false, res ->
                        toast((res.ok ? "已启动: " : "失败: ") + res.channel))));
        testRow2.addView(createSpacer(dp(8)));
        testRow2.addView(createActionButton("直达 Live 全屏识别", false, v ->
                VisTriggerEngine.triggerAsync(this, Prefs.TARGET_GEMINI_LIVE_SCREEN, "主界面Live全屏", false, res ->
                        toast((res.ok ? "已启动: " : "失败: ") + res.channel))));
        card2.addView(testRow2);
        container.addView(card2);

        // Card 3: Target AI & Anti-Tamper Guard
        LinearLayout card3 = createCard("3. 目标 AI 与防篡改守护");
        LinearLayout targetRow = new LinearLayout(this);
        targetRow.setOrientation(LinearLayout.HORIZONTAL);
        targetRow.setGravity(Gravity.CENTER_VERTICAL);
        targetRow.setPadding(0, dp(4), 0, dp(10));

        LinearLayout targetTexts = new LinearLayout(this);
        targetTexts.setOrientation(LinearLayout.VERTICAL);
        targetTexts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView targetTitle = new TextView(this);
        targetTitle.setText("默认唤起目标 AI");
        targetTitle.setTextColor(colorTextPrimary);
        targetTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        targetTitle.setTypeface(Typeface.DEFAULT_BOLD);
        targetTexts.addView(targetTitle);

        tvTargetValue = new TextView(this);
        tvTargetValue.setTextColor(colorAccent);
        tvTargetValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        targetTexts.addView(tvTargetValue);
        targetRow.addView(targetTexts);

        Button btnPickTarget = createCompactButton("切换目标", v -> showTargetPickerDialog());
        targetRow.addView(btnPickTarget);
        card3.addView(targetRow);

        swAntiTamper = createSwitchRow(card3,
                "实时防小布篡改锁定 (ContentObserver)",
                "毫秒级监听系统默认助理，小布或更新重置后立即夺回 Google VIS",
                checked -> {
                    Prefs.setAntiTamperLock(this, checked);
                    if (checked && AssistantLockGuard.hasWriteSecureSettings(this)) {
                        AssistantLockGuard.enforceLockedAssistant(this, "开启防篡改锁定");
                    }
                    refreshAllStates();
                });

        swAutoHeal = createSwitchRow(card3,
                "无障碍被杀自动自愈 (对抗 ColorOS 巡检)",
                "对抗重启解锁后 1 秒 ColorOS 自动关闭侧载无障碍，保留其它无障碍项",
                checked -> {
                    Prefs.setAutoHealA11y(this, checked);
                    if (checked && AssistantLockGuard.hasWriteSecureSettings(this)
                            && !AssistAccessibilityService.isRunning()) {
                        AssistantLockGuard.healAccessibility(this, "开启自动自愈", false);
                    }
                    refreshAllStates();
                });

        swKeepAlive = createSwitchRow(card3,
                "常驻守护通知栏 (含语音/圈选快捷按钮)",
                "保持实时防篡改监听存活，下拉通知栏可一键直达 AI 语音或圈选",
                checked -> {
                    Prefs.setKeepAliveFgs(this, checked);
                    if (checked) {
                        GuardForegroundService.ensureStarted(this);
                    } else {
                        GuardForegroundService.stop(this);
                    }
                    refreshAllStates();
                });
        container.addView(card3);

        // Card 4: Xiaobu Interception & Zero-Flash Volume Keys
        LinearLayout card4 = createCard("4. 小布拦截 & 零闪烁音量键");
        swInterceptVoice = createSwitchRow(card4,
                "长按电源键 / “小布小布” 自动拦截转接",
                "检测到小布语音浮窗立即返回关闭 + 释放麦克风焦点 + 弹出目标 AI",
                checked -> Prefs.setInterceptXiaobuVoice(this, checked));

        swInterceptScreen = createSwitchRow(card4,
                "小布一键问屏 / 识屏 自动换谷歌圈选",
                "原生适配 ColorOS 17 (viewtalk / colordirectservice)，绝不影响三指截屏",
                checked -> Prefs.setInterceptXiaobuScreen(this, checked));

        swVolCombo = createSwitchRow(card4,
                "音量+ & 音量- 同按：零闪烁唤起目标 AI",
                "完全绕过小布硬编码，0 闪烁直接弹出 Google/Gemini 语音浮层",
                checked -> {
                    Prefs.setVolComboEnabled(this, checked);
                    AssistAccessibilityService.syncKeyFilterFlag();
                });

        swVolUpLong = createSwitchRow(card4,
                "长按音量+ (0.42s)：零闪烁谷歌圈选即搜",
                "短按仍正常调高音量，长按直接启动原生 Circle to Search",
                checked -> {
                    Prefs.setVolUpLongEnabled(this, checked);
                    AssistAccessibilityService.syncKeyFilterFlag();
                });

        swVolDownLong = createSwitchRow(card4,
                "长按音量- (0.42s)：零闪烁唤起目标 AI",
                "默认关闭以保留长按音量-连续静音；开启后短按仍正常降低音量",
                checked -> {
                    Prefs.setVolDownLongEnabled(this, checked);
                    AssistAccessibilityService.syncKeyFilterFlag();
                });

        swVibrate = createSwitchRow(card4,
                "触发震动反馈",
                "成功唤起语音浮层或圈选时给予轻触震动确认",
                checked -> Prefs.setVibrateEnabled(this, checked));

        swHideRecents = createSwitchRow(card4,
                "从最近任务列表隐藏本应用",
                "开启后多任务卡片中不显示主界面，减少误划清理",
                checked -> {
                    Prefs.setHideRecents(this, checked);
                    applyHideRecents(checked);
                });

        LinearLayout captureRow = createButtonRow();
        btnCapture = createActionButton("15秒捕捉新弹窗包名 (适配未来更新)", false, v -> startWindowCapture());
        captureRow.addView(btnCapture);
        card4.addView(captureRow);
        container.addView(card4);

        // Card 5: ADB Grant & Live Log
        LinearLayout card5 = createCard("5. 免 Root 一次性 ADB 授权 & 诊断日志");
        TextView adbHint = createHintText("提示：ColorOS 17 请先执行第 1 条命令显示「禁用系统优化」，在「开发者选项 → 应用」中开启它后再执行后续授权命令（授权完可随时关回，重启不失效）：");
        card5.addView(adbHint);

        TextView adbCmdBox = new TextView(this);
        adbCmdBox.setText(AssistantLockGuard.buildAdbGrantCommand(this));
        adbCmdBox.setTextColor(colorTextPrimary);
        adbCmdBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        adbCmdBox.setTypeface(Typeface.MONOSPACE);
        adbCmdBox.setBackground(createRoundedBg(colorCodeBg, colorStroke, dp(8)));
        adbCmdBox.setPadding(dp(10), dp(10), dp(10), dp(10));
        adbCmdBox.setTextIsSelectable(true);
        card5.addView(adbCmdBox);

        LinearLayout adbBtnRow = createButtonRow();
        adbBtnRow.addView(createActionButton("复制 ADB 授权命令", false, v ->
                copyText("AssistGuard ADB Grant", AssistantLockGuard.buildAdbGrantCommand(this), "已复制 ADB 授权命令")));
        card5.addView(adbBtnRow);

        TextView logHeader = new TextView(this);
        logHeader.setText("实时运行与拦截日志");
        logHeader.setTextColor(colorTextPrimary);
        logHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        logHeader.setTypeface(Typeface.DEFAULT_BOLD);
        logHeader.setPadding(0, dp(10), 0, dp(6));
        card5.addView(logHeader);

        tvLogBox = new TextView(this);
        tvLogBox.setText(DiagLog.dumpText());
        tvLogBox.setTextColor(colorTextSecondary);
        tvLogBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvLogBox.setTypeface(Typeface.MONOSPACE);
        tvLogBox.setBackground(createRoundedBg(colorCodeBg, colorStroke, dp(8)));
        tvLogBox.setPadding(dp(10), dp(10), dp(10), dp(10));
        tvLogBox.setMinLines(6);
        tvLogBox.setTextIsSelectable(true);
        card5.addView(tvLogBox);

        LinearLayout logBtnRow = createButtonRow();
        logBtnRow.addView(createActionButton("复制诊断日志", false, v ->
                copyText("AssistGuard Log", DiagLog.dumpText(), "已复制诊断日志")));
        logBtnRow.addView(createSpacer(dp(8)));
        logBtnRow.addView(createActionButton("清空日志", false, v -> {
            DiagLog.clear(this);
            toast("日志已清空");
        }));
        card5.addView(logBtnRow);
        container.addView(card5);

        scroll.addView(container);
        return scroll;
    }

    private void refreshAllStates() {
        refreshStatusPillsOnly();
        if (tvTargetValue != null) {
            AiTarget target = AiTarget.find(Prefs.getVoiceTarget(this));
            String installedTag = target.isInstalled(this) ? "已安装" : "未安装";
            tvTargetValue.setText(target.displayName + " (" + installedTag + ")");
        }
        setSwitchQuiet(swAntiTamper, Prefs.isAntiTamperLock(this));
        setSwitchQuiet(swAutoHeal, Prefs.isAutoHealA11y(this));
        setSwitchQuiet(swKeepAlive, Prefs.isKeepAliveFgs(this));
        setSwitchQuiet(swInterceptVoice, Prefs.isInterceptXiaobuVoice(this));
        setSwitchQuiet(swInterceptScreen, Prefs.isInterceptXiaobuScreen(this));
        setSwitchQuiet(swVolCombo, Prefs.isVolComboEnabled(this));
        setSwitchQuiet(swVolUpLong, Prefs.isVolUpLongEnabled(this));
        setSwitchQuiet(swVolDownLong, Prefs.isVolDownLongEnabled(this));
        setSwitchQuiet(swVibrate, Prefs.isVibrateEnabled(this));
        setSwitchQuiet(swHideRecents, Prefs.isHideRecents(this));
        if (tvLogBox != null) {
            tvLogBox.setText(DiagLog.dumpText());
        }
    }

    private void refreshStatusPillsOnly() {
        boolean hasWrite = AssistantLockGuard.hasWriteSecureSettings(this);
        updatePill(pillSecure, hasWrite ? "已授权" : "未授权(需ADB)", hasWrite ? 2 : 0);

        boolean visLocked = AssistantLockGuard.isGoogleVisLocked(this);
        String visDesc = AssistantLockGuard.describeCurrentAssistant(this);
        updatePill(pillVis, visLocked ? "Google VIS 已锁定" : visDesc, visLocked ? 2 : 0);

        boolean a11yRunning = AssistAccessibilityService.isRunning();
        boolean a11yEnabled = AssistantLockGuard.isAccessibilityEnabledInSettings(this);
        if (a11yRunning) {
            updatePill(pillA11y, "运行中", 2);
        } else if (a11yEnabled) {
            updatePill(pillA11y, "待重连", 1);
        } else {
            updatePill(pillA11y, "未开启", 0);
        }

        boolean batteryOk = AssistantLockGuard.isIgnoringBatteryOptimizations(this);
        updatePill(pillBattery, batteryOk ? "已加入白名单" : "建议加入", batteryOk ? 2 : 1);

        if (boxConflictWarn != null) {
            boxConflictWarn.setVisibility(
                    AssistantLockGuard.hasConflictingGVoiceAccessibility(this) ? View.VISIBLE : View.GONE);
        }
        if (boxColorOsPermWarn != null) {
            boolean needPermHint = !hasWrite && AssistantLockGuard.isColorOsPermissionMonitoringActive();
            boxColorOsPermWarn.setVisibility(needPermHint ? View.VISIBLE : View.GONE);
        }
    }

    private void showTargetPickerDialog() {
        List<AiTarget> targets = AiTarget.all();
        String[] labels = new String[targets.size()];
        String curId = Prefs.getVoiceTarget(this);
        int checkedIndex = 0;
        for (int i = 0; i < targets.size(); i++) {
            AiTarget item = targets.get(i);
            labels[i] = item.displayName + (item.isInstalled(this) ? " [已装]" : " [未装]");
            if (item.id.equals(curId)) {
                checkedIndex = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("选择默认唤起目标 AI")
                .setSingleChoiceItems(labels, checkedIndex, (dialog, which) -> {
                    AiTarget selected = targets.get(which);
                    Prefs.setVoiceTarget(this, selected.id);
                    DiagLog.ok("已切换默认唤起目标: " + selected.displayName);
                    if (Prefs.isKeepAliveFgs(this)) {
                        GuardForegroundService.ensureStarted(this);
                    }
                    refreshAllStates();
                    dialog.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void startWindowCapture() {
        if (!AssistAccessibilityService.isRunning()) {
            toast("请先开启无障碍拦截引擎后再捕捉包名");
            return;
        }
        btnCapture.setEnabled(false);
        btnCapture.setText("正在监听弹窗(15秒内请长按电源键或呼出问屏)...");
        toast("请在 15 秒内呼出要拦截的助手/问屏浮窗");
        AssistAccessibilityService.startPackageCapture(15_000L, new AssistAccessibilityService.CaptureCallback() {
            @Override
            public void onCaptured(String pkg, String cls) {
                btnCapture.setEnabled(true);
                btnCapture.setText("15秒捕捉新弹窗包名 (适配未来更新)");
                showCapturedPkgDialog(pkg, cls);
            }

            @Override
            public void onTimeout() {
                btnCapture.setEnabled(true);
                btnCapture.setText("15秒捕捉新弹窗包名 (适配未来更新)");
                toast("15 秒捕捉已结束，未检测到新弹窗");
            }
        });
    }

    private void showCapturedPkgDialog(String pkg, String cls) {
        new AlertDialog.Builder(this)
                .setTitle("捕获到新弹窗包名")
                .setMessage("包名：" + pkg + "\n类名：" + cls + "\n\n请选择要加入的拦截规则：")
                .setPositiveButton("加入语音拦截", (d, w) -> {
                    Prefs.addCustomVoicePkg(this, pkg);
                    DiagLog.ok("已添加到自定义语音拦截列表: " + pkg);
                    toast("已加入语音拦截: " + pkg);
                })
                .setNeutralButton("加入问屏/圈选拦截", (d, w) -> {
                    Prefs.addCustomScreenPkg(this, pkg);
                    DiagLog.ok("已添加到自定义问屏拦截列表: " + pkg);
                    toast("已加入问屏拦截: " + pkg);
                })
                .setNegativeButton("忽略", null)
                .show();
    }

    private void applyHideRecents(boolean hide) {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.AppTask> tasks = am.getAppTasks();
                if (tasks != null) {
                    for (ActivityManager.AppTask task : tasks) {
                        task.setExcludeFromRecents(hide);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private LinearLayout createCard(String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(createRoundedBg(colorCard, colorStroke, dp(14)));
        int p = dp(14);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);

        TextView tv = new TextView(this);
        tv.setText(heading);
        tv.setTextColor(colorTextPrimary);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(10));
        card.addView(tv);
        return card;
    }

    private TextView createStatusRow(LinearLayout parent, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));

        TextView tvLabel = new TextView(this);
        tvLabel.setText(label);
        tvLabel.setTextColor(colorTextPrimary);
        tvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tvLabel);

        TextView pill = new TextView(this);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setPadding(dp(10), dp(4), dp(10), dp(4));
        row.addView(pill);

        parent.addView(row);
        return pill;
    }

    private void updatePill(TextView pill, String text, int state) {
        if (pill == null) {
            return;
        }
        int bg = state == 2 ? colorGreenBg : (state == 1 ? colorWarnBg : colorDangerBg);
        int fg = state == 2 ? colorGreenFg : (state == 1 ? colorWarnFg : colorDangerFg);
        pill.setText(text);
        pill.setTextColor(fg);
        pill.setBackground(createRoundedBg(bg, Color.TRANSPARENT, dp(12)));
    }

    private Switch createSwitchRow(LinearLayout parent, String title, String desc, SwitchListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        texts.setPadding(0, 0, dp(10), 0);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(colorTextPrimary);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(tvTitle);

        TextView tvDesc = new TextView(this);
        tvDesc.setText(desc);
        tvDesc.setTextColor(colorTextSecondary);
        tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvDesc.setPadding(0, dp(2), 0, 0);
        texts.addView(tvDesc);

        Switch sw = new Switch(this);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchEvents) {
                return;
            }
            listener.onChanged(isChecked);
        });

        row.addView(texts);
        row.addView(sw);
        parent.addView(row);
        return sw;
    }

    private void setSwitchQuiet(Switch sw, boolean checked) {
        if (sw == null) {
            return;
        }
        suppressSwitchEvents = true;
        try {
            sw.setChecked(checked);
        } finally {
            suppressSwitchEvents = false;
        }
    }

    private TextView createHintText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(colorTextSecondary);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setPadding(0, 0, 0, dp(8));
        return tv;
    }

    private LinearLayout createButtonRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    private Button createActionButton(String text, boolean primary, View.OnClickListener click) {
        Button btn = new Button(this);
        btn.setAllCaps(false);
        btn.setText(text);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setTextColor(primary ? Color.WHITE : colorTextPrimary);
        btn.setBackground(createRoundedBg(
                primary ? colorAccent : (darkMode ? Color.parseColor("#334155") : Color.parseColor("#E2E8F0")),
                Color.TRANSPARENT, dp(10)));
        btn.setMinimumHeight(dp(40));
        btn.setPadding(dp(10), dp(8), dp(10), dp(8));
        btn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btn.setOnClickListener(click);
        return btn;
    }

    private Button createCompactButton(String text, View.OnClickListener click) {
        Button btn = new Button(this);
        btn.setAllCaps(false);
        btn.setText(text);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setTextColor(Color.WHITE);
        btn.setBackground(createRoundedBg(colorAccent, Color.TRANSPARENT, dp(10)));
        btn.setPadding(dp(14), dp(6), dp(14), dp(6));
        btn.setMinimumHeight(dp(36));
        btn.setOnClickListener(click);
        return btn;
    }

    private View createSpacer(int widthPx) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(widthPx, 1));
        return v;
    }

    private GradientDrawable createRoundedBg(int fillColor, int strokeColor, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        if (strokeColor != Color.TRANSPARENT) {
            d.setStroke(dp(1), strokeColor);
        }
        return d;
    }

    private void copyText(String label, String text, String okToast) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text));
                toast(okToast);
            }
        } catch (Throwable ignored) {
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private interface SwitchListener {
        void onChanged(boolean checked);
    }
}
