package io.github.vay1314.camerasnap;

import org.junit.Test;
import static org.junit.Assert.*;

public class CaptureLockGuardTest {
    private static final class Fixture implements CaptureLockGuard.Scheduler {
        boolean locked = true;
        int stops, scheduled;
        long delay;
        Runnable pending;
        final CaptureLockGuard guard = new CaptureLockGuard(() -> locked, this, () -> stops++);
        @Override public void schedule(Runnable task, long delayMs) {
            pending = task;
            delay = delayMs;
            scheduled++;
        }
        @Override public void cancel(Runnable task) { if (pending == task) pending = null; }
        void tick() {
            Runnable task = pending;
            pending = null;
            if (task != null) task.run();
        }
    }

    @Test public void serviceIsNotAcquiredDuringProbeConstruction() {
        int[] acquisitions = {0};
        CaptureLockGuard.RecoveringProbe probe = new CaptureLockGuard.RecoveringProbe(() -> {
            acquisitions[0]++;
            return () -> true;
        }, error -> fail(error.toString()));
        assertEquals(0, acquisitions[0]);
        assertTrue(probe.getAsBoolean());
        assertTrue(probe.getAsBoolean());
        assertEquals(1, acquisitions[0]);
    }

    @Test public void missingBootServiceIsRetriedOnNextLockCheck() {
        Fixture f = new Fixture();
        int[] acquisitions = {0}, warnings = {0};
        CaptureLockGuard.RecoveringProbe probe = new CaptureLockGuard.RecoveringProbe(() ->
                ++acquisitions[0] == 1 ? null : () -> f.locked, error -> warnings[0]++);
        CaptureLockGuard guard = new CaptureLockGuard(probe, f, () -> f.stops++);
        assertFalse(guard.isLocked());
        assertEquals("unknown", guard.state());
        assertTrue(guard.isLocked());
        assertEquals("locked", guard.state());
        assertEquals(2, acquisitions[0]);
        assertEquals(1, warnings[0]);
        guard.start();
        f.locked = false;
        f.tick();
        assertEquals(1, f.stops);
        assertEquals("unlocked", guard.state());
    }

    @Test public void failedBootAcquisitionCanRecoverAfterMultipleChecks() {
        Fixture f = new Fixture();
        int[] acquisitions = {0};
        CaptureLockGuard.RecoveringProbe probe = new CaptureLockGuard.RecoveringProbe(() -> {
            if (++acquisitions[0] <= 3) throw new IllegalStateException("Service not published");
            return () -> true;
        }, error -> { });
        CaptureLockGuard guard = new CaptureLockGuard(probe, f, () -> f.stops++);
        for (int i = 0; i < 3; i++) assertFalse(guard.isLocked());
        assertTrue(guard.isLocked());
        assertEquals(4, acquisitions[0]);
    }

    @Test public void queryFailureDiscardsManagerAndReacquiresService() {
        Fixture f = new Fixture();
        int[] acquisitions = {0}, queries = {0};
        CaptureLockGuard.RecoveringProbe probe = new CaptureLockGuard.RecoveringProbe(() -> {
            if (++acquisitions[0] == 1) return () -> {
                if (++queries[0] > 1) throw new IllegalStateException("Disconnected");
                return true;
            };
            return () -> false;
        }, error -> { });
        CaptureLockGuard guard = new CaptureLockGuard(probe, f, () -> f.stops++);
        assertTrue(guard.isLocked());
        assertFalse(guard.isLocked());
        assertEquals("unknown", guard.state());
        assertFalse(guard.isLocked());
        assertEquals("unlocked", guard.state());
        assertEquals(2, acquisitions[0]);
    }

