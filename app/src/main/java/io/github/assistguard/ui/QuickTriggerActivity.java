package io.github.assistguard.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import io.github.assistguard.core.DiagLog;
import io.github.assistguard.core.Prefs;
import io.github.assistguard.core.VisTriggerEngine;

public class QuickTriggerActivity extends Activity {
    public static final String ACTION_VOICE = "io.github.assistguard.ACTION_VOICE";
    public static final String ACTION_CIRCLE = "io.github.assistguard.ACTION_CIRCLE";
    public static final String ACTION_LIVE = "io.github.assistguard.ACTION_LIVE";
    public static final String ACTION_LIVE_SCREEN = "io.github.assistguard.ACTION_LIVE_SCREEN";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DiagLog.init(this);
        Intent intent = getIntent();
        String action = intent != null ? intent.getAction() : ACTION_VOICE;
        String target;
        String source;
        if (ACTION_CIRCLE.equals(action)) {
            target = Prefs.TARGET_CTS;
            source = "快捷入口(圈选)";
        } else if (ACTION_LIVE.equals(action)) {
            target = Prefs.TARGET_GEMINI_LIVE;
            source = "快捷入口(Gemini Live)";
        } else if (ACTION_LIVE_SCREEN.equals(action)) {
            target = Prefs.TARGET_GEMINI_LIVE_SCREEN;
            source = "快捷入口(Live全屏识别)";
        } else {
            target = Prefs.getVoiceTarget(this);
            source = "快捷入口(语音)";
        }

        finish();
        overridePendingTransition(0, 0);

        MAIN.postDelayed(() -> VisTriggerEngine.triggerAsync(
                getApplicationContext(), target, source, true, null), 40L);
    }
}
