package io.github.vay1314.camerasnap;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.util.Log;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class CaptureLockGuard {
    static final long CHECK_INTERVAL_MS = 250;
    interface Scheduler {
        void schedule(Runnable task, long delayMs);
        void cancel(Runnable task);
    }
    private final BooleanSupplier locked;
    private final BooleanSupplier allowed;
    private final Scheduler scheduler;
    private final Runnable onUnlock;
    private boolean monitoring;
    private final Runnable check = this::check;

    CaptureLockGuard(BooleanSupplier locked, Scheduler scheduler, Runnable onUnlock) {
        this(locked, () -> true, scheduler, onUnlock);
    }

    CaptureLockGuard(BooleanSupplier locked, BooleanSupplier allowed, Scheduler scheduler, Runnable onUnlock) {
        this.locked = locked;
        this.allowed = allowed;
        this.scheduler = scheduler;
        this.onUnlock = onUnlock;
    }

    static BooleanSupplier probe(Context context) {
        return probe(context, error -> AppLog.w(HookEntry.TAG,
                "Lock state unavailable; capture blocked, service lookup will retry", error));
    }

    static BooleanSupplier probe(Context context, Consumer<RuntimeException> warning) {
        long[] lastWarning = {-1};
        return new RecoveringProbe(() -> {
            Context lookup = context.createConfigurationContext(new Configuration(context.getResources().getConfiguration()));
            KeyguardManager keyguard = lookup.getSystemService(KeyguardManager.class);
            return keyguard == null ? null : keyguard::isKeyguardLocked;
        }, error -> {
            long now = SystemClock.elapsedRealtime();
            if (lastWarning[0] < 0 || now - lastWarning[0] >= 5000) {
                lastWarning[0] = now;
                warning.accept(error);
            }
        });
    }

    static final class RecoveringProbe implements BooleanSupplier {
        private final Supplier<BooleanSupplier> factory;
        private final Consumer<RuntimeException> warning;
        private BooleanSupplier current;

        RecoveringProbe(Supplier<BooleanSupplier> factory, Consumer<RuntimeException> warning) {
            this.factory = factory;
            this.warning = warning;
        }

        @Override public synchronized boolean getAsBoolean() {
            try {
                if (current == null) current = factory.get();
                if (current == null) throw new IllegalStateException("Keyguard service is not ready");
                return current.getAsBoolean();
            } catch (RuntimeException e) {
                current = null;
                warning.accept(e);
                throw e;
            }
        }
    }

    private volatile String state = "unknown";

    boolean isLocked() {
        try {
            boolean result = locked.getAsBoolean();
            state = result ? "locked" : "unlocked";
            return result;
        } catch (RuntimeException e) {
            state = "unknown";
            return false;
        }
    }

    String state() { return state; }

    boolean isCaptureAllowed() {
        if (!isLocked()) return false;
        try { return allowed.getAsBoolean(); }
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
        if (!isCaptureAllowed()) {
            monitoring = false;
            onUnlock.run();
        } else scheduler.schedule(check, CHECK_INTERVAL_MS);
    }
}
