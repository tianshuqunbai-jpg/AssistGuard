package io.github.assistguard.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;

import io.github.assistguard.R;
import io.github.assistguard.core.AiTarget;
import io.github.assistguard.core.AssistantLockGuard;
import io.github.assistguard.core.DiagLog;
import io.github.assistguard.core.Prefs;
import io.github.assistguard.ui.MainActivity;
import io.github.assistguard.ui.QuickTriggerActivity;

public class GuardForegroundService extends Service {
    public static final String ACTION_REFRESH = "io.github.assistguard.ACTION_REFRESH_GUARD";
    private static final String CHANNEL_ID = "assist_guard_channel";
    private static final int NOTIF_ID = 20261;

    private static volatile boolean running = false;

    private Handler handler;
    private ContentObserver settingsObserver;

    public static boolean isRunning() {
        return running;
    }

    public static void ensureStarted(Context context) {
        if (context == null || !Prefs.isKeepAliveFgs(context)) {
            return;
        }
        try {
            Intent intent = new Intent(context.getApplicationContext(), GuardForegroundService.class);
            intent.setAction(ACTION_REFRESH);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.getApplicationContext().startForegroundService(intent);
            } else {
                context.getApplicationContext().startService(intent);
            }
        } catch (Throwable t) {
            DiagLog.warn("启动守护前台服务受限: " + t.getClass().getSimpleName());
        }
    }

    public static void stop(Context context) {
        if (context == null) {
            return;
        }
        try {
            context.getApplicationContext().stopService(
                    new Intent(context.getApplicationContext(), GuardForegroundService.class));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        DiagLog.init(this);
        handler = new Handler(Looper.getMainLooper());
        createNotificationChannel();
        startAsForeground();
        registerSettingsObserver();
        DiagLog.ok("守护服务已启动 (ContentObserver 实时防篡改 + 无障碍自愈)");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Prefs.isKeepAliveFgs(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startAsForeground();
        if (Prefs.isAntiTamperLock(this) && AssistantLockGuard.hasWriteSecureSettings(this)) {
            AssistantLockGuard.enforceLockedAssistant(this, "守护服务巡检");
        }
        if (Prefs.isAutoHealA11y(this) && AssistantLockGuard.hasWriteSecureSettings(this)
                && !AssistAccessibilityService.isRunning()) {
            AssistantLockGuard.healAccessibility(this, "守护服务巡检", false);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (settingsObserver != null) {
            try {
                getContentResolver().unregisterContentObserver(settingsObserver);
            } catch (Throwable ignored) {
            }
            settingsObserver = null;
        }
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
        DiagLog.info("守护服务已停止");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void registerSettingsObserver() {
        ContentResolver cr = getContentResolver();
        settingsObserver = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                handleSecureSettingChanged(uri);
            }

            @Override
            public void onChange(boolean selfChange) {
                handleSecureSettingChanged(null);
            }
        };
        try {
            cr.registerContentObserver(Settings.Secure.getUriFor("assistant"), false, settingsObserver);
            cr.registerContentObserver(Settings.Secure.getUriFor("voice_interaction_service"), false, settingsObserver);
            cr.registerContentObserver(Settings.Secure.getUriFor("assist_structure_enabled"), false, settingsObserver);
            cr.registerContentObserver(Settings.Secure.getUriFor("assist_screenshot_enabled"), false, settingsObserver);
            cr.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, settingsObserver);
            cr.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED), false, settingsObserver);
        } catch (Throwable t) {
            DiagLog.err("注册 ContentObserver 失败: " + t.getMessage());
        }
    }

    private void handleSecureSettingChanged(Uri uri) {
        String key = uri != null ? uri.getLastPathSegment() : "";
        boolean isAssistKey = key == null || key.isEmpty()
                || "assistant".equals(key)
                || "voice_interaction_service".equals(key)
                || "assist_structure_enabled".equals(key)
                || "assist_screenshot_enabled".equals(key);
        boolean isA11yKey = key == null || key.isEmpty()
                || Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES.equals(key)
                || Settings.Secure.ACCESSIBILITY_ENABLED.equals(key);

        if (isAssistKey && Prefs.isAntiTamperLock(this) && AssistantLockGuard.hasWriteSecureSettings(this)) {
            if (!AssistantLockGuard.isVisRebinding() && !AssistantLockGuard.isGoogleVisLocked(this)) {
                AssistantLockGuard.enforceLockedAssistant(this, "实时防篡改拦截(" + key + ")");
                updateNotification();
            }
        }

        if (isA11yKey && Prefs.isAutoHealA11y(this) && AssistantLockGuard.hasWriteSecureSettings(this)) {
            if (!AssistantLockGuard.isAccessibilityEnabledInSettings(this)) {
                DiagLog.warn("检测到无障碍开关被系统移除(" + key + ")，准备自动自愈");
                handler.postDelayed(() -> {
                    if (Prefs.isAutoHealA11y(this) && !AssistantLockGuard.isAccessibilityEnabledInSettings(this)) {
                        AssistantLockGuard.healAccessibility(this, "实时监听自愈#1", false);
                        updateNotification();
                    }
                }, 180L);
                handler.postDelayed(() -> {
                    if (Prefs.isAutoHealA11y(this) && !AssistAccessibilityService.isRunning()) {
                        AssistantLockGuard.healAccessibility(this, "实时监听自愈#2", true);
                        updateNotification();
                    }
                }, 1200L);
            }
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "小布解锁守护服务", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("实时防止小布劫持默认数字助理，并在 ColorOS 关闭无障碍后自动自愈");
                ch.setShowBadge(false);
                ch.enableVibration(false);
                ch.setSound(null, null);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private void startAsForeground() {
        Notification notif = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, notif);
        }
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIF_ID, buildNotification());
            }
        } catch (Throwable ignored) {
        }
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 100, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent voiceIntent = new Intent(QuickTriggerActivity.ACTION_VOICE)
                .setClass(this, QuickTriggerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent voicePi = PendingIntent.getActivity(
                this, 101, voiceIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent circleIntent = new Intent(QuickTriggerActivity.ACTION_CIRCLE)
                .setClass(this, QuickTriggerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent circlePi = PendingIntent.getActivity(
                this, 102, circleIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String targetName = AiTarget.find(Prefs.getVoiceTarget(this)).shortName;
        String lockState = AssistantLockGuard.isGoogleVisLocked(this) ? "Google VIS 已锁定" : "待锁定";
        String a11yState = AssistAccessibilityService.isRunning() ? "拦截运行中" : "无障碍待激活";

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        return builder
                .setSmallIcon(R.drawable.ic_tile_voice)
                .setContentTitle("小布解锁助手 · " + lockState)
                .setContentText("目标: " + targetName + " | " + a11yState)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, "唤起语音", voicePi).build())
                .addAction(new Notification.Action.Builder(null, "谷歌圈选", circlePi).build())
                .build();
    }
}
