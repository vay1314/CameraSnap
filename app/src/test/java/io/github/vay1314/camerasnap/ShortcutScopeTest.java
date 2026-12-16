package io.github.vay1314.camerasnap;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShortcutScopeTest {
    private static final class Fixture implements CaptureLockGuard.Scheduler {
        boolean locked = true, interactive, active;
        ShortcutScope scope = ShortcutScope.DEFAULT;
        Runnable pending;
        int stops;
        final CaptureLockGuard guard;

        Fixture() { this(() -> { }); }
        Fixture(Runnable stopped) {
            guard = new CaptureLockGuard(() -> locked, () -> scope.allowsControl(active, () -> interactive), this,
                    () -> { stops++; stopped.run(); });
        }
        @Override public void schedule(Runnable task, long delayMs) { pending = task; }
        @Override public void cancel(Runnable task) { if (pending == task) pending = null; }
        void tick() {
            Runnable task = pending;
            pending = null;
            if (task != null) task.run();
        }
    }

    @Test public void defaultsPreserveBothScreenStatesWithoutEarlyServiceLookup() {
        assertTrue(ShortcutScope.DEFAULT.screenOff);
        assertTrue(ShortcutScope.DEFAULT.screenOn);
        assertTrue(ShortcutScope.DEFAULT.allows(() -> { throw new AssertionError("Unnecessary power lookup"); }));
    }

    @Test public void switchesIndependentlyControlTheirScreenStates() {
        for (boolean off : new boolean[]{false, true}) {
            for (boolean on : new boolean[]{false, true}) {
                ShortcutScope scope = new ShortcutScope(off, on);
                assertEquals(off, scope.allows(() -> false));
                assertEquals(on, scope.allows(() -> true));
            }
        }
    }

    @Test public void bothDisabledDoNotNeedPowerService() {
        assertFalse(new ShortcutScope(false, false).allows(() -> {
            throw new AssertionError("Unnecessary power lookup");
        }));
    }

    @Test public void unlockedPhoneNeverAllowsCaptureInAnyConfiguration() {
        Fixture f = new Fixture();
        f.locked = false;
        for (boolean off : new boolean[]{false, true}) {
            for (boolean on : new boolean[]{false, true}) {
                f.scope = new ShortcutScope(off, on);
                f.interactive = false;
                assertFalse(f.guard.isCaptureAllowed());
                f.interactive = true;
                assertFalse(f.guard.isCaptureAllowed());
            }
        }
    }

    @Test public void enteringDisabledScreenStateCancelsPendingTriggerWithoutPretendingPhoneUnlocked() {
        for (boolean initiallyOn : new boolean[]{false, true}) {
            Fixture f = new Fixture();
            f.scope = new ShortcutScope(!initiallyOn, initiallyOn);
            f.interactive = initiallyOn;
            f.guard.start();
            assertNotNull(f.pending);
            f.interactive = !initiallyOn;
            f.tick();
            f.tick();
            assertEquals(1, f.stops);
            assertNull(f.pending);
            assertTrue(f.guard.isLocked());
            assertEquals("locked", f.guard.state());
            assertFalse(f.guard.isCaptureAllowed());
        }
    }

    @Test public void screenTransitionsDoNotStopCaptureWhenBothEnabled() {
        Fixture f = new Fixture();
        f.guard.start();
        for (int i = 0; i < 4; i++) {
            f.interactive = !f.interactive;
            f.tick();
            assertEquals(0, f.stops);
            assertNotNull(f.pending);
        }
    }

    @Test public void disabledStateRejectsStartWithoutSchedulingMonitor() {
        Fixture f = new Fixture();
        f.scope = new ShortcutScope(false, false);
        assertFalse(f.guard.isCaptureAllowed());
        f.guard.start();
        assertEquals(1, f.stops);
        assertNull(f.pending);
    }

    @Test public void disablingCurrentStateCancelsPendingTriggerWithoutNeedingBroadcast() {
        Fixture f = new Fixture();
        f.guard.start();
        f.scope = new ShortcutScope(false, true);
        f.tick();
        assertEquals(1, f.stops);
        assertNull(f.pending);
    }

    @Test public void unavailableScreenQueryBlocksCaptureButCanRecover() {
        boolean[] failed = {true};
        Fixture f = new Fixture();
        ShortcutScope scope = new ShortcutScope(true, false);
        CaptureLockGuard guard = new CaptureLockGuard(() -> true, () -> scope.allows(() -> {
            if (failed[0]) throw new IllegalStateException("Power service unavailable");
            return false;
        }), f, () -> f.stops++);
        assertFalse(guard.isCaptureAllowed());
        assertEquals("locked", guard.state());
        failed[0] = false;
        assertTrue(guard.isCaptureAllowed());
    }

    @Test public void screenChangeCancelsColdPendingKeyWithoutLaterReplay() {
        ShortcutPress presses = new ShortcutPress();
        Fixture f = new Fixture(presses::cancel);
        f.scope = new ShortcutScope(true, false);
        presses.down(25, 1000, false, true);
        f.guard.start();
        f.interactive = true;
        f.tick();
        f.interactive = false;
        assertTrue(f.guard.isCaptureAllowed());
        assertNull(presses.resumeWaiting(25, 2000));
    }

    @Test public void ownedPendingKeyKeepsItsReleaseAfterEnteringDisabledState() {
        for (int key : new int[]{24, 25}) {
            ShortcutPress presses = new ShortcutPress();
            Fixture f = new Fixture(presses::cancel);
            f.scope = new ShortcutScope(true, false);
            ShortcutPress.Press press = presses.down(key, 1000, true, false);
            f.guard.start();
            f.interactive = true;
            f.tick();
            assertFalse(presses.isHeld(press));
            assertTrue(presses.isClaimed(key, 1000));
            assertTrue(presses.release(key, 1000).claimed);
            assertFalse(presses.isClaimed(key, 1000));
            assertNull(presses.release(key, 1000));
        }
    }

    @Test public void startedCaptureSurvivesScreenChangeAndStillAcceptsItsStopGesture() {
        for (int option : new int[]{ShortcutOptions.HOLD_DOWN, ShortcutOptions.TOGGLE_DOWN, ShortcutOptions.TOGGLE_UP}) {
            Runnable[] timer = new Runnable[1];
            int[] actions = new int[2];
            PressGesture[] current = new PressGesture[1];
            Fixture f = new Fixture(() -> current[0].cancel());
            f.scope = new ShortcutScope(true, false);
            PressGesture gesture = new PressGesture(new PressGesture.Scheduler() {
                @Override public void schedule(Runnable task, long delayMs) { timer[0] = task; }
                @Override public void cancel(Runnable task) { timer[0] = null; }
            }, new PressGesture.Actions() {
                @Override public void start() { actions[0]++; f.active = true; }
                @Override public void stop() { actions[1]++; f.active = false; f.guard.stop(); }
            });
            current[0] = gesture;
            gesture.setToggle(ShortcutOptions.isToggle(option));
            gesture.down(1000);
            timer[0].run();
            if (ShortcutOptions.isToggle(option)) gesture.release();
            f.guard.start();
            f.interactive = true;
            f.tick();
            assertEquals(1, actions[0]);
            assertEquals(0, actions[1]);
            assertTrue(f.guard.isCaptureAllowed());
            if (ShortcutOptions.isToggle(option)) {
                gesture.down(1000);
                timer[0].run();
            }
            gesture.release();
            assertEquals(1, actions[1]);
            assertFalse(f.guard.isCaptureAllowed());
        }
    }

    @Test public void startedCaptureIgnoresScopeChangesButStillStopsOnUnlock() {
        Fixture f = new Fixture();
        f.active = true;
        f.guard.start();
        f.scope = new ShortcutScope(false, false);
        f.interactive = true;
        f.tick();
        assertEquals(0, f.stops);
        assertTrue(f.guard.isCaptureAllowed());
        f.locked = false;
        f.tick();
        assertEquals(1, f.stops);
        assertFalse(f.guard.isCaptureAllowed());
    }

    @Test public void ongoingControlDoesNotDependOnScreenServiceAvailability() {
        assertTrue(new ShortcutScope(false, false).allowsControl(true, () -> {
            throw new AssertionError("Ongoing capture must not query the screen");
        }));
    }

    @Test public void recognizedCaptureCanFinishBindingAfterNotificationLightsScreen() {
        Fixture f = new Fixture();
        f.scope = new ShortcutScope(true, false);
        assertTrue(f.guard.isCaptureAllowed());
        f.active = true;
        Runnable[] connected = new Runnable[1];
        int[] starts = new int[1];
        BoundCapture capture = new BoundCapture(new BoundCapture.Transport() {
            @Override public boolean bind(Runnable ready, Runnable disconnected) { connected[0] = ready; return true; }
            @Override public void start() {
                assertTrue(f.guard.isCaptureAllowed());
                starts[0]++;
            }
            @Override public void stop() { }
            @Override public void unbind() { }
        });
        assertTrue(capture.begin());
        f.guard.start();
        f.interactive = true;
        f.tick();
        assertEquals(0, f.stops);
        connected[0].run();
        assertEquals(1, starts[0]);
        capture.stop();
    }

    @Test public void screenChangeBeforeThresholdCancelsDelayedTriggerForAllModes() {
        for (int option : new int[]{ShortcutOptions.HOLD_DOWN, ShortcutOptions.TOGGLE_DOWN, ShortcutOptions.TOGGLE_UP}) {
            Runnable[] timer = new Runnable[1];
            int[] starts = new int[1];
            PressGesture gesture = new PressGesture(new PressGesture.Scheduler() {
                @Override public void schedule(Runnable task, long delayMs) { timer[0] = task; }
                @Override public void cancel(Runnable task) { timer[0] = null; }
            }, new PressGesture.Actions() {
                @Override public void start() { starts[0]++; }
                @Override public void stop() { }
            });
            Fixture f = new Fixture(gesture::cancel);
            f.scope = new ShortcutScope(true, false);
            gesture.setToggle(ShortcutOptions.isToggle(option));
            gesture.down(1000);
            Runnable stale = timer[0];
            f.guard.start();
            f.interactive = true;
            f.tick();
            assertNull(timer[0]);
            f.interactive = false;
            stale.run();
            assertEquals(0, starts[0]);
        }
    }
}
