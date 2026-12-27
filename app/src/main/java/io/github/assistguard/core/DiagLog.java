package io.github.assistguard.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

public final class DiagLog {
    public interface Listener {
        void onLogUpdated();
    }

    private static final String TAG = "AssistGuard";
    private static final String PREF_NAME = "assist_guard_logs";
    private static final String KEY_LINES = "lines";
    private static final int MAX_LINES = 100;

    private static final Object LOCK = new Object();
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile SharedPreferences store;
    private static volatile boolean loaded = false;

    private DiagLog() {
    }

    public static void init(Context context) {
        if (context == null) {
            return;
        }
        synchronized (LOCK) {
            if (store == null) {
                Context dps = context.getApplicationContext().createDeviceProtectedStorageContext();
                store = dps.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            }
            if (!loaded && store != null) {
                loaded = true;
                String saved = store.getString(KEY_LINES, "");
                if (saved != null && !saved.isEmpty()) {
                    String[] parts = saved.split("\n");
                    for (String line : parts) {
                        if (!line.isEmpty()) {
                            LINES.addLast(line);
                            while (LINES.size() > MAX_LINES) {
                                LINES.removeFirst();
                            }
                        }
                    }
                }
            }
        }
    }

    public static void info(String msg) {
        Log.i(TAG, msg);
        append("INFO", msg);
    }

    public static void ok(String msg) {
        Log.i(TAG, "[OK] " + msg);
        append("OK  ", msg);
    }

    public static void warn(String msg) {
        Log.w(TAG, msg);
        append("WARN", msg);
    }

    public static void err(String msg) {
        Log.e(TAG, msg);
        append("ERR ", msg);
    }

    private static void append(String level, String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = ts + " [" + level + "] " + (msg == null ? "" : msg);
        String snapshot;
        synchronized (LOCK) {
            LINES.addLast(line);
            while (LINES.size() > MAX_LINES) {
                LINES.removeFirst();
            }
            snapshot = buildDumpLocked();
            if (store != null) {
                store.edit().putString(KEY_LINES, snapshot).apply();
            }
        }
        notifyListeners();
    }

    public static String dumpText() {
        synchronized (LOCK) {
            if (LINES.isEmpty()) {
                return "暂无运行日志。可点击上方测试按钮或长按电源键验证拦截效果。";
            }
            return buildDumpLocked();
        }
    }

    public static void clear(Context context) {
        init(context);
        synchronized (LOCK) {
            LINES.clear();
            if (store != null) {
                store.edit().remove(KEY_LINES).apply();
            }
        }
        notifyListeners();
    }

    public static void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    private static String buildDumpLocked() {
        StringBuilder sb = new StringBuilder();
        for (String line : LINES) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString();
    }

    private static void notifyListeners() {
        MAIN.post(() -> {
            for (Listener l : LISTENERS) {
                try {
                    l.onLogUpdated();
                } catch (Throwable ignored) {
                }
            }
        });
    }
}
