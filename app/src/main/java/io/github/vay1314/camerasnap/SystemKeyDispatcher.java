package io.github.vay1314.camerasnap;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Build;
import android.os.SystemClock;
import android.os.PowerManager;
import android.util.Log;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class SystemKeyDispatcher {
    private final Context context;
    private final PolicyDiagnostics diagnostics = new PolicyDiagnostics();
    private BroadcastReceiver diagnosticReceiver;
    private boolean diagnosticReceiverRegistered;
    private final HookEntry module;
    private final Handler worker;
    private final HandlerThread thread;
    private final HandlerThread configThread;
    private final Handler configWorker;
    private final CaptureLockGuard lockGuard;
    private final PressGesture gesture;
    private volatile int mode = SnapConfig.OFF;
    private volatile boolean ready;
    private volatile boolean closed;
    private boolean cleanupFailed;
    private ContentObserver observer;
    private BroadcastReceiver receiver;
    private boolean observerRegistered, receiverRegistered;
    private final ShortcutPress presses = new ShortcutPress();
    private ShortcutPress.Press gesturePress;
    private volatile boolean haveConfiguration;
    private boolean configLoading, configReloadRequested;
    private volatile int shortcut = SnapConfig.HOLD_DOWN;
    private volatile int shortcutDelayMs;
    private volatile ShortcutScope shortcutScope = ShortcutScope.DEFAULT;
    private final String hookDescription;
    private int retries;
    private long lastConfigWarningAt;
    private long lastKeyWarningAt = -1;
    private final Runnable refresh = this::reload;
    private final Runnable pendingTimeout = presses::discardWaiting;
    private BoundCapture capture;
    private long captureSession;
    private volatile boolean captureActive;
    private CaptureTrace captureTrace;
    private final Runnable captureTimeout = this::cancelCapture;

    SystemKeyDispatcher(Context context, HookEntry module, String description) {
        this.context = context;
        this.module = module;
        this.hookDescription = description;
        diagnostics.record("policy_initialized " + AppLog.build() + " hook=" + description);
        thread = new HandlerThread("CameraSnapPolicy");
        thread.start();
        worker = new Handler(thread.getLooper());
        configThread = new HandlerThread("CameraSnapConfig");
        configThread.start();
        configWorker = new Handler(configThread.getLooper());
        gesture = new PressGesture(new PressGesture.Scheduler() {
            @Override public void schedule(Runnable task, long delay) { worker.postDelayed(task, delay); }
            @Override public void cancel(Runnable task) { worker.removeCallbacks(task); }
        }, new PressGesture.Actions() {
            @Override public void start() {
                if (!ready || !presses.isHeld(gesturePress)) { gesture.cancel(); return; }
                startCapture();
            }
            @Override public void stop() { stopCapture(); }
        }, () -> presses.isHeld(gesturePress));
        lockGuard = new CaptureLockGuard(CaptureLockGuard.probe(context,
                error -> {
                    diagnostics.record("lock_query_failed " + android.util.Log.getStackTraceString(error));
                    policyLog(Log.WARN,
                            "Policy lock state unavailable; capture blocked, service lookup will retry", error);
                }), this::gestureAllowed, new CaptureLockGuard.Scheduler() {
            @Override public void schedule(Runnable task, long delay) { worker.postDelayed(task, delay); }
            @Override public void cancel(Runnable task) { worker.removeCallbacks(task); }
        }, this::onLockLost);
        worker.post(() -> {
            if (closed) return;
            try {
                diagnosticReceiver = new BroadcastReceiver() {
                    @Override public void onReceive(Context ctx, Intent intent) {
                        if (intent.hasExtra(SnapConfig.DIAGNOSTICS_ENABLED)) {
                            diagnostics.setEnabled(intent.getBooleanExtra(SnapConfig.DIAGNOSTICS_ENABLED, false));
                            return;
                        }
                        android.os.ResultReceiver reply = Build.VERSION.SDK_INT >= 33 ?
                                intent.getParcelableExtra("reply", android.os.ResultReceiver.class) : intent.getParcelableExtra("reply");
                        boolean clear = intent.getBooleanExtra("clear", false);
                        configWorker.post(() -> {
                            if (clear) diagnostics.clear();
                            boolean success = clear || diagnostics.flush(context);
                            if (reply != null) reply.send(success ? 1 : 0, android.os.Bundle.EMPTY);
                        });
                    }
                };
                try {
                    androidx.core.content.ContextCompat.registerReceiver(context, diagnosticReceiver,
                            new IntentFilter(PolicyDiagnostics.ACTION), PolicyDiagnostics.PERMISSION, worker,
                            androidx.core.content.ContextCompat.RECEIVER_EXPORTED);
                    diagnosticReceiverRegistered = true;
                } catch (RuntimeException e) {
                    diagnostics.record("diagnostic_receiver_failed " + e);
                    policyLog(Log.WARN, "Diagnostic receiver unavailable", e);
                }
                observer = new ContentObserver(worker) {
                    @Override public void onChange(boolean selfChange) { reload(); }
                };
                context.getContentResolver().registerContentObserver(SnapConfig.URI, true, observer);
                observerRegistered = true;
                IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
                filter.addAction(Intent.ACTION_SCREEN_OFF);
                filter.addAction(Intent.ACTION_USER_PRESENT);
                filter.addAction("android.intent.action.USER_SWITCHED");
                receiver = new BroadcastReceiver() {
                    @Override public void onReceive(Context ctx, Intent intent) {
                        String action = intent.getAction();
                        if (Intent.ACTION_USER_PRESENT.equals(action) || "android.intent.action.USER_SWITCHED".equals(action) ||
                                !lockGuard.isCaptureAllowed()) {
                            diagnostics.record("capture_canceled broadcast=" + action + " lock=" + lockGuard.state());
                            cancelCapture();
                        }
                    }
                };
                if (Build.VERSION.SDK_INT >= 33)
                    context.registerReceiver(receiver, filter, null, worker, Context.RECEIVER_NOT_EXPORTED);
                else context.registerReceiver(receiver, filter, null, worker);
                receiverRegistered = true;
                reload();
            } catch (RuntimeException e) { policyLog(Log.ERROR, "Policy registration failed", e); }
        });
    }

    private void reload() {
        if (closed) return;
        if (configLoading) { configReloadRequested = true; return; }
        configLoading = true;
        configWorker.post(() -> {
            long readStarted = SystemClock.elapsedRealtime();
            if (diagnostics.isEnabled()) android.util.Log.i(HookEntry.TAG, "Configuration read_started elapsed=" + readStarted);
            android.os.Bundle state = null;
            RuntimeException failure = null;
            try {
                android.os.Bundle batch = diagnostics.take();
                try {
                    state = context.getContentResolver().call(SnapConfig.URI, "get", hookDescription, batch);
                    if (state == null) diagnostics.restore(batch);
                } catch (RuntimeException e) { diagnostics.restore(batch); throw e; }
                if (state == null || !state.containsKey("mode"))
                    throw new IllegalStateException("Configuration provider returned no state");
            } catch (RuntimeException e) { failure = e; }
            if (diagnostics.isEnabled()) android.util.Log.i(HookEntry.TAG, "Configuration readMs=" + (SystemClock.elapsedRealtime() - readStarted) +
                    " success=" + (failure == null));
            diagnostics.record("configuration_read durationMs=" + (SystemClock.elapsedRealtime() - readStarted) +
                    " success=" + (failure == null) + (failure == null ? "" : " error=" + failure));
            android.os.Bundle result = state;
            RuntimeException error = failure;
            if (!closed) worker.post(() -> applyConfiguration(result, error));
        });
    }

    private void applyConfiguration(android.os.Bundle state, RuntimeException failure) {
        configLoading = false;
        if (closed) return;
        if (configReloadRequested) {
            configReloadRequested = false;
            reload();
            return;
        }
        SnapConfig config = null;
        if (failure == null) {
            try { config = SnapConfig.fromBundle(state); }
            catch (RuntimeException e) { failure = e; }
        }
        if (failure != null) {
            stopGesture();
            ready = false;
            worker.removeCallbacks(refresh);
            if (presses.isWaiting(SystemClock.uptimeMillis())) worker.postDelayed(refresh, 250);
            else if (retries++ < 12) worker.postDelayed(refresh, 5000);
            long now = SystemClock.uptimeMillis();
            if (lastConfigWarningAt == 0 || now - lastConfigWarningAt >= 5000) {
                policyLog(Log.WARN, "Module configuration unavailable; waiting for a fresh configuration", failure);
                lastConfigWarningAt = now;
            }
            return;
        }
        diagnostics.setEnabled(state.getBoolean(SnapConfig.DIAGNOSTICS_ENABLED, false));
        if (captureSession != 0 && state.getLong("finished_session", 0) == captureSession) stopGesture();
        int configuredDelay = config.shortcutDuration(config.shortcut);
        if (mode != config.mode || shortcut != config.shortcut || shortcutDelayMs != configuredDelay) stopGesture();
        shortcutScope = config.shortcutScope;
        diagnostics.record("configuration_applied mode=" + config.mode + " shortcut=" + config.shortcut +
                " configuredThresholdMs=" + configuredDelay + " screenOff=" + shortcutScope.screenOff +
                " screenOn=" + shortcutScope.screenOn);
        shortcutDelayMs = configuredDelay;
        shortcut = config.shortcut;
        gesture.setToggle(ShortcutOptions.isToggle(shortcut));
        mode = config.mode;
        lastConfigWarningAt = 0;
        haveConfiguration = true;
        ready = true;
        retries = 0;
        worker.removeCallbacks(refresh);
        worker.removeCallbacks(pendingTimeout);
        if (mode == SnapConfig.OFF || !lockGuard.isCaptureAllowed()) {
            presses.discardWaiting();
            return;
        }
        int selectedKey = ShortcutOptions.keyCode(shortcut);
        ShortcutPress.Press pending = presses.resumeWaiting(selectedKey, SystemClock.uptimeMillis());
        presses.discardWaiting();
        if (pending != null) {
            policyLog(Log.INFO, "Configuration ready; resuming held shortcut key=" + pending.key);
            beginPress(pending, shortcut);
        }
    }

    private void beginPress(ShortcutPress.Press press, int selectedShortcut) {
        if (closed || !ready || mode == SnapConfig.OFF || shortcut != selectedShortcut ||
                !presses.isHeld(press) || !lockGuard.isCaptureAllowed()) {
            diagnostics.record("press_not_armed ready=" + ready + " mode=" + mode + " lock=" + lockGuard.state());
            return;
        }
        gesturePress = press;
        long threshold = ShortcutOptions.holdMs(selectedShortcut, shortcutDelayMs, ViewConfiguration.getLongPressTimeout());
        long due = press.downTime + threshold;
        diagnostics.record("press_armed key=" + press.key + " thresholdMs=" + threshold);
        gesture.down(due - SystemClock.uptimeMillis());
        lockGuard.start();
    }

    boolean intercept(KeyEvent event, int userId) {
        if (closed) return false;
        int key = event.getKeyCode();
        boolean up = event.getAction() == KeyEvent.ACTION_UP;
        boolean eventLocked = lockGuard.isLocked();
        boolean eventAllowed = eventLocked && gestureAllowed();
        boolean volumeEvent = key == KeyEvent.KEYCODE_VOLUME_DOWN || key == KeyEvent.KEYCODE_VOLUME_UP;
        if (volumeEvent && event.getRepeatCount() == 0) {
            diagnostics.record("key=" + key + " action=" + (up ? "up" : "down") +
                    " heldMs=" + Math.max(0, event.getEventTime() - event.getDownTime()) +
                    " thresholdMs=" + ShortcutOptions.holdMs(shortcut, shortcutDelayMs, ViewConfiguration.getLongPressTimeout()) +
                    " canceled=" + event.isCanceled() + " user=" + userId + " mode=" + mode +
                    " shortcut=" + shortcut + " ready=" + ready + " locked=" + eventLocked +
                    " lockState=" + lockGuard.state() + " captureAllowed=" + eventAllowed + " captureActive=" + captureActive +
                    " screenOff=" + shortcutScope.screenOff + " screenOn=" + shortcutScope.screenOn);
        }
        if (up) {
            ShortcutPress.Press released = presses.release(key, event.getDownTime());
            if (released != null && (released.claimed || released.dispatched)) {
                boolean canceled = event.isCanceled() || userId != 0 || !eventAllowed;
                worker.post(() -> {
                    if (canceled || !lockGuard.isCaptureAllowed()) {
                        diagnostics.record("release_canceled lock=" + lockGuard.state());
                        cancelCapture();
                    } else {
                        diagnostics.record("release_processed shortcut=" + shortcut + " captureActive=" + (capture != null));
                        gesture.release();
                        if (capture == null) lockGuard.stop();
                    }
                });
                return released.claimed;
            }
        }
        if (event.getRepeatCount() > 0 && presses.isClaimed(key, event.getDownTime())) {
            if (userId != 0 || !eventAllowed) worker.post(this::cancelCapture);
            return true;
        }
        boolean volume = key == KeyEvent.KEYCODE_VOLUME_DOWN || key == KeyEvent.KEYCODE_VOLUME_UP;
        if (userId != 0 || !eventAllowed) {
            if (volume && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                logRejectedKey(key, userId);
            presses.cancel();
            worker.post(this::cancelCapture);
            if (userId == 0 && eventLocked && volume && !up && event.getRepeatCount() == 0 && !ready)
                worker.post(this::reload);
            return false;
        }
        if (key == KeyEvent.KEYCODE_POWER) {
            diagnostics.record("capture_canceled power_key");
            presses.cancel();
            worker.post(this::cancelCapture);
            return false;
        }
        int selectedShortcut = shortcut;
        int selectedKey = ShortcutOptions.keyCode(selectedShortcut);
        if (!ready) {
            if (volume && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                if (presses.hasOtherKey(key)) {
                    presses.cancel();
                    worker.post(this::cancelCapture);
                    return false;
                }
                logRejectedKey(key, userId);
                boolean consume = haveConfiguration && mode != SnapConfig.OFF && key == selectedKey;
                presses.down(key, event.getDownTime(), consume, true,
                        SystemClock.elapsedRealtime() - Math.max(0, SystemClock.uptimeMillis() - event.getDownTime()));
                worker.removeCallbacks(pendingTimeout);
                worker.postDelayed(pendingTimeout, Math.max(0,
                        event.getDownTime() + ShortcutPress.CONFIG_WAIT_MS - SystemClock.uptimeMillis()));
                worker.post(() -> {
                    retries = 0;
                    if (!configLoading) { worker.removeCallbacks(refresh); reload(); }
                });
                return consume;
            }
            return false;
        }
        if (mode == SnapConfig.OFF) {
            if (volume && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                logRejectedKey(key, userId);
            return false;
        }
        if (volume && key != selectedKey) {
            if (!up && event.getRepeatCount() == 0)
                diagnostics.record("wrong_shortcut_key actual=" + key + " expected=" + selectedKey);
            presses.cancel();
            worker.post(this::cancelCapture);
            return false;
        }
        if (key != selectedKey || up) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            ShortcutPress.Press press = presses.down(key, event.getDownTime(), true, false,
                    SystemClock.elapsedRealtime() - Math.max(0, SystemClock.uptimeMillis() - event.getDownTime()));
            worker.post(() -> beginPress(press, selectedShortcut));
            return true;
        }
        return false;
    }

    private boolean gestureAllowed() {
        return gestureAllowed(captureActive);
    }

    private boolean gestureAllowed(boolean active) {
        try {
            return shortcutScope.allowsControl(active, () -> {
                PowerManager power = context.getSystemService(PowerManager.class);
                if (power == null) throw new IllegalStateException("Power service is not ready");
                return power.isInteractive();
            });
        } catch (RuntimeException e) {
            diagnostics.record("screen_state_unavailable " + e);
            return false;
        }
    }

    private void logRejectedKey(int key, int userId) {
        diagnostics.record("shortcut_rejected key=" + key + " user=" + userId + " lock=" + lockGuard.state() +
                " ready=" + ready + " mode=" + mode + " shortcut=" + shortcut +
                " screenOff=" + shortcutScope.screenOff + " screenOn=" + shortcutScope.screenOn);
        long now = SystemClock.elapsedRealtime();
        if (lastKeyWarningAt >= 0 && now - lastKeyWarningAt < 5000) return;
        lastKeyWarningAt = now;
        policyLog(Log.INFO, "Shortcut pending or rejected: key=" + key +
                " user=" + userId + " lock=" + lockGuard.state() + " configReady=" + ready +
                " mode=" + mode + " shortcut=" + shortcut);
    }

    private void policyLog(int level, String message) {
        diagnostics.record(message);
        if (level >= Log.WARN || diagnostics.isEnabled()) module.log(level, HookEntry.TAG, message);
    }

    private void policyLog(int level, String message, Throwable error) {
        diagnostics.record(message + "\n" + android.util.Log.getStackTraceString(error));
        module.log(level, HookEntry.TAG, message, error);
    }

    private void onLockLost() {
        diagnostics.record("capture_canceled lock=" + lockGuard.state() + " screenAllowed=" + gestureAllowed(false));
        cancelCapture();
    }

    private void stopGesture() {
        presses.cancelDispatched();
        gesture.cancel();
        stopCapture();
    }

    private void cancelCapture() {
        presses.cancel();
        worker.removeCallbacks(pendingTimeout);
        stopGesture();
    }

    private void startCapture() {
        if (closed || !ready || mode == SnapConfig.OFF || !lockGuard.isCaptureAllowed()) {
            gesture.cancel();
            return;
        }
        stopCapture();
        captureSession = SystemClock.elapsedRealtimeNanos();
        captureActive = true;
        captureTrace = new CaptureTrace(captureSession, gesturePress.elapsedTime, "policy", text -> {
            diagnostics.record(text);
            if (diagnostics.isEnabled()) android.util.Log.i(HookEntry.TAG, text);
        });
        CaptureTrace timing = captureTrace;
        timing.mark("shortcut_recognized", "key=" + gesturePress.key);
        Intent service = new Intent(SnapConfig.ACTION_START).putExtra("capture_session", captureSession)
                .putExtra(CaptureTrace.START_ELAPSED, gesturePress.elapsedTime)
                .setClassName(SnapConfig.PACKAGE, SnapConfig.PACKAGE + ".SnapService");
        long session = captureSession;
        capture = new BoundCapture(new BoundCapture.Transport() {
            private ServiceConnection connection;

            @Override public boolean bind(Runnable connected, Runnable disconnected) {
                connection = new ServiceConnection() {
                    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                        try { connected.run(); }
                        catch (RuntimeException e) {
                            if (captureSession == session) cancelCapture();
                            policyLog(Log.ERROR, "Bound capture start failed", e);
                        }
                    }
                    private void disconnect() {
                        try { disconnected.run(); if (captureSession == session) cancelCapture(); }
                        catch (RuntimeException e) { policyLog(Log.ERROR, "Capture binding cleanup failed", e); }
                    }
                    @Override public void onServiceDisconnected(ComponentName name) { disconnect(); }
                    @Override public void onBindingDied(ComponentName name) { disconnect(); }
                    @Override public void onNullBinding(ComponentName name) {
                        policyLog(Log.ERROR, "Capture service returned a null binding");
                        disconnect();
                    }
                };
                int flags = Context.BIND_AUTO_CREATE;
                if (Build.VERSION.SDK_INT >= 30) flags |= Context.BIND_INCLUDE_CAPABILITIES;
                return context.bindService(service, flags, worker::post, connection);
            }

            @Override public void start() {
                if (closed || !ready || mode == SnapConfig.OFF || !lockGuard.isCaptureAllowed())
                    throw new IllegalStateException("Capture gesture is no longer eligible");
                timing.mark("service_bound", "");
                configWorker.post(() -> diagnostics.flush(context));
                context.startForegroundService(service);
                timing.mark("service_start_requested", "");
                worker.removeCallbacks(captureTimeout);
                worker.postDelayed(captureTimeout, SnapConfig.MAX_SESSION_MS + 15_000);
                policyLog(Log.INFO, "Capture started with system service binding, capabilities=" +
                        (Build.VERSION.SDK_INT >= 30));
            }

            @Override public void stop() {
                context.startService(new Intent(SnapConfig.ACTION_STOP).putExtra("capture_session", session)
                        .setClassName(SnapConfig.PACKAGE, SnapConfig.PACKAGE + ".SnapService"));
            }

            @Override public void unbind() { context.unbindService(connection); }
        });
        try {
            timing.mark("bind_requested", "");
            if (capture.begin()) {
                worker.postDelayed(captureTimeout, 15_000);
                lockGuard.start();
            }
            else {
                timing.mark("bind_rejected", "");
                capture = null;
                gesture.cancel();
                policyLog(Log.ERROR, "Capture service binding was rejected");
            }
        } catch (RuntimeException e) {
            capture = null;
            gesture.cancel();
            timing.mark("bind_failed", "error=" + e.getClass().getSimpleName());
            policyLog(Log.ERROR, "Street snap service could not bind", e);
        }
    }

    private void stopCapture() {
        captureActive = false;
        if (captureTrace != null) {
            captureTrace.mark("policy_stop", "keyHeld=" + presses.isHeld(gesturePress) + " locked=" + lockGuard.isLocked());
            captureTrace = null;
        }
        lockGuard.stop();
        worker.removeCallbacks(captureTimeout);
        captureSession = 0;
        BoundCapture current = capture;
        capture = null;
        try {
            if (current != null) current.stop();
        } catch (RuntimeException e) {
            cleanupFailed = true;
            policyLog(Log.ERROR, "Street snap service could not stop", e);
        }
    }

    boolean closeAndAwait(long timeoutMs) throws InterruptedException {
        if (Looper.myLooper() == worker.getLooper() || Looper.myLooper() == configWorker.getLooper()) return false;
        closed = true;
        ready = false;
        mode = SnapConfig.OFF;
        presses.cancel();
        configWorker.removeCallbacksAndMessages(null);
        configThread.quitSafely();
        CountDownLatch cleaned = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean success = new java.util.concurrent.atomic.AtomicBoolean(true);
        worker.removeCallbacksAndMessages(null);
        if (!worker.post(() -> {
            try {
                gesture.cancel();
                stopCapture();
                if (observerRegistered) {
                    context.getContentResolver().unregisterContentObserver(observer);
                    observerRegistered = false;
                }
                if (diagnosticReceiverRegistered) {
                    context.unregisterReceiver(diagnosticReceiver);
                    diagnosticReceiverRegistered = false;
                }
                if (receiverRegistered) {
                    context.unregisterReceiver(receiver);
                    receiverRegistered = false;
                }
            } catch (RuntimeException e) {
                success.set(false);
                policyLog(Log.ERROR, "Hot reload policy cleanup failed", e);
            } finally {
                worker.removeCallbacksAndMessages(null);
                thread.quitSafely();
                cleaned.countDown();
            }
        })) return !thread.isAlive() && !configThread.isAlive();
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        if (!cleaned.await(timeoutMs, TimeUnit.MILLISECONDS)) return false;
        thread.join(Math.max(1, deadline - SystemClock.elapsedRealtime()));
        configThread.join(Math.max(1, deadline - SystemClock.elapsedRealtime()));
        return success.get() && !cleanupFailed && !thread.isAlive() && !configThread.isAlive();
    }
}
