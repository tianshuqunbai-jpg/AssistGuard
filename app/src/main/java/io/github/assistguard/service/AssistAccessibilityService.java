package io.github.assistguard.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.assistguard.core.AssistantLockGuard;
import io.github.assistguard.core.DiagLog;
import io.github.assistguard.core.Prefs;
import io.github.assistguard.core.VisTriggerEngine;

public class AssistAccessibilityService extends AccessibilityService {
    public interface CaptureCallback {
        void onCaptured(String pkg, String cls);
        void onTimeout();
    }

    private static final Set<String> DEFAULT_VOICE_PKGS = new HashSet<>(Arrays.asList(
            "com.heytap.speechassist",
            "com.coloros.speechassist",
            "com.oplus.speechassist",
            "com.oplus.breeno",
            "com.oplus.ovoicemanager",
            "com.oplus.ovoicemanager.wakeup"
    ));

    // ColorOS 17 screen-ask / direct-ui packages (strictly excluding screenshot & screenrecorder)
    private static final Set<String> DEFAULT_SCREEN_PKGS = new HashSet<>(Arrays.asList(
            "com.oplus.viewtalk",
            "com.coloros.colordirectservice",
            "com.coloros.ocrscanner",
            "com.coloros.baseocrscanner",
            "com.coloros.directui"
    ));

    private static final Set<String> STRICT_EXCLUDE_PKGS = new HashSet<>(Arrays.asList(
            "com.oplus.screenshot",
            "com.oplus.screenrecorder",
            "com.android.systemui",
            "io.github.assistguard",
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.bard"
    ));

    private static final Set<String> CAMERA_PKGS = new HashSet<>(Arrays.asList(
            "com.oplus.camera",
            "com.oppo.camera",
            "com.oneplus.camera",
            "com.android.camera"
    ));

    private static final long CHORD_WINDOW_MS = 140L;
    private static final long COMBO_HOLD_MS = 180L;
    private static final long LONG_PRESS_MS = 420L;
    private static final long VOICE_COOLDOWN_MS = 650L;
    private static final long SCREEN_COOLDOWN_MS = 800L;
    private static final long SCREEN_TRANSITION_SUPPRESS_MS = 1500L;

