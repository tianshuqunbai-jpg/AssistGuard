package io.github.assistguard.core;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.assistguard.service.AssistAccessibilityService;
import io.github.assistguard.ui.MainActivity;

public final class VisTriggerEngine {
    public interface Callback {
        void onResult(TriggerResult result);
    }

    public static final class TriggerResult {
        public final boolean ok;
        public final String targetName;
        public final String channel;
        public final String detail;
        public final long elapsedMs;

        public TriggerResult(boolean ok, String targetName, String channel, String detail, long elapsedMs) {
            this.ok = ok;
            this.targetName = targetName;
            this.channel = channel;
            this.detail = detail;
            this.elapsedMs = elapsedMs;
        }
    }

    private static final int VIS_OK = 1;
    private static final int VIS_RETRYABLE = 0;
    private static final int VIS_FATAL = -1;

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "assistguard-trigger");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean bypassDone = false;
    private static volatile long lastVisRebindUptimeMs = 0L;
    private static volatile long lastTriggerUptimeMs = 0L;

    private VisTriggerEngine() {
    }

    public static void ensureHiddenApiBypass() {
        if (bypassDone || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return;
        }
        try {
            HiddenApiBypass.addHiddenApiExemptions("L", "I");
            bypassDone = true;
        } catch (Throwable t) {
            DiagLog.warn("HiddenApiBypass 初始化异常: " + t.getClass().getSimpleName());
        }
    }

    public static void triggerAsync(Context context, String targetId, String source,
                                    boolean fromBackground, Callback callback) {
        if (context == null || targetId == null || targetId.isEmpty()) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastTriggerUptimeMs < 280L) {
            return;
        }
        lastTriggerUptimeMs = now;
        Context app = context.getApplicationContext();
        EXEC.execute(() -> {
            TriggerResult res = triggerSync(app, targetId, source, fromBackground);
            if (callback != null) {
                MAIN.post(() -> callback.onResult(res));
            }
        });
    }

    public static TriggerResult triggerSync(Context context, String targetId, String source, boolean fromBackground) {
        long start = SystemClock.elapsedRealtime();
        DiagLog.init(context);
        ensureHiddenApiBypass();

        if (Prefs.isVibrateEnabled(context)) {
            hapticTick(context);
        }

        AiTarget target = AiTarget.find(targetId);
        if (Prefs.TARGET_GEMINI_LIVE.equals(target.id)) {
            return runGeminiLiveFlow(context, target, AssistAccessibilityService.LIVE_MODE_VOICE, source, fromBackground, start);
        }
        if (Prefs.TARGET_GEMINI_LIVE_SCREEN.equals(target.id)) {
            return runGeminiLiveFlow(context, target, AssistAccessibilityService.LIVE_MODE_SCREEN, source, fromBackground, start);
        }
        if (Prefs.TARGET_GEMINI_LIVE_VIDEO.equals(target.id)) {
            return runGeminiLiveFlow(context, target, AssistAccessibilityService.LIVE_MODE_VIDEO, source, fromBackground, start);
        }
        if (Prefs.TARGET_GOOGLE_VIS.equals(target.id)) {
            return runGoogleVoiceOverlay(context, target, source, fromBackground, start);
        }
        if (Prefs.TARGET_CTS.equals(target.id)) {
            return runCircleToSearch(context, target, source, fromBackground, start);
        }
        return runThirdPartyTarget(context, target, source, fromBackground, start);
    }

    private static TriggerResult runGeminiLiveFlow(Context context, AiTarget target, int liveMode,
                                                   String source, boolean fromBackground, long startMs) {
        StringBuilder sb = new StringBuilder();
        if (!AiTarget.isPackageInstalled(context.getPackageManager(), AssistantLockGuard.PKG_GOOGLE)) {
            sb.append("未安装 Google 应用; ");
            return finish(false, source, target.shortName, "未安装 Google/Gemini", sb, startMs);
        }

        if (AssistAccessibilityService.isRunning()) {
            AssistAccessibilityService.armGeminiLiveFlow(liveMode);
            sb.append("已武装Live直达状态机(mode=").append(liveMode).append("); ");
        } else {
            sb.append("无障碍未运行(仅打开Gemini主界面); ");
        }

        // Open Gemini zero-state ("我们重点关注什么？") where the "打开 Gemini Live" button is always present
        Intent zeroStateIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com/app"))
                .setPackage(AssistantLockGuard.PKG_GOOGLE);
        if (launchActivityRobust(context, zeroStateIntent, AssistantLockGuard.PKG_GOOGLE,
                fromBackground, "GeminiZeroState", sb)) {
            return finish(true, source, target.shortName, target.shortName + " 直达", sb, startMs);
        }

        Intent bardIntent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(
                        "com.google.android.apps.bard",
                        "com.google.android.apps.bard.shellapp.BardEntryPointActivity"));
        if (AiTarget.isPackageInstalled(context.getPackageManager(), "com.google.android.apps.bard")
                && launchActivityRobust(context, bardIntent, "com.google.android.apps.bard",
                fromBackground, "GeminiBard", sb)) {
            return finish(true, source, target.shortName, target.shortName + " (Bard兜底)", sb, startMs);
        }
        return finish(false, source, target.shortName, "无法打开 Gemini", sb, startMs);
    }

    private static TriggerResult runGoogleVoiceOverlay(Context context, AiTarget target,
                                                       String source, boolean fromBackground, long startMs) {
        StringBuilder sb = new StringBuilder();
        ensureGoogleVisReady(context, sb);

        boolean wasMainFocused = MainActivity.isMainWindowFocused();
        long firstCallAt = SystemClock.uptimeMillis();
        if (tryVisSessionWithRetry(false, 2, sb)) {
            if (waitForGoogleOverlay(firstCallAt, wasMainFocused, 700L)) {
                return finish(true, source, target.shortName, "VIS 原生底部悬浮栏 (Floaty)", sb, startMs);
            }
            sb.append("首次VIS未弹浮层(疑mService=null僵死); ");
        }

        // Self-heal ColorOS zombie VIS binding (mBound=true, mService=null) automatically
        long now = SystemClock.uptimeMillis();
        if (AssistantLockGuard.hasWriteSecureSettings(context) && (now - lastVisRebindUptimeMs > 25_000L)) {
            lastVisRebindUptimeMs = now;
            if (AssistantLockGuard.rebindGoogleVis(context, "触发自愈重绑")) {
                sb.append("自动重绑VIS唤醒; ");
                try {
                    Thread.sleep(380L);
                } catch (InterruptedException ignored) {
                }
                long retryCallAt = SystemClock.uptimeMillis();
                if (tryVisSessionWithRetry(false, 2, sb)
                        && waitForGoogleOverlay(retryCallAt, wasMainFocused, 800L)) {
                    return finish(true, source, target.shortName, "VIS 原生底部悬浮栏 (重绑自愈)", sb, startMs);
                }
                sb.append("重绑后VIS仍未弹浮层->降级Gemini; ");
            }
        }

        Intent bardIntent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(
                        "com.google.android.apps.bard",
                        "com.google.android.apps.bard.shellapp.BardEntryPointActivity"));
        if (AiTarget.isPackageInstalled(context.getPackageManager(), "com.google.android.apps.bard")
                && launchActivityRobust(context, bardIntent, "com.google.android.apps.bard",
                fromBackground, "GeminiBard", sb)) {
            return finish(true, source, target.shortName, "Gemini 主页兜底", sb, startMs);
        }

        Intent handsFreeIntent = new Intent("android.intent.action.VOICE_COMMAND")
                .setComponent(new ComponentName(
                        AssistantLockGuard.PKG_GOOGLE,
                        "com.google.android.voicesearch.handsfree.HandsFreeActivity"));
        if (launchActivityRobust(context, handsFreeIntent, AssistantLockGuard.PKG_GOOGLE,
                fromBackground, "HandsFree", sb)) {
            return finish(true, source, target.shortName, "Google 语音直达", sb, startMs);
        }

        Intent voiceFallback = new Intent("android.intent.action.VOICE_COMMAND")
                .setPackage(AssistantLockGuard.PKG_GOOGLE);
        if (launchActivityRobust(context, voiceFallback, AssistantLockGuard.PKG_GOOGLE,
                fromBackground, "GoogleVoiceCmd", sb)) {
            return finish(true, source, target.shortName, "Google Voice Intent 兜底", sb, startMs);
        }
        return finish(false, source, target.shortName, "全部通道失败", sb, startMs);
    }

    private static boolean waitForGoogleOverlay(long callStartUptime, boolean wasMainFocused, long timeoutMs) {
        long deadline = SystemClock.uptimeMillis() + timeoutMs;
        boolean a11yRunning = AssistAccessibilityService.isRunning();
        while (SystemClock.uptimeMillis() < deadline) {
            if (a11yRunning) {
                if (AssistAccessibilityService.hasGoogleOverlayAppearedSince(callStartUptime)) {
                    return true;
                }
            } else if (wasMainFocused && !MainActivity.isMainWindowFocused()) {
                return true;
            }
            try {
                Thread.sleep(45L);
            } catch (InterruptedException ignored) {
                break;
            }
        }
        // If accessibility service isn't running and trigger came from background, trust VIS_Direct=true
        return !a11yRunning && !wasMainFocused;
    }

    private static TriggerResult runCircleToSearch(Context context, AiTarget target,
                                                   String source, boolean fromBackground, long startMs) {
        StringBuilder sb = new StringBuilder();
        ensureGoogleVisReady(context, sb);

        if (tryVisSessionWithRetry(true, 3, sb)) {
            return finish(true, source, target.shortName, "VIS 原生圈选 (CTS)", sb, startMs);
        }

        Intent[] lensFallbacks = new Intent[]{
                new Intent().setComponent(new ComponentName(
                        AssistantLockGuard.PKG_GOOGLE,
                        "com.google.android.apps.search.lens.LensExportedActivity")),
                new Intent("com.google.android.apps.lens.START_LENS").setPackage(AssistantLockGuard.PKG_GOOGLE)
        };
        for (int i = 0; i < lensFallbacks.length; i++) {
            if (launchActivityRobust(context, lensFallbacks[i], AssistantLockGuard.PKG_GOOGLE,
                    fromBackground, "Lens#" + i, sb)) {
                return finish(true, source, target.shortName, "Google Lens 兜底", sb, startMs);
            }
        }
        return finish(false, source, target.shortName, "圈选未触发", sb, startMs);
    }

    private static TriggerResult runThirdPartyTarget(Context context, AiTarget target,
                                                     String source, boolean fromBackground, long startMs) {
        StringBuilder sb = new StringBuilder();
        String pkg = target.findInstalledPackage(context);
        if (pkg.isEmpty()) {
            sb.append("未安装 ").append(target.candidatePackages).append("; ");
            return finish(false, source, target.shortName, "应用未安装", sb, startMs);
        }

        if (Prefs.TARGET_GEMINI_APP.equals(target.id)) {
            Intent[] intents = new Intent[]{
                    new Intent("android.intent.action.VOICE_COMMAND").setPackage(pkg),
                    new Intent("android.intent.action.ASSIST").setPackage(pkg),
                    buildLaunchIntent(context, pkg)
            };
            for (int i = 0; i < intents.length; i++) {
                if (launchActivityRobust(context, intents[i], pkg, fromBackground, "Gemini#" + i, sb)) {
                    return finish(true, source, target.shortName, "直达 Gemini", sb, startMs);
                }
            }
            return finish(false, source, target.shortName, "启动失败", sb, startMs);
        }

        if (Prefs.TARGET_CHATGPT.equals(target.id)) {
            ComponentName voiceAct = findExportedVoiceActivity(context, pkg);
            if (voiceAct != null && launchActivityRobust(context, new Intent().setComponent(voiceAct),
                    pkg, fromBackground, "ChatGPTVoice", sb)) {
                return finish(true, source, target.shortName, "ChatGPT 语音入口", sb, startMs);
            }
            if (launchActivityRobust(context, new Intent("android.intent.action.VOICE_COMMAND").setPackage(pkg),
                    pkg, fromBackground, "ChatGPTVoiceCmd", sb)) {
                return finish(true, source, target.shortName, "ChatGPT 语音指令", sb, startMs);
            }
        }

        if (Prefs.TARGET_CLAUDE.equals(target.id)) {
            Intent claudeOverlay = new Intent("android.intent.action.ASSIST")
                    .setComponent(new ComponentName(
                            "com.anthropic.claude",
                            "com.anthropic.claude.mainactivity.AssistantOverlayActivity"));
            if (launchActivityRobust(context, claudeOverlay, "com.anthropic.claude",
                    fromBackground, "ClaudeOverlay", sb)) {
                return finish(true, source, target.shortName, "Claude 悬浮助理", sb, startMs);
            }
        }

        if (Prefs.TARGET_GROK.equals(target.id)
                && AiTarget.isPackageInstalled(context.getPackageManager(), "ai.x.grok.bot")) {
            Intent grokOverlay = new Intent("android.intent.action.ASSIST")
                    .setComponent(new ComponentName(
                            "ai.x.grok.bot",
                            "expo.modules.nativehelpers.AssistTrampolineActivity"));
            if (launchActivityRobust(context, grokOverlay, "ai.x.grok.bot",
                    fromBackground, "GrokOverlay", sb)) {
                return finish(true, source, target.shortName, "Grok 悬浮助理", sb, startMs);
            }
        }

        if (launchActivityRobust(context, buildLaunchIntent(context, pkg), pkg, fromBackground, "Launch", sb)) {
            return finish(true, source, target.shortName, "直达 " + target.shortName, sb, startMs);
        }
        return finish(false, source, target.shortName, "无法启动 " + target.shortName, sb, startMs);
    }

    private static void ensureGoogleVisReady(Context context, StringBuilder sb) {
        if (AssistantLockGuard.isGoogleVisLocked(context)) {
            return;
        }
        if (AssistantLockGuard.hasWriteSecureSettings(context)
                && AssistantLockGuard.enforceLockedAssistant(context, "触发前热锁 Google VIS")) {
            sb.append("热锁GoogleVIS; ");
            try {
                Thread.sleep(170L);
            } catch (InterruptedException ignored) {
            }
        } else {
            sb.append("当前VIS非Google(").append(AssistantLockGuard.describeCurrentAssistant(context)).append("); ");
        }
    }

    private static boolean tryVisSessionWithRetry(boolean isCircleToSearch, int maxAttempts, StringBuilder sb) {
        int attempts = Math.max(1, maxAttempts);
        for (int i = 0; i < attempts; i++) {
            if (i > 0) {
                try {
                    Thread.sleep(i == 1 ? 200L : 280L);
                } catch (InterruptedException ignored) {
                }
                sb.append("重绑重试#").append(i + 1).append("; ");
            }
            int code = invokeVisShowSessionOnce(isCircleToSearch, sb);
            if (code == VIS_OK) {
                return true;
            }
            if (code == VIS_FATAL) {
                return false;
            }
        }
        return false;
    }

    private static int invokeVisShowSessionOnce(boolean isCircleToSearch, StringBuilder sb) {
        try {
            Bundle args = new Bundle();
            args.putLong("invocation_time_ms", SystemClock.elapsedRealtime());
            String attributionTag;
            if (isCircleToSearch) {
                args.putInt("omni.entry_point", 1);
                args.putBoolean("micts_trigger", true);
                attributionTag = "hyperOS_home";
            } else {
                args.putInt("invocation_type", 6);
                attributionTag = null;
            }

            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class)
                    .invoke(null, "voiceinteraction");
            if (binder == null) {
                sb.append("VIS:service=null; ");
                return VIS_FATAL;
            }

            Class<?> stubClass = Class.forName("com.android.internal.app.IVoiceInteractionManagerService$Stub");
            Class<?> iVisClass = Class.forName("com.android.internal.app.IVoiceInteractionManagerService");
            Object service = stubClass.getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (service == null) {
                sb.append("VIS:asInterface=null; ");
                return VIS_FATAL;
            }

            Object ret;
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    ret = HiddenApiBypass.invoke(iVisClass, service, "showSessionFromSession",
                            null, args, 7, attributionTag);
                } catch (Throwable first) {
                    try {
                        ret = iVisClass.getMethod("showSessionFromSession",
                                IBinder.class, Bundle.class, int.class, String.class)
                                .invoke(service, null, args, 7, attributionTag);
                    } catch (NoSuchMethodException e) {
                        ret = iVisClass.getMethod("showSessionFromSession",
                                IBinder.class, Bundle.class, int.class)
                                .invoke(service, null, args, 7);
                    }
                }
            } else {
                try {
                    ret = HiddenApiBypass.invoke(iVisClass, service, "showSessionFromSession",
                            null, args, 7);
                } catch (Throwable first) {
                    ret = iVisClass.getMethod("showSessionFromSession",
                            IBinder.class, Bundle.class, int.class)
                            .invoke(service, null, args, 7);
                }
            }

            boolean ok = Boolean.TRUE.equals(ret);
            sb.append("VIS_Direct=").append(ok).append("; ");
            return ok ? VIS_OK : VIS_RETRYABLE;
        } catch (Throwable t) {
            Throwable root = t.getCause() != null ? t.getCause() : t;
            sb.append("VIS_Err:").append(root.getClass().getSimpleName())
                    .append("(").append(shortMsg(root.getMessage())).append("); ");
            return VIS_FATAL;
        }
    }

    private static ComponentName findExportedVoiceActivity(Context context, String pkg) {
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(pkg, PackageManager.GET_ACTIVITIES);
            if (pi == null || pi.activities == null) {
                return null;
            }
            for (ActivityInfo ai : pi.activities) {
                if (ai != null && ai.enabled && ai.exported
                        && (ai.permission == null || ai.permission.isEmpty())) {
                    String lower = ai.name == null ? "" : ai.name.toLowerCase(Locale.ROOT);
                    if (lower.contains("voicemode") || lower.contains("voicechat") || lower.contains("voice_mode")) {
                        return new ComponentName(pkg, ai.name);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Intent buildLaunchIntent(Context context, String pkg) {
        PackageManager pm = context.getPackageManager();
        try {
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                return launch;
            }
        } catch (Throwable ignored) {
        }
        Intent fallback = new Intent(Intent.ACTION_MAIN);
        fallback.addCategory(Intent.CATEGORY_LAUNCHER);
        fallback.setPackage(pkg);
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ResolveInfo ri = pm.resolveActivity(fallback, 0);
            if (ri != null && ri.activityInfo != null) {
                fallback.setComponent(new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name));
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static boolean launchActivityRobust(Context context, Intent intent, String pkg,
                                                boolean fromBackground, String tag, StringBuilder sb) {
        if (intent == null) {
            return false;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (intent.getComponent() == null) {
            try {
                ResolveInfo ri = context.getPackageManager().resolveActivity(intent, 0);
                if (ri == null || ri.activityInfo == null) {
                    sb.append(tag).append(":noActivity; ");
                    return false;
                }
            } catch (Throwable ignored) {
            }
        }
        if (fromBackground && Build.VERSION.SDK_INT >= 34) {
            try {
                int reqCode = (pkg != null ? pkg.hashCode() : 19) & 0x7fff;
                PendingIntent pi = PendingIntent.getActivity(
                        context, reqCode, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Bundle opts = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                        .toBundle();
                pi.send(context, 0, null, null, null, null, opts);
                sb.append(tag).append("(BAL-PI)=OK; ");
                return true;
            } catch (Throwable t) {
                sb.append(tag).append("(PI-Err:").append(t.getClass().getSimpleName()).append("); ");
            }
        }
        try {
            context.startActivity(intent);
            sb.append(tag).append("=OK; ");
            return true;
        } catch (Throwable t) {
            sb.append(tag).append(":").append(t.getClass().getSimpleName()).append("; ");
            return false;
        }
    }

    private static void hapticTick(Context context) {
        try {
            Vibrator vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .build();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK), attrs);
                } else {
                    vibrator.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE), attrs);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static TriggerResult finish(boolean ok, String source, String targetName,
                                        String channel, StringBuilder sb, long startMs) {
        long elapsed = Math.max(1L, SystemClock.elapsedRealtime() - startMs);
        TriggerResult res = new TriggerResult(ok, targetName, channel, sb.toString(), elapsed);
        String msg = "[" + source + "] " + targetName + " -> " + channel + " (" + elapsed + "ms) | " + sb;
        if (ok) {
            DiagLog.ok(msg);
        } else {
            DiagLog.err(msg);
        }
        return res;
    }

    private static String shortMsg(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 64 ? s.substring(0, 64) : s;
    }
}