    @Test public void serviceLossStopsCaptureAndLaterLockedSessionCanStart() {
        Fixture f = new Fixture();
        boolean[] available = {true};
        CaptureLockGuard.RecoveringProbe probe = new CaptureLockGuard.RecoveringProbe(() -> () -> {
            if (!available[0]) throw new IllegalStateException("Service unavailable");
            return true;
        }, error -> { });
        CaptureLockGuard guard = new CaptureLockGuard(probe, f, () -> f.stops++);
        guard.start();
        available[0] = false;
        f.tick();
        assertEquals(1, f.stops);
        assertNull(f.pending);
        available[0] = true;
        guard.start();
        assertNotNull(f.pending);
        assertEquals(1, f.stops);
    }

    @Test public void remainsAllowedWhileKeyguardIsShowing() {
        Fixture f = new Fixture();
        f.guard.start();
        f.tick();
        assertTrue(f.guard.isLocked());
        assertEquals(0, f.stops);
        assertEquals(250, f.delay);
        assertNotNull(f.pending);
    }

    @Test public void unlockingStopsOnceEvenWithoutBroadcast() {
        Fixture f = new Fixture();
        f.guard.start();
        f.locked = false;
        f.tick();
        f.tick();
        assertFalse(f.guard.isLocked());
        assertEquals(1, f.stops);
        assertNull(f.pending);
    }

    @Test public void startingUnlockedStopsImmediately() {
        Fixture f = new Fixture();
        f.locked = false;
        f.guard.start();
        assertEquals(1, f.stops);
        assertEquals(0, f.scheduled);
    }

    @Test public void canceledMonitoringDoesNotStopLaterSession() {
        Fixture f = new Fixture();
        f.guard.start();
        Runnable stale = f.pending;
        f.guard.stop();
        f.locked = false;
        stale.run();
        assertEquals(0, f.stops);
        assertNull(f.pending);
        f.locked = true;
        f.guard.start();
        assertNotNull(f.pending);
    }

    @Test public void lockStateQueryFailureDoesNotAllowCapture() {
        Fixture f = new Fixture();
        CaptureLockGuard guard = new CaptureLockGuard(() -> { throw new IllegalStateException(); },
                f, () -> f.stops++);
        assertFalse(guard.isLocked());
        guard.start();
        assertEquals(1, f.stops);
        assertNull(f.pending);
    }

    @Test public void unlockCancelsLatchedVolumeUpCapture() {
        Fixture f = new Fixture();
        int[] actions = new int[2];
        Runnable[] trigger = new Runnable[1];
        PressGesture gesture = new PressGesture(new PressGesture.Scheduler() {
            @Override public void schedule(Runnable task, long delay) { trigger[0] = task; }
            @Override public void cancel(Runnable task) { trigger[0] = null; }
        }, new PressGesture.Actions() {
            @Override public void start() { actions[0]++; }
            @Override public void stop() { actions[1]++; }
        });
        CaptureLockGuard guard = new CaptureLockGuard(() -> f.locked, f, gesture::cancel);
        gesture.setToggle(true);
        gesture.down(1000);
        trigger[0].run();
        gesture.release();
        guard.start();
        f.tick();
        assertEquals(1, actions[0]);
        assertEquals(0, actions[1]);
        f.locked = false;
        f.tick();
        assertEquals(1, actions[1]);
        assertNull(f.pending);
    }

    @Test public void unlockDuringLongPressPreventsDelayedCapture() {
        Fixture f = new Fixture();
        int[] starts = new int[1];
        Runnable[] trigger = new Runnable[1];
        PressGesture gesture = new PressGesture(new PressGesture.Scheduler() {
            @Override public void schedule(Runnable task, long delay) { trigger[0] = task; }
            @Override public void cancel(Runnable task) { trigger[0] = null; }
        }, new PressGesture.Actions() {
            @Override public void start() { starts[0]++; }
            @Override public void stop() { }
        });
        CaptureLockGuard guard = new CaptureLockGuard(() -> f.locked, f, gesture::cancel);
        gesture.down(1000);
        Runnable stale = trigger[0];
        guard.start();
        f.locked = false;
        f.tick();
        stale.run();
        assertEquals(0, starts[0]);
    }
}
