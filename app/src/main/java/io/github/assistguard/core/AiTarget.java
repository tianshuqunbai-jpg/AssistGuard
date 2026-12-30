package io.github.assistguard.core;

import android.content.Context;
import android.content.pm.PackageManager;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class AiTarget {
    public final String id;
    public final String displayName;
    public final String shortName;
    public final List<String> candidatePackages;

    private AiTarget(String id, String displayName, String shortName, String... pkgs) {
        this.id = id;
        this.displayName = displayName;
        this.shortName = shortName;
        this.candidatePackages = Collections.unmodifiableList(Arrays.asList(pkgs));
    }

    private static final List<AiTarget> ALL = Collections.unmodifiableList(Arrays.asList(
            new AiTarget(Prefs.TARGET_GOOGLE_VIS, "Gemini 底部悬浮栏 (原生 VIS 秒弹，最快)", "Gemini 底部悬浮栏",
                    "com.google.android.googlequicksearchbox"),
            new AiTarget(Prefs.TARGET_GEMINI_LIVE, "Gemini Live 实时语音对话 (直达蓝光界面)", "Gemini Live",
                    "com.google.android.googlequicksearchbox", "com.google.android.apps.bard"),
            new AiTarget(Prefs.TARGET_GEMINI_LIVE_SCREEN, "Gemini Live 全屏屏幕识别 (直达屏幕共享)", "Live 全屏识别",
                    "com.google.android.googlequicksearchbox", "com.google.android.apps.bard"),
            new AiTarget(Prefs.TARGET_GEMINI_LIVE_VIDEO, "Gemini Live 摄像头视觉识别 (直达镜头)", "Live 摄像头",
                    "com.google.android.googlequicksearchbox", "com.google.android.apps.bard"),
            new AiTarget(Prefs.TARGET_CTS, "Google 圈选即搜 (Circle to Search)", "谷歌圈选",
                    "com.google.android.googlequicksearchbox"),
            new AiTarget(Prefs.TARGET_GEMINI_APP, "Gemini 普通对话主页", "Gemini",
                    "com.google.android.apps.bard"),
            new AiTarget(Prefs.TARGET_CHATGPT, "ChatGPT", "ChatGPT",
                    "com.openai.chatgpt"),
            new AiTarget(Prefs.TARGET_CLAUDE, "Claude (支持悬浮助理)", "Claude",
                    "com.anthropic.claude"),
            new AiTarget(Prefs.TARGET_DEEPSEEK, "DeepSeek", "DeepSeek",
                    "com.deepseek.chat"),
            new AiTarget(Prefs.TARGET_GROK, "Grok (支持悬浮助理)", "Grok",
                    "ai.x.grok", "ai.x.grok.bot")
    ));

    public static List<AiTarget> all() {
        return ALL;
    }

    public static AiTarget find(String id) {
        if (id != null) {
            for (AiTarget item : ALL) {
                if (item.id.equals(id)) {
                    return item;
                }
            }
        }
        return ALL.get(0);
    }

    public String findInstalledPackage(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String pkg : candidatePackages) {
            if (isPackageInstalled(pm, pkg)) {
                return pkg;
            }
        }
        return "";
    }

    public boolean isInstalled(Context context) {
        return !findInstalledPackage(context).isEmpty();
    }

    public static boolean isPackageInstalled(PackageManager pm, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        try {
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
