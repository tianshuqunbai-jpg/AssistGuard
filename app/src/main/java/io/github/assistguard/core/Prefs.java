package io.github.assistguard.core;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashSet;
import java.util.Set;

public final class Prefs {
    public static final String TARGET_GEMINI_LIVE = "gemini_live";
    public static final String TARGET_GEMINI_LIVE_SCREEN = "gemini_live_screen";
    public static final String TARGET_GEMINI_LIVE_VIDEO = "gemini_live_video";
    public static final String TARGET_GOOGLE_VIS = "google_vis";
    public static final String TARGET_CTS = "cts";
    public static final String TARGET_GEMINI_APP = "gemini_app";
    public static final String TARGET_CHATGPT = "chatgpt";
    public static final String TARGET_CLAUDE = "claude";
    public static final String TARGET_DEEPSEEK = "deepseek";
    public static final String TARGET_GROK = "grok";

    private static final String FILE_NAME = "assist_guard_prefs";

    private static final String KEY_ANTI_TAMPER_LOCK = "anti_tamper_lock";
    private static final String KEY_AUTO_HEAL_A11Y = "auto_heal_a11y";
    private static final String KEY_KEEP_ALIVE_FGS = "keep_alive_fgs";
    private static final String KEY_INTERCEPT_XIAOBU_VOICE = "intercept_xiaobu_voice";
    private static final String KEY_INTERCEPT_XIAOBU_SCREEN = "intercept_xiaobu_screen";
    private static final String KEY_VOL_COMBO_ENABLED = "vol_combo_enabled";
    private static final String KEY_VOL_UP_LONG_ENABLED = "vol_up_long_enabled";
    private static final String KEY_VOL_DOWN_LONG_ENABLED = "vol_down_long_enabled";
    private static final String KEY_VIBRATE_ENABLED = "vibrate_enabled";
    private static final String KEY_HIDE_RECENTS = "hide_recents";
    private static final String KEY_VOICE_TARGET = "voice_target";
    private static final String KEY_CUSTOM_VOICE_PKGS = "custom_voice_pkgs";
    private static final String KEY_CUSTOM_SCREEN_PKGS = "custom_screen_pkgs";

    private Prefs() {
    }

    private static SharedPreferences sp(Context context) {
        Context app = context.getApplicationContext();
        Context dps = app.createDeviceProtectedStorageContext();
        return dps.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isAntiTamperLock(Context context) {
        return sp(context).getBoolean(KEY_ANTI_TAMPER_LOCK, true);
    }

    public static void setAntiTamperLock(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_ANTI_TAMPER_LOCK, enabled).apply();
    }

    public static boolean isAutoHealA11y(Context context) {
        return sp(context).getBoolean(KEY_AUTO_HEAL_A11Y, true);
    }

    public static void setAutoHealA11y(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_AUTO_HEAL_A11Y, enabled).apply();
    }

    public static boolean isKeepAliveFgs(Context context) {
        return sp(context).getBoolean(KEY_KEEP_ALIVE_FGS, true);
    }

    public static void setKeepAliveFgs(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_KEEP_ALIVE_FGS, enabled).apply();
    }

    public static boolean isInterceptXiaobuVoice(Context context) {
        return sp(context).getBoolean(KEY_INTERCEPT_XIAOBU_VOICE, true);
    }

    public static void setInterceptXiaobuVoice(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_INTERCEPT_XIAOBU_VOICE, enabled).apply();
    }

    public static boolean isInterceptXiaobuScreen(Context context) {
        return sp(context).getBoolean(KEY_INTERCEPT_XIAOBU_SCREEN, true);
    }

    public static void setInterceptXiaobuScreen(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_INTERCEPT_XIAOBU_SCREEN, enabled).apply();
    }

    public static boolean isVolComboEnabled(Context context) {
        return sp(context).getBoolean(KEY_VOL_COMBO_ENABLED, true);
    }

    public static void setVolComboEnabled(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_VOL_COMBO_ENABLED, enabled).apply();
    }

    public static boolean isVolUpLongEnabled(Context context) {
        return sp(context).getBoolean(KEY_VOL_UP_LONG_ENABLED, true);
    }

    public static void setVolUpLongEnabled(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_VOL_UP_LONG_ENABLED, enabled).apply();
    }

    public static boolean isVolDownLongEnabled(Context context) {
        return sp(context).getBoolean(KEY_VOL_DOWN_LONG_ENABLED, false);
    }

    public static void setVolDownLongEnabled(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_VOL_DOWN_LONG_ENABLED, enabled).apply();
    }

    public static boolean isAnyVolumeGestureEnabled(Context context) {
        return isVolComboEnabled(context) || isVolUpLongEnabled(context) || isVolDownLongEnabled(context);
    }

    public static boolean isVibrateEnabled(Context context) {
        return sp(context).getBoolean(KEY_VIBRATE_ENABLED, true);
    }

    public static void setVibrateEnabled(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_VIBRATE_ENABLED, enabled).apply();
    }

    public static boolean isHideRecents(Context context) {
        return sp(context).getBoolean(KEY_HIDE_RECENTS, false);
    }

    public static void setHideRecents(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_HIDE_RECENTS, enabled).apply();
    }

    public static String getVoiceTarget(Context context) {
        return sp(context).getString(KEY_VOICE_TARGET, TARGET_GOOGLE_VIS);
    }

    public static void setVoiceTarget(Context context, String targetId) {
        sp(context).edit().putString(KEY_VOICE_TARGET, targetId == null ? TARGET_GOOGLE_VIS : targetId).apply();
    }

    public static Set<String> getCustomVoicePkgs(Context context) {
        return parseCsv(sp(context).getString(KEY_CUSTOM_VOICE_PKGS, ""));
    }

    public static void addCustomVoicePkg(Context context, String pkg) {
        if (pkg == null || pkg.trim().isEmpty()) {
            return;
        }
        Set<String> set = getCustomVoicePkgs(context);
        set.add(pkg.trim());
        sp(context).edit().putString(KEY_CUSTOM_VOICE_PKGS, joinCsv(set)).apply();
    }

    public static Set<String> getCustomScreenPkgs(Context context) {
        return parseCsv(sp(context).getString(KEY_CUSTOM_SCREEN_PKGS, ""));
    }

    public static void addCustomScreenPkg(Context context, String pkg) {
        if (pkg == null || pkg.trim().isEmpty()) {
            return;
        }
        Set<String> set = getCustomScreenPkgs(context);
        set.add(pkg.trim());
        sp(context).edit().putString(KEY_CUSTOM_SCREEN_PKGS, joinCsv(set)).apply();
    }

    private static Set<String> parseCsv(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        String[] parts = raw.split(",");
        for (String p : parts) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static String joinCsv(Set<String> set) {
        StringBuilder sb = new StringBuilder();
        for (String s : set) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(s);
        }
        return sb.toString();
    }
}
