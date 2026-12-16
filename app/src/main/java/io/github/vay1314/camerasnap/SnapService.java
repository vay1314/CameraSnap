package io.github.vay1314.camerasnap;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

public final class SnapService extends Service {
    private static final String CHANNEL = "street_snap";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::requestStop;
    private PowerManager.WakeLock wakeLock;
    private CaptureEngine engine;
    private PowerManager power;
    private CaptureLockGuard lockGuard;
    private boolean thermalRegistered;
    private boolean receiverRegistered;
    private boolean closing, restartAfterClose;
    private long activeSession, activeOriginElapsed;
    private int activeMode = SnapConfig.OFF;
    private final PowerManager.OnThermalStatusChangedListener thermalListener = status -> {
        if (status >= PowerManager.THERMAL_STATUS_SEVERE && engine != null && !closing)
            engine.stop(AppText.of(R.string.thermal_stop));
    };
    private final BroadcastReceiver stopReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_USER_PRESENT.equals(action) || "android.intent.action.USER_SWITCHED".equals(action) ||
                    !lockGuard.isLocked()) requestStop();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        AppLog.init(this);
        updateNotificationChannel();
        power = getSystemService(PowerManager.class);
        lockGuard = new CaptureLockGuard(CaptureLockGuard.probe(this), new CaptureLockGuard.Scheduler() {
            @Override public void schedule(Runnable task, long delay) { main.postDelayed(task, delay); }
            @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
        }, this::requestStop);
        try {
            power.addThermalStatusListener(getMainExecutor(), thermalListener);
            thermalRegistered = true;
        } catch (RuntimeException e) { AppLog.w(HookEntry.TAG, "Thermal monitoring unavailable", e); }
    }

    private void updateNotificationChannel() {
        Context localized = AppLanguage.wrap(this);
        NotificationChannel channel = new NotificationChannel(CHANNEL, localized.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private Notification captureNotification(int mode) {
        Context localized = AppLanguage.wrap(this);
        SnapConfig config = SnapConfig.read(this);
        Intent stop = new Intent(this, SnapService.class).setAction(SnapConfig.ACTION_STOP);
        PendingIntent action = PendingIntent.getService(this, 0, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle(localized.getString(mode == SnapConfig.VIDEO ? R.string.notification_video : R.string.notification_photo))
                .setContentText(localized.getString(ShortcutOptions.stopHint(config.shortcut), config.shortcutDuration(config.shortcut)))
                .setOngoing(true).addAction(new Notification.Action.Builder(null, localized.getString(R.string.stop), action).build()).build();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        updateNotificationChannel();
        if (engine != null)
            getSystemService(NotificationManager.class).notify(1, captureNotification(activeMode));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && SnapConfig.ACTION_STOP.equals(intent.getAction())) {
            long session = intent.getLongExtra("capture_session", 0);
            if (session == 0 || session == activeSession) requestStop();
            return START_NOT_STICKY;
        }
        if (intent == null || !SnapConfig.ACTION_START.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        activeSession = intent.getLongExtra("capture_session", 0);
        activeOriginElapsed = intent.getLongExtra(CaptureTrace.START_ELAPSED, 0);
        SnapConfig config = SnapConfig.read(this);
        CaptureTrace trace = new CaptureTrace(activeSession, activeOriginElapsed);
        trace.mark("service_received", "mode=" + config.mode);
        try {
            Notification notification = captureNotification(config.mode);
            if (Build.VERSION.SDK_INT >= 30) {
                int types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                if (config.mode == SnapConfig.VIDEO) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                startForeground(1, notification, types);
            } else startForeground(1, notification);
            if (config.mode == SnapConfig.OFF || !lockGuard.isLocked() ||
                    checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ||
                    (config.mode == SnapConfig.VIDEO && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)) {
                trace.mark("start_rejected", "lock=" + lockGuard.state() + " mode=" + config.mode +
                        " screenOff=" + config.shortcutScope.screenOff + " screenOn=" + config.shortcutScope.screenOn +
                        " cameraPermission=" + checkSelfPermission(Manifest.permission.CAMERA) +
                        " microphonePermission=" + checkSelfPermission(Manifest.permission.RECORD_AUDIO));
                SnapConfig.status(this, R.string.start_check);
                requestStop();
                return START_NOT_STICKY;
            }
            if (engine != null) {
                trace.mark("service_already_active", "closing=" + closing);
                if (closing) restartAfterClose = true;
                return START_NOT_STICKY;
            }
            if (isThermalConstrained()) {
                trace.mark("start_rejected", "reason=thermal");
                SnapConfig.status(this, R.string.start_hot);
                requestStop();
                return START_NOT_STICKY;
            }
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CameraSnap:Capture");
            wakeLock.acquire(SnapConfig.MAX_SESSION_MS + 15_000);
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction("android.intent.action.USER_SWITCHED");
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(stopReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(stopReceiver, filter);
            receiverRegistered = true;
            main.postDelayed(timeout, SnapConfig.MAX_SESSION_MS);
            activeMode = config.mode;
            trace.mark("service_ready", "");
            engine = new CaptureEngine(this, config, this::requestStop, trace);
            engine.start();
            lockGuard.start();
        } catch (Exception e) {
            trace.mark("service_failure", "error=" + e.getClass().getSimpleName());
            AppLog.e(HookEntry.TAG, "Capture start failed", e);
            SnapConfig.status(this, R.string.start_failed, AppText.error(e));
            requestStop();
        }
        return START_NOT_STICKY;
    }

    private void finishSession() {
        if (activeSession == 0) return;
        SnapConfig.prefs(this).edit().putLong("finished_session", activeSession).apply();
        activeSession = 0;
        getContentResolver().notifyChange(SnapConfig.URI, null);
    }

    private void requestStop() {
        lockGuard.stop();
        finishSession();
        restartAfterClose = false;
        if (engine == null) { stopSelf(); return; }
        if (closing) return;
        closing = true;
        main.removeCallbacks(timeout);
        engine.close(() -> {
            engine = null;
            closing = false;

            if (restartAfterClose) {
                restartAfterClose = false;
                if (receiverRegistered) { unregisterReceiver(stopReceiver); receiverRegistered = false; }
                if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
                onStartCommand(new Intent(SnapConfig.ACTION_START).putExtra("capture_session", activeSession)
                        .putExtra(CaptureTrace.START_ELAPSED, activeOriginElapsed), 0, 0);
            } else stopSelf();
        });
    }

    private boolean isThermalConstrained() {
        try { return power.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_SEVERE; }
        catch (RuntimeException e) { AppLog.w(HookEntry.TAG, "Thermal status unavailable", e); return false; }
    }

    @Override public void onDestroy() {
        if (lockGuard != null) lockGuard.stop();
        finishSession();
        main.removeCallbacks(timeout);
        if (engine != null) engine.close();
        if (thermalRegistered) {
            try { power.removeThermalStatusListener(thermalListener); }
            catch (RuntimeException e) { AppLog.w(HookEntry.TAG, "Cannot remove thermal listener", e); }
            thermalRegistered = false;
        }
        if (receiverRegistered) unregisterReceiver(stopReceiver);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return new Binder(); }
}
