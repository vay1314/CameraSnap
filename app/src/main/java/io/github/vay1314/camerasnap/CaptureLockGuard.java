package io.github.vay1314.camerasnap;

import android.app.KeyguardManager;
import android.content.Context;
import java.util.function.BooleanSupplier;

final class CaptureLockGuard {
    static final long CHECK_INTERVAL_MS = 250;
    interface Scheduler {
        void schedule(Runnable task, long delayMs);
        void cancel(Runnable task);
    }
    private final BooleanSupplier locked;
    private final Scheduler scheduler;
    private final Runnable onUnlock;
    private boolean monitoring;
    private final Runnable check = this::check;

    CaptureLockGuard(BooleanSupplier locked, Scheduler scheduler, Runnable onUnlock) {
        this.locked = locked;
        this.scheduler = scheduler;
        this.onUnlock = onUnlock;
    }

    static BooleanSupplier probe(Context context) {
        try {
            KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
            return () -> keyguard != null && keyguard.isKeyguardLocked();
        } catch (RuntimeException e) { return () -> false; }
    }

    boolean isLocked() {
        try { return locked.getAsBoolean(); }
        catch (RuntimeException e) { return false; }
    }

    void start() {
        stop();
        monitoring = true;
        check();
    }

    void stop() {
        monitoring = false;
        scheduler.cancel(check);
    }

    private void check() {
        if (!monitoring) return;
        if (!isLocked()) {
            monitoring = false;
            onUnlock.run();
        } else scheduler.schedule(check, CHECK_INTERVAL_MS);
    }
}