    private static volatile AssistAccessibilityService instance;
    private static volatile long captureUntilUptimeMs = 0L;
    private static volatile CaptureCallback captureCallback = null;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService audioExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "assistguard-audiofocus");
        t.setDaemon(true);
        return t;
    });

    private final ArrayDeque<Long> voiceHitTimes = new ArrayDeque<>();
    private final ArrayDeque<Long> screenHitTimes = new ArrayDeque<>();
    private volatile long voiceCircuitPauseUntil = 0L;
    private volatile long screenCircuitPauseUntil = 0L;
    private volatile long lastVoiceInterceptUptime = 0L;
    private volatile long lastScreenInterceptUptime = 0L;
    private volatile long screenTransitionUntilUptime = 0L;
    private volatile String lastActivePackage = "";

    // Volume key state machine
    private boolean volUpDown = false;
    private boolean volDownDown = false;
    private long volUpDownAt = 0L;
    private long volDownDownAt = 0L;
    private boolean comboPending = false;
    private boolean comboFired = false;
    private boolean volUpLongFired = false;
    private boolean volDownLongFired = false;
    private boolean volDownPassedThroughForCombo = false;

    private final Runnable trailingScanRunnable = this::scanActiveWindows;
    private final Runnable comboRunnable = this::fireVolumeCombo;
    private final Runnable volUpLongRunnable = this::fireVolUpLong;
    private final Runnable volDownLongRunnable = this::fireVolDownLong;

    private BroadcastReceiver screenReceiver;

    public static boolean isRunning() {
        return instance != null;
    }

    public static boolean hasVisibleGoogleWindow() {
        AssistAccessibilityService svc = instance;
        if (svc == null) {
            return false;
        }
        try {
            List<AccessibilityWindowInfo> windows = svc.getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null) {
                        continue;
                    }
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root != null) {
                        CharSequence p = root.getPackageName();
                        String pkg = p != null ? p.toString() : "";
                        root.recycle();
                        if ("com.google.android.googlequicksearchbox".equals(pkg)
                                || "com.google.android.apps.bard".equals(pkg)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static void syncKeyFilterFlag() {
        AssistAccessibilityService svc = instance;
        if (svc != null) {
            svc.mainHandler.post(svc::applyDynamicKeyFilterFlag);
        }
    }

    public static void startPackageCapture(long durationMs, CaptureCallback cb) {
        captureCallback = cb;
        captureUntilUptimeMs = SystemClock.uptimeMillis() + Math.max(3000L, durationMs);
        AssistAccessibilityService svc = instance;
        if (svc != null) {
            svc.mainHandler.postDelayed(() -> {
                if (captureCallback == cb && SystemClock.uptimeMillis() >= captureUntilUptimeMs) {
                    captureCallback = null;
                    captureUntilUptimeMs = 0L;
                    try {
                        cb.onTimeout();
                    } catch (Throwable ignored) {
                    }
                }
            }, Math.max(3000L, durationMs) + 100L);
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        DiagLog.init(this);
        VisTriggerEngine.ensureHiddenApiBypass();
        applyDynamicKeyFilterFlag();
        registerScreenReceiver();
        DiagLog.ok("无障碍拦截与音量键引擎已连接 (ColorOS 17 模式)");
        if (Prefs.isKeepAliveFgs(this)) {
            GuardForegroundService.ensureStarted(this);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) {
            return;
        }
        String pkg = event.getPackageName() != null ? event.getPackageName().toString() : "";
        String cls = event.getClassName() != null ? event.getClassName().toString() : "";
        if (!pkg.isEmpty()) {
            lastActivePackage = pkg;
        }

        // Handle 15s live package capture tool
        if (captureCallback != null && SystemClock.uptimeMillis() < captureUntilUptimeMs) {
            if (!pkg.isEmpty() && !STRICT_EXCLUDE_PKGS.contains(pkg)
                    && !"com.android.launcher".equals(pkg)
                    && !"com.oplus.launcher".equals(pkg)) {
                CaptureCallback cb = captureCallback;
                captureCallback = null;
                captureUntilUptimeMs = 0L;
                DiagLog.ok("[包名捕捉] 捕获弹窗: " + pkg + " / " + cls);
                mainHandler.post(() -> cb.onCaptured(pkg, cls));
                return;
            }
        }

        if (!Prefs.isInterceptXiaobuVoice(this) && !Prefs.isInterceptXiaobuScreen(this)) {
            return;
        }

        if (shouldSuppressWindowInterception()) {
            return;
        }

        if (!pkg.isEmpty() && tryHandleWindowCandidate(pkg, cls)) {
            return;
        }

        mainHandler.removeCallbacks(trailingScanRunnable);
        mainHandler.postDelayed(trailingScanRunnable, 90L);
    }

    @Override
    public void onInterrupt() {
        DiagLog.warn("无障碍服务收到 onInterrupt");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        DiagLog.warn("无障碍服务已断开 (onUnbind)");
        if (Prefs.isAutoHealA11y(this) && AssistantLockGuard.hasWriteSecureSettings(this)) {
            mainHandler.postDelayed(() -> {
                if (!isRunning() && Prefs.isAutoHealA11y(getApplicationContext())) {
                    AssistantLockGuard.healAccessibility(getApplicationContext(), "onUnbind 自动自愈", false);
                }
            }, 350L);
        }
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    private void cleanup() {
        instance = null;
        mainHandler.removeCallbacksAndMessages(null);
        if (screenReceiver != null) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Throwable ignored) {
            }
            screenReceiver = null;
        }
    }

    private void applyDynamicKeyFilterFlag() {
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) {
                return;
            }
            boolean wantKeys = Prefs.isAnyVolumeGestureEnabled(this);
            if (wantKeys) {
                info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            } else {
                info.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            }
            setServiceInfo(info);
        } catch (Throwable ignored) {
        }
    }

    private void registerScreenReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                screenTransitionUntilUptime = SystemClock.uptimeMillis() + SCREEN_TRANSITION_SUPPRESS_MS;
                resetVolumeState();
            }
        };
        try {
            registerReceiver(screenReceiver, filter);
        } catch (Throwable ignored) {
        }
    }

    private boolean shouldSuppressWindowInterception() {
        long now = SystemClock.uptimeMillis();
        if (now < screenTransitionUntilUptime) {
            return true;
        }
        if (!isScreenInteractive() || isKeyguardLocked()) {
            return true;
        }
        return hasScreenshotOrRecorderWindow();
    }

    private boolean hasScreenshotOrRecorderWindow() {
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null) {
                        continue;
                    }
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root != null) {
                        CharSequence p = root.getPackageName();
                        String pkg = p != null ? p.toString() : "";
                        root.recycle();
                        if ("com.oplus.screenshot".equals(pkg) || "com.oplus.screenrecorder".equals(pkg)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void scanActiveWindows() {
        if (shouldSuppressWindowInterception()) {
            return;
        }
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    if (w == null) {
                        continue;
                    }
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root != null) {
                        CharSequence p = root.getPackageName();
                        CharSequence c = root.getClassName();
                        String pkg = p != null ? p.toString() : "";
                        String cls = c != null ? c.toString() : "";
                        root.recycle();
                        if (!pkg.isEmpty() && tryHandleWindowCandidate(pkg, cls)) {
                            return;
                        }
                    }
                }
            }
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null) {
                CharSequence p = active.getPackageName();
                CharSequence c = active.getClassName();
                String pkg = p != null ? p.toString() : "";
                String cls = c != null ? c.toString() : "";
                active.recycle();
                if (!pkg.isEmpty()) {
                    tryHandleWindowCandidate(pkg, cls);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean tryHandleWindowCandidate(String pkg, String cls) {
        if (STRICT_EXCLUDE_PKGS.contains(pkg)) {
            return false;
        }
        // Allow user to inspect Xiaobu settings screen without being bounced out
        if (cls != null && (cls.contains("Setting") || cls.contains("Preference"))) {
            return false;
        }

        if (Prefs.isInterceptXiaobuVoice(this) && isVoiceInterceptPkg(pkg)) {
            interceptXiaobuVoice(pkg);
            return true;
        }
        if (Prefs.isInterceptXiaobuScreen(this) && isScreenInterceptPkg(pkg)) {
            interceptXiaobuScreen(pkg);
            return true;
        }
        return false;
    }

    private boolean isVoiceInterceptPkg(String pkg) {
        return DEFAULT_VOICE_PKGS.contains(pkg) || Prefs.getCustomVoicePkgs(this).contains(pkg);
    }

    private boolean isScreenInterceptPkg(String pkg) {
        return DEFAULT_SCREEN_PKGS.contains(pkg) || Prefs.getCustomScreenPkgs(this).contains(pkg);
    }

    private void interceptXiaobuVoice(String pkg) {
        long now = SystemClock.uptimeMillis();
        if (now < voiceCircuitPauseUntil || now - lastVoiceInterceptUptime < VOICE_COOLDOWN_MS) {
            return;
        }
        if (!recordCircuitHit(voiceHitTimes, now)) {
            voiceCircuitPauseUntil = now + 12_000L;
            DiagLog.warn("小布语音拦截触发保护熔断(8秒内>3次)，暂停12秒防止死循环");
            return;
        }
        lastVoiceInterceptUptime = now;
        DiagLog.ok("[拦截小布语音] 捕获 " + pkg + " -> 返回关闭 + 抢占释放麦克风 + 唤起目标 AI");
        performGlobalAction(GLOBAL_ACTION_BACK);
        pulseMicReleaseFocus();
        mainHandler.postDelayed(() -> VisTriggerEngine.triggerAsync(
                getApplicationContext(),
                Prefs.getVoiceTarget(getApplicationContext()),
                "电源键/小布语音拦截(" + pkg + ")",
                true,
                null
        ), 45L);
    }

    private void interceptXiaobuScreen(String pkg) {
        long now = SystemClock.uptimeMillis();
        if (now < screenCircuitPauseUntil || now - lastScreenInterceptUptime < SCREEN_COOLDOWN_MS) {
            return;
        }
        if (!recordCircuitHit(screenHitTimes, now)) {
            screenCircuitPauseUntil = now + 12_000L;
            DiagLog.warn("小布问屏/识屏拦截触发熔断(8秒内>3次)，暂停12秒");
            return;
        }
        lastScreenInterceptUptime = now;
        DiagLog.ok("[拦截小布问屏] 捕获 " + pkg + " -> 返回关闭 + 唤起谷歌圈选即搜");
        performGlobalAction(GLOBAL_ACTION_BACK);
        mainHandler.postDelayed(() -> VisTriggerEngine.triggerAsync(
                getApplicationContext(),
                Prefs.TARGET_CTS,
                "小布问屏/识屏拦截(" + pkg + ")",
                true,
                null
        ), 140L);
    }

    private boolean recordCircuitHit(ArrayDeque<Long> bucket, long now) {
        while (!bucket.isEmpty() && now - bucket.peekFirst() > 8_000L) {
            bucket.removeFirst();
        }
        if (bucket.size() >= 3) {
            return false;
        }
        bucket.addLast(now);
        return true;
    }

    private void pulseMicReleaseFocus() {
        audioExec.execute(() -> {
            try {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am == null) {
                    return;
                }
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build();
                AudioFocusRequest req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener(focusChange -> {
                        })
                        .build();
                am.requestAudioFocus(req);
                try {
                    Thread.sleep(35L);
                } catch (InterruptedException ignored) {
                }
                am.abandonAudioFocusRequest(req);
            } catch (Throwable ignored) {
            }
        });
    }

    // ==================== Zero-Flash Volume Key Gesture Engine ====================

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null) {
            return false;
        }
        int code = event.getKeyCode();
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return false;
        }
        if (!Prefs.isAnyVolumeGestureEnabled(this)) {
            return false;
        }
        if (!isScreenInteractive() || isKeyguardLocked() || isInVoiceCall() || CAMERA_PKGS.contains(lastActivePackage)) {
            resetVolumeState();
            return false;
        }

        boolean comboEnabled = Prefs.isVolComboEnabled(this);
        boolean upLongEnabled = Prefs.isVolUpLongEnabled(this);
        boolean downLongEnabled = Prefs.isVolDownLongEnabled(this);
        int action = event.getAction();
        long now = SystemClock.uptimeMillis();

        if (code == KeyEvent.KEYCODE_VOLUME_UP) {
            if (!upLongEnabled && !comboEnabled) {
                return false;
            }
            if (action == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() > 0) {
                    return true;
                }
                volUpDown = true;
                volUpDownAt = now;
                volUpLongFired = false;

                if (volDownDown && comboEnabled && (now - volDownDownAt <= CHORD_WINDOW_MS)) {
                    startComboTimer();
                    return true;
                }
                if (upLongEnabled) {
                    mainHandler.removeCallbacks(volUpLongRunnable);
                    mainHandler.postDelayed(volUpLongRunnable, LONG_PRESS_MS);
                }
                return true;
            } else if (action == KeyEvent.ACTION_UP) {
                volUpDown = false;
                mainHandler.removeCallbacks(volUpLongRunnable);
                if (comboPending) {
                    mainHandler.removeCallbacks(comboRunnable);
                    comboPending = false;
                }
                if (comboFired) {
                    if (!volDownDown) {
                        comboFired = false;
                    }
                    return true;
                }
                if (!volUpLongFired) {
                    adjustSystemVolume(AudioManager.ADJUST_RAISE);
                }
                volUpLongFired = false;
                return true;
            }
        }

        if (code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (!downLongEnabled && !comboEnabled) {
                return false;
            }
            if (action == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() > 0) {
                    return downLongEnabled || comboPending || comboFired;
                }
                volDownDown = true;
                volDownDownAt = now;
                volDownLongFired = false;
                volDownPassedThroughForCombo = false;

                if (volUpDown && comboEnabled && (now - volUpDownAt <= CHORD_WINDOW_MS)) {
                    startComboTimer();
                    return true;
                }
                if (downLongEnabled) {
                    mainHandler.removeCallbacks(volDownLongRunnable);
                    mainHandler.postDelayed(volDownLongRunnable, LONG_PRESS_MS);
                    return true;
                }
                // Let Vol- pass through natively when Vol- long press is disabled (preserves rapid hold-to-mute)
                volDownPassedThroughForCombo = true;
                return false;
            } else if (action == KeyEvent.ACTION_UP) {
                volDownDown = false;
                mainHandler.removeCallbacks(volDownLongRunnable);
                if (comboPending) {
                    mainHandler.removeCallbacks(comboRunnable);
                    comboPending = false;
                }
                if (comboFired) {
                    boolean wasPassThrough = volDownPassedThroughForCombo;
                    volDownPassedThroughForCombo = false;
                    if (!volUpDown) {
                        comboFired = false;
                    }
                    return !wasPassThrough;
                }
                if (downLongEnabled) {
                    if (!volDownLongFired) {
                        adjustSystemVolume(AudioManager.ADJUST_LOWER);
                    }
                    volDownLongFired = false;
                    return true;
                }
                volDownPassedThroughForCombo = false;
                return false;
            }
        }
        return false;
    }

    private void startComboTimer() {
        mainHandler.removeCallbacks(volUpLongRunnable);
        mainHandler.removeCallbacks(volDownLongRunnable);
        mainHandler.removeCallbacks(comboRunnable);
        comboPending = true;
        comboFired = false;
        mainHandler.postDelayed(comboRunnable, COMBO_HOLD_MS);
    }

    private void fireVolumeCombo() {
        if (!volUpDown || !volDownDown) {
            comboPending = false;
            return;
        }
        comboPending = false;
        comboFired = true;
        if (volDownPassedThroughForCombo) {
            // Silently restore the 1 step that passed through when Vol- led the chord
            restoreSingleVolumeStepUp();
        }
        VisTriggerEngine.triggerAsync(
                getApplicationContext(),
                Prefs.getVoiceTarget(getApplicationContext()),
                "零闪烁组合键(音量±同按)",
                true,
                null
        );
    }

    private void fireVolUpLong() {
        if (!volUpDown || comboPending || comboFired) {
            return;
        }
        volUpLongFired = true;
        VisTriggerEngine.triggerAsync(
                getApplicationContext(),
                Prefs.TARGET_CTS,
                "零闪烁长按音量+",
                true,
                null
        );
    }

    private void fireVolDownLong() {
        if (!volDownDown || comboPending || comboFired) {
            return;
        }
        volDownLongFired = true;
        VisTriggerEngine.triggerAsync(
                getApplicationContext(),
                Prefs.getVoiceTarget(getApplicationContext()),
                "零闪烁长按音量-",
                true,
                null
        );
    }

    private void adjustSystemVolume(int direction) {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.adjustVolume(direction, AudioManager.FLAG_SHOW_UI);
            }
        } catch (Throwable ignored) {
        }
    }

    private void restoreSingleVolumeStepUp() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL) {
                am.adjustVolume(AudioManager.ADJUST_RAISE, 0);
            }
        } catch (Throwable ignored) {
        }
    }

    private void resetVolumeState() {
        mainHandler.removeCallbacks(comboRunnable);
        mainHandler.removeCallbacks(volUpLongRunnable);
        mainHandler.removeCallbacks(volDownLongRunnable);
        volUpDown = false;
        volDownDown = false;
        comboPending = false;
        comboFired = false;
        volUpLongFired = false;
        volDownLongFired = false;
        volDownPassedThroughForCombo = false;
    }

    private boolean isScreenInteractive() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean isKeyguardLocked() {
        try {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isInVoiceCall() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) {
                return false;
            }
            int mode = am.getMode();
            return mode == AudioManager.MODE_IN_CALL
                    || mode == AudioManager.MODE_IN_COMMUNICATION
                    || mode == AudioManager.MODE_RINGTONE;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
