package io.github.assistguard.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import io.github.assistguard.core.AssistantLockGuard;
import io.github.assistguard.core.DiagLog;
import io.github.assistguard.core.Prefs;
import io.github.assistguard.service.AssistAccessibilityService;
import io.github.assistguard.service.GuardForegroundService;

public class BootHealReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        Context app = context.getApplicationContext();
        DiagLog.init(app);
        DiagLog.info("收到系统事件: " + action);

        boolean canWrite = AssistantLockGuard.hasWriteSecureSettings(app);
        if (canWrite && Prefs.isAntiTamperLock(app)) {
            AssistantLockGuard.enforceLockedAssistant(app, "系统事件(" + shortAction(action) + ")");
        }

        if (!Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action) && Prefs.isKeepAliveFgs(app)) {
            GuardForegroundService.ensureStarted(app);
        }

        if (!canWrite) {
            return;
        }

        final PendingResult pendingResult = goAsync();
        Handler handler = new Handler(Looper.getMainLooper());

        // ColorOS 17 OplusRiskAccessibilityController disables sideloaded accessibility ~1000ms after USER_UNLOCKED.
        // Schedule staggered self-heals at +500ms, +1800ms, and +4000ms to reliably recover.
        handler.postDelayed(() -> runHealPass(app, shortAction(action) + "+0.5s", false), 500L);
        handler.postDelayed(() -> runHealPass(app, shortAction(action) + "+1.8s", false), 1800L);
        handler.postDelayed(() -> {
            try {
                runHealPass(app, shortAction(action) + "+4.0s", true);
                if (!Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action) && Prefs.isKeepAliveFgs(app)) {
                    GuardForegroundService.ensureStarted(app);
                }
            } finally {
                try {
                    pendingResult.finish();
                } catch (Throwable ignored) {
                }
            }
        }, 4000L);
    }

    private void runHealPass(Context app, String tag, boolean forceRebind) {
        if (Prefs.isAntiTamperLock(app) && !AssistantLockGuard.isGoogleVisLocked(app)) {
            AssistantLockGuard.enforceLockedAssistant(app, "开机/解锁自检 " + tag);
        }
        if (Prefs.isAutoHealA11y(app)
                && (!AssistantLockGuard.isAccessibilityEnabledInSettings(app) || !AssistAccessibilityService.isRunning())) {
            AssistantLockGuard.healAccessibility(app, "对抗 ColorOS 巡检 " + tag, forceRebind);
        }
    }

    private static String shortAction(String action) {
        if (action == null) {
            return "UNKNOWN";
        }
        int idx = action.lastIndexOf('.');
        return idx >= 0 ? action.substring(idx + 1) : action;
    }
}
