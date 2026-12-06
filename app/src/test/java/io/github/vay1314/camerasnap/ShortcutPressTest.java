package io.github.vay1314.camerasnap;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShortcutPressTest {
    @Test public void configurationRecoveryResumesTheCurrentHeldPressWithoutSplittingSystemEvents() {
        ShortcutPress presses = new ShortcutPress();
        ShortcutPress.Press press = presses.down(25, 1000, false, true);
        assertFalse(presses.isClaimed(25, 1000));
        assertSame(press, presses.resumeWaiting(25, 1800));
        assertFalse(presses.isClaimed(25, 1000));
        assertTrue(press.dispatched);
        assertEquals(1000, press.downTime);
        assertNull(presses.resumeWaiting(25, 1900));
    }

    @Test public void releaseBeforeReadCompletesCannotStartCapture() {
        ShortcutPress presses = new ShortcutPress();
        ShortcutPress.Press press = presses.down(25, 1000, false, true);
        assertSame(press, presses.release(25, 1000));
        assertFalse(presses.isHeld(press));
        assertNull(presses.resumeWaiting(25, 1800));
    }

    @Test public void wrongShortcutIsNeverClaimedAndCanBeDiscarded() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(24, 1000, false, true);
        assertNull(presses.resumeWaiting(25, 1800));
        presses.discardWaiting();
        assertFalse(presses.isWaiting(1800));
        assertNull(presses.release(24, 1000));
    }

    @Test public void pendingPressExpiresRatherThanStartingMuchLater() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(25, 1000, false, true);
        assertTrue(presses.isWaiting(5999));
        assertNull(presses.resumeWaiting(25, 6000));
        assertFalse(presses.isWaiting(6000));
    }

    @Test public void expiredCachedShortcutStillConsumesItsMatchingRelease() {
        ShortcutPress presses = new ShortcutPress();
        ShortcutPress.Press press = presses.down(25, 1000, true, true);
        assertNull(presses.resumeWaiting(25, 6000));
        assertTrue(presses.isClaimed(25, 1000));
        assertSame(press, presses.release(25, 1000));
        assertNull(presses.resumeWaiting(25, 6100));
    }

    @Test public void cancelForUnlockOrPowerPreventsDeferredStart() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(25, 1000, false, true);
        presses.discardWaiting();
        assertNull(presses.resumeWaiting(25, 1600));
    }

    @Test public void staleReleaseDoesNotCancelANewerPressOfTheSameKey() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(25, 1000, false, true);
        ShortcutPress.Press current = presses.down(25, 1800, false, true);
        assertNull(presses.release(25, 1000));
        assertSame(current, presses.resumeWaiting(25, 2000));
    }

    @Test public void discardingPendingStateDoesNotLoseAnAlreadyClaimedKeyUp() {
        ShortcutPress presses = new ShortcutPress();
        ShortcutPress.Press press = presses.down(25, 1000, true, true);
        presses.discardWaiting();
        assertNull(presses.resumeWaiting(25, 1800));
        assertTrue(presses.release(25, 1000).claimed);
        assertFalse(presses.isHeld(press));
    }

    @Test public void releaseAfterResumeIsForwardedAndStillEndsTheCapturePress() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(24, 1000, false, true);
        ShortcutPress.Press press = presses.resumeWaiting(24, 2000);
        assertSame(press, presses.release(24, 1000));
        assertFalse(press.claimed);
        assertTrue(press.dispatched);
        assertFalse(presses.isHeld(press));
    }

    @Test public void normalReadyPressIsNotReplayedByConfigurationNotifications() {
        ShortcutPress presses = new ShortcutPress();
        ShortcutPress.Press press = presses.down(25, 1000, true, false);
        assertNull(presses.resumeWaiting(25, 1200));
        assertTrue(presses.isHeld(press));
        assertTrue(presses.isClaimed(25, 1000));
    }

    @Test public void asynchronousReleaseCannotStartOrStopAToggleBeforeWorkerHandlesKeyUp() {
        ShortcutPress presses = new ShortcutPress();
        ShortcutPress.Press[] current = new ShortcutPress.Press[1];
        Runnable[] timer = new Runnable[1];
        int[] actions = new int[2];
        PressGesture gesture = new PressGesture(new PressGesture.Scheduler() {
            @Override public void schedule(Runnable task, long delay) { timer[0] = task; }
            @Override public void cancel(Runnable task) { timer[0] = null; }
        }, new PressGesture.Actions() {
            @Override public void start() { actions[0]++; }
            @Override public void stop() { actions[1]++; }
        }, () -> presses.isHeld(current[0]));
        gesture.setToggle(true);
        current[0] = presses.down(24, 1000, true, false);
        gesture.down(1000);
        presses.release(24, 1000);
        timer[0].run();
        assertEquals(0, actions[0]);
        gesture.release();
        current[0] = presses.down(24, 3000, true, false);
        gesture.down(1000);
        timer[0].run();
        presses.release(24, 3000);
        gesture.release();
        assertEquals(1, actions[0]);
        current[0] = presses.down(24, 5000, true, false);
        gesture.down(1000);
        presses.release(24, 5000);
        timer[0].run();
        assertEquals(0, actions[1]);
    }

    @Test public void cancelAfterClaimPreventsQueuedTriggerButKeepsOwnedRelease() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(25, 1000, true, true);
        ShortcutPress.Press press = presses.resumeWaiting(25, 1800);
        presses.cancel();
        assertFalse(presses.isHeld(press));
        assertTrue(presses.release(25, 1000).claimed);
    }

    @Test public void configurationChangeCanCancelActiveGestureWithoutLosingPendingRecovery() {
        ShortcutPress presses = new ShortcutPress();
        ShortcutPress.Press pending = presses.down(25, 1000, true, true);
        presses.cancelDispatched();
        assertSame(pending, presses.resumeWaiting(25, 1800));
        presses.cancelDispatched();
        assertFalse(presses.isHeld(pending));
    }

    @Test public void anotherVolumeKeyCanCancelColdStartBeforeConfigurationArrives() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(25, 1000, false, true);
        assertTrue(presses.hasOtherKey(24));
        assertFalse(presses.hasOtherKey(25));
        presses.cancel();
        assertNull(presses.resumeWaiting(25, 1800));
    }

    @Test public void cachedShortcutKeepsDownRepeatsAndUpOwnedAfterRecovery() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(25, 1000, true, true);
        ShortcutPress.Press press = presses.resumeWaiting(25, 1800);
        assertTrue(presses.isClaimed(25, 1000));
        assertTrue(press.dispatched);
        assertTrue(presses.release(25, 1000).claimed);
    }

    @Test public void pendingRecoveryKeepsOriginalMonotonicTimingOrigin() {
        ShortcutPress presses = new ShortcutPress();
        presses.down(25, 1000, false, true, 5000);
        ShortcutPress.Press press = presses.resumeWaiting(25, 1800);
        assertEquals(1000, press.downTime);
        assertEquals(5000, press.elapsedTime);
    }
}
