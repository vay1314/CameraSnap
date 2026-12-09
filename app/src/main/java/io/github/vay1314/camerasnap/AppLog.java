package io.github.vay1314.camerasnap;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class AppLog {
    private static volatile DiagnosticStore store;
    private static Context appContext;
    private static volatile SharedPreferences preferences;
    private static final DiagnosticGate gate = new DiagnosticGate();
    private static final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (key == null || SnapConfig.DIAGNOSTICS_ENABLED.equals(key))
            gate.setEnabled(prefs.getBoolean(SnapConfig.DIAGNOSTICS_ENABLED, false));
    };
    private static final AtomicInteger dropped = new AtomicInteger();
    private static final ThreadPoolExecutor io = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(512), task -> new Thread(task, "CameraSnapLogs"),
            (task, executor) -> { throw new java.util.concurrent.RejectedExecutionException("Log queue full"); });

    static synchronized void init(Context context) {
        if (preferences != null) return;
        appContext = context.getApplicationContext();
        preferences = SnapConfig.prefs(appContext);
        preferences.registerOnSharedPreferenceChangeListener(listener);
        gate.setEnabled(preferences.getBoolean(SnapConfig.DIAGNOSTICS_ENABLED, false));
        record("app", "process_started " + build());
    }

    static boolean isEnabled() {
        SharedPreferences prefs = preferences;
        if (prefs == null) return false;
        gate.setEnabled(prefs.getBoolean(SnapConfig.DIAGNOSTICS_ENABLED, false));
        return gate.isEnabled();
    }

    static synchronized void setEnabled(Context context, boolean enabled) {
        init(context);
        preferences.edit().putBoolean(SnapConfig.DIAGNOSTICS_ENABLED, enabled).apply();
        gate.setEnabled(enabled);
        if (enabled) record("app", "logging_enabled " + build());
    }

    static String build() {
        return BuildConfig.VERSION_NAME + "(" + BuildConfig.VERSION_CODE + ") build=" + BuildConfig.DIAGNOSTIC_BUILD;
    }

    static void record(String source, String message) {
        if (!isEnabled()) return;
        long token = gate.token();
        String entry = Instant.now() + " " + source + " " + message;
        submit(() -> {
            if (!isEnabled() || !gate.accepts(token)) return;
            if (store == null) store = new DiagnosticStore(new File(appContext.getFilesDir(), "diagnostics"), 512 * 1024);
            int lost = dropped.getAndSet(0);
            if (lost != 0) store.append("Diagnostic queue dropped=" + lost);
            store.append(entry);
        }, null);
    }

    static void snapshot(Context context, boolean clear, java.util.function.BiConsumer<File, String> callback) {
        submit(() -> {
            if (!isEnabled()) throw new IOException("Diagnostic logging is disabled");
            if (store == null) store = new DiagnosticStore(new File(appContext.getFilesDir(), "diagnostics"), 512 * 1024);
            if (clear) store.clear();
            String text = "CameraSnap " + build() + "\nDevice=" + Build.MANUFACTURER + " " + Build.MODEL +
                    " Android=" + Build.VERSION.RELEASE + " SDK=" + Build.VERSION.SDK_INT +
                    "\nLast reported policy=" + SnapConfig.prefs(context).getString("diagnostic_policy_build", "unavailable") +
                    "\nExported=" + Instant.now() + "\n\n" + store.read();
            File directory = new File(context.getCacheDir(), "diagnostic-export");
            Files.createDirectories(directory.toPath());
            File file = new File(directory, "CameraSnap-diagnostics.txt");
            Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
            callback.accept(file, text);
        }, callback);
    }

    private interface Work { void run() throws IOException; }

    private static void submit(Work work, java.util.function.BiConsumer<File, String> failure) {
        try {
            io.execute(() -> {
                try { work.run(); }
                catch (IOException | RuntimeException e) {
                    Log.w(HookEntry.TAG, "Diagnostic operation failed", e);
                    if (failure != null) failure.accept(null, "");
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            dropped.incrementAndGet();
            if (failure != null) failure.accept(null, "");
        }
    }

    static void d(String tag, String text) { if (!isEnabled()) return; Log.d(tag, text); record("app", text); }
    static void i(String tag, String text) { if (!isEnabled()) return; Log.i(tag, text); record("app", text); }
    static void w(String tag, String text) { Log.w(tag, text); record("app", text); }
    static void w(String tag, String text, Throwable error) { Log.w(tag, text, error); record("app", text + "\n" + Log.getStackTraceString(error)); }
    static void e(String tag, String text, Throwable error) { Log.e(tag, text, error); record("app", text + "\n" + Log.getStackTraceString(error)); }
}
