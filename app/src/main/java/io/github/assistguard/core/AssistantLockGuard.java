package io.github.assistguard.core;

import android.Manifest;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import io.github.assistguard.service.AssistAccessibilityService;

public final class AssistantLockGuard {
    public static final String PKG_GOOGLE = "com.google.android.googlequicksearchbox";
    public static final String DEFAULT_GOOGLE_VIS =
            "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService";
    public static final String PKG_XIAOBU = "com.heytap.speechassist";

    private static final Object LOCK_BREAKER = new Object();
    private static final ArrayDeque<Long> ASSIST_WRITES = new ArrayDeque<>();
    private static final ArrayDeque<Long> A11Y_HEALS = new ArrayDeque<>();
    private static volatile long suppressObserverUntilUptime = 0L;

    public static boolean isVisRebinding() {
        return SystemClock.uptimeMillis() < suppressObserverUntilUptime;
    }

    private AssistantLockGuard() {
    }

    public static boolean hasWriteSecureSettings(Context context) {
        try {
            return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isIgnoringBatteryOptimizations(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String getCurrentAssistant(Context context) {
        try {
            String val = Settings.Secure.getString(context.getContentResolver(), "assistant");
            return val == null ? "" : val.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static String getCurrentVis(Context context) {
        try {
            String val = Settings.Secure.getString(context.getContentResolver(), "voice_interaction_service");
            return val == null ? "" : val.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static boolean isAssistScreenContextReady(Context context) {
        try {
            ContentResolver cr = context.getContentResolver();
            int structure = Settings.Secure.getInt(cr, "assist_structure_enabled", 1);
            int screenshot = Settings.Secure.getInt(cr, "assist_screenshot_enabled", 1);
            return structure == 1 && screenshot == 1;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static String resolveGoogleVisComponent(Context context) {
        try {
            Intent intent = new Intent("android.service.voice.VoiceInteractionService");
            intent.setPackage(PKG_GOOGLE);
            List<ResolveInfo> list = context.getPackageManager()
                    .queryIntentServices(intent, PackageManager.GET_META_DATA);
            if (list != null && !list.isEmpty()) {
                String fallback = null;
                for (ResolveInfo ri : list) {
                    if (ri.serviceInfo != null) {
                        ComponentName cn = new ComponentName(ri.serviceInfo.packageName, ri.serviceInfo.name);
                        String flat = cn.flattenToString();
                        if (flat.endsWith("GsaVoiceInteractionService")) {
                            return flat;
                        }
                        if (fallback == null) {
                            fallback = flat;
                        }
                    }
                }
                if (fallback != null) {
                    return fallback;
                }
            }
        } catch (Throwable ignored) {
        }
        return DEFAULT_GOOGLE_VIS;
    }

    public static boolean isSameComponent(String a, String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if (a.equals(b)) {
            return true;
        }
        ComponentName ca = ComponentName.unflattenFromString(a);
        ComponentName cb = ComponentName.unflattenFromString(b);
        return ca != null && ca.equals(cb);
    }

    public static boolean isGoogleVisLocked(Context context) {
        String expected = resolveGoogleVisComponent(context);
        String curAssist = getCurrentAssistant(context);
        String curVis = getCurrentVis(context);
        return isSameComponent(curAssist, expected)
                && isSameComponent(curVis, expected)
                && isAssistScreenContextReady(context);
    }

    public static String describeCurrentAssistant(Context context) {
        String vis = getCurrentVis(context);
        String assist = getCurrentAssistant(context);
        String effective = !vis.isEmpty() ? vis : assist;
        if (effective.isEmpty()) {
            return "未设置 (空)";
        }
        if (effective.startsWith(PKG_GOOGLE + "/")) {
            return "Google / Gemini VIS (已锁定)";
        }
        if (effective.startsWith(PKG_XIAOBU + "/")) {
            return "小布助手 (已劫持!)";
        }
        int slash = effective.indexOf('/');
        return slash > 0 ? effective.substring(0, slash) : effective;
    }

    public static boolean enforceLockedAssistant(Context context, String reason) {
        DiagLog.init(context);
        if (!hasWriteSecureSettings(context)) {
            DiagLog.warn("无法写入默认助理(" + reason + ")：尚未授予 WRITE_SECURE_SETTINGS");
            return false;
        }
        if (!AiTarget.isPackageInstalled(context.getPackageManager(), PKG_GOOGLE)) {
            DiagLog.warn("未检测到 Google 应用 (com.google.android.googlequicksearchbox)，跳过锁定");
            return false;
        }
        String target = resolveGoogleVisComponent(context);
        String curAssist = getCurrentAssistant(context);
        String curVis = getCurrentVis(context);
        boolean ctxReady = isAssistScreenContextReady(context);
        if (isSameComponent(curAssist, target) && isSameComponent(curVis, target) && ctxReady) {
            return true;
        }
        if (!allowWrite(ASSIST_WRITES, 5, 10_000L)) {
            DiagLog.warn("默认助理防篡改触发熔断(10秒内>5次)，暂缓写入");
            return false;
        }
        try {
            ContentResolver cr = context.getContentResolver();
            Settings.Secure.putString(cr, "assistant", target);
            Settings.Secure.putString(cr, "voice_interaction_service", target);
            Settings.Secure.putInt(cr, "assist_structure_enabled", 1);
            Settings.Secure.putInt(cr, "assist_screenshot_enabled", 1);
            String prev = !curAssist.equals(curVis)
                    ? ("assistant=" + shortLabel(curAssist) + ", vis=" + shortLabel(curVis))
                    : shortLabel(curAssist);
            DiagLog.ok("[防锁定夺回] " + reason + " | 原值=" + prev + " -> 已锁定为 Google VIS");
            return true;
        } catch (Throwable t) {
            DiagLog.err("写入默认助理失败(" + reason + "): " + t.getMessage());
            return false;
        }
    }

    /**
     * ColorOS 17 can leave VoiceInteractionManagerService stuck in a zombie state
     * (mBound=true, mService=null) where GsaVoiceInteractionService.onReady() never ran,
     * causing Google's ENTRYPOINT_SESSION to stay disabled. A brief "" -> target pulse
     * cleanly rebinds GsaVoiceInteractionService without Root.
     */
    public static boolean rebindGoogleVis(Context context, String reason) {
        DiagLog.init(context);
        if (!hasWriteSecureSettings(context)) {
            DiagLog.warn("无法重绑 Google VIS(" + reason + ")：尚未授予 WRITE_SECURE_SETTINGS");
            return false;
        }
        if (!AiTarget.isPackageInstalled(context.getPackageManager(), PKG_GOOGLE)) {
            DiagLog.warn("未检测到 Google 应用，跳过 VIS 重绑");
            return false;
        }
        String target = resolveGoogleVisComponent(context);
        suppressObserverUntilUptime = SystemClock.uptimeMillis() + 1200L;
        try {
            ContentResolver cr = context.getContentResolver();
            Settings.Secure.putString(cr, "voice_interaction_service", "");
            try {
                Thread.sleep(240L);
            } catch (InterruptedException ignored) {
            }
            Settings.Secure.putString(cr, "assistant", target);
            Settings.Secure.putString(cr, "voice_interaction_service", target);
            Settings.Secure.putInt(cr, "assist_structure_enabled", 1);
            Settings.Secure.putInt(cr, "assist_screenshot_enabled", 1);
            DiagLog.ok("[VIS唤醒重绑] " + reason + " -> 已重绑 GsaVoiceInteractionService");
            return true;
        } catch (Throwable t) {
            DiagLog.err("重绑 Google VIS 失败(" + reason + "): " + t.getMessage());
            return false;
        }
    }

    public static ComponentName getMyAccessibilityComponent(Context context) {
        return new ComponentName(context.getPackageName(), AssistAccessibilityService.class.getName());
    }

    public static boolean isAccessibilityEnabledInSettings(Context context) {
        try {
            ContentResolver cr = context.getContentResolver();
            int enabled = Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            if (enabled != 1) {
                return false;
            }
            String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list == null || list.isEmpty()) {
                return false;
            }
            ComponentName target = getMyAccessibilityComponent(context);
            for (String token : list.split(":")) {
                ComponentName cn = ComponentName.unflattenFromString(token.trim());
                if (target.equals(cn)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static boolean healAccessibility(Context context, String reason, boolean forceRebind) {
        DiagLog.init(context);
        if (!hasWriteSecureSettings(context)) {
            DiagLog.warn("无法自动开启无障碍(" + reason + ")：尚未授予 WRITE_SECURE_SETTINGS");
            return false;
        }
        if (AssistAccessibilityService.isRunning() && isAccessibilityEnabledInSettings(context) && !forceRebind) {
            return true;
        }
        if (!allowWrite(A11Y_HEALS, 4, 15_000L)) {
            DiagLog.warn("无障碍自愈触发熔断(15秒内>4次)，暂缓自愈");
            return false;
        }
        try {
            ContentResolver cr = context.getContentResolver();
            ComponentName mine = getMyAccessibilityComponent(context);
            String myFlat = mine.flattenToString();
            String current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            List<String> others = new ArrayList<>();
            boolean alreadyPresent = false;
            if (current != null && !current.isEmpty()) {
                for (String token : current.split(":")) {
                    String t = token.trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    ComponentName cn = ComponentName.unflattenFromString(t);
                    if (mine.equals(cn)) {
                        alreadyPresent = true;
                    } else {
                        others.add(t);
                    }
                }
            }
            if (alreadyPresent && (forceRebind || !AssistAccessibilityService.isRunning())) {
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, joinColon(others));
                try {
                    Thread.sleep(60L);
                } catch (InterruptedException ignored) {
                }
            }
            others.add(myFlat);
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, joinColon(others));
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            DiagLog.ok("[无障碍自愈] " + reason + " -> 已写入并激活无障碍服务");
            return true;
        } catch (Throwable t) {
            DiagLog.err("无障碍自愈失败(" + reason + "): " + t.getMessage());
            return false;
        }
    }

    public static boolean isColorOsPermissionMonitoringActive() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            String val = (String) sp.getMethod("get", String.class, String.class)
                    .invoke(null, "persist.sys.permission.enable", "");
            return "true".equalsIgnoreCase(val);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void openDeveloperOptions(Context context) {
        Intent[] candidates = new Intent[]{
                new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
                new Intent(Settings.ACTION_SETTINGS)
        };
        for (Intent intent : candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
                return;
            } catch (Throwable ignored) {
            }
        }
    }

    public static boolean hasConflictingGVoiceAccessibility(Context context) {
        try {
            ContentResolver cr = context.getContentResolver();
            if (Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
                return false;
            }
            String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return list != null && list.contains("com.gvoice.air/");
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void openHiddenDefaultAssistantPage(Context context) {
        Intent[] candidates = new Intent[]{
                new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
                new Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS"),
                new Intent(Settings.ACTION_SETTINGS)
        };
        for (Intent intent : candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
                return;
            } catch (Throwable ignored) {
            }
        }
    }

    public static void openAccessibilitySettings(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    public static void requestIgnoreBatteryOptimization(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable ignored) {
            try {
                Intent fallback = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(fallback);
            } catch (Throwable ignored2) {
            }
        }
    }

    public static String buildAdbGrantCommand(Context context) {
        String pkg = context.getPackageName();
        return "# 1. ColorOS 17 显示开发者选项中的「禁用系统优化」(旧称禁止权限监控)\n"
                + "adb shell settings put secure system_opt_enable 1\n"
                + "# 2. 在手机「开发者选项 → 应用」中打开「禁用系统优化」后执行：\n"
                + "adb shell pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS\n"
                + "adb shell appops set " + pkg + " ACCESS_RESTRICTED_SETTINGS allow\n"
                + "adb shell appops set " + pkg + " RUN_IN_BACKGROUND allow\n"
                + "adb shell appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow\n"
                + "adb shell dumpsys deviceidle whitelist +" + pkg;
    }

    private static boolean allowWrite(ArrayDeque<Long> bucket, int maxCount, long windowMs) {
        long now = SystemClock.elapsedRealtime();
        synchronized (LOCK_BREAKER) {
            while (!bucket.isEmpty() && now - bucket.peekFirst() > windowMs) {
                bucket.removeFirst();
            }
            if (bucket.size() >= maxCount) {
                return false;
            }
            bucket.addLast(now);
            return true;
        }
    }

    private static String joinColon(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String item : items) {
            if (sb.length() > 0) {
                sb.append(':');
            }
            sb.append(item);
        }
        return sb.toString();
    }

    private static String shortLabel(String comp) {
        if (comp == null || comp.isEmpty()) {
            return "(空)";
        }
        int slash = comp.indexOf('/');
        if (slash > 0) {
            String pkg = comp.substring(0, slash);
            if (PKG_GOOGLE.equals(pkg)) {
                return "Google";
            }
            if (PKG_XIAOBU.equals(pkg)) {
                return "小布";
            }
            return pkg;
        }
        return comp;
    }
}
