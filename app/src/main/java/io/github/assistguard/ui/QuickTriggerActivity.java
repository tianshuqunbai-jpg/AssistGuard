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

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DiagLog.init(this);
        Intent intent = getIntent();
        String action = intent != null ? intent.getAction() : ACTION_VOICE;
        boolean isCircle = ACTION_CIRCLE.equals(action);
        String target = isCircle ? Prefs.TARGET_CTS : Prefs.getVoiceTarget(this);
        String source = isCircle ? "快捷入口(圈选)" : "快捷入口(语音)";

        finish();
        overridePendingTransition(0, 0);

        MAIN.postDelayed(() -> VisTriggerEngine.triggerAsync(
                getApplicationContext(), target, source, true, null), 40L);
    }
}
