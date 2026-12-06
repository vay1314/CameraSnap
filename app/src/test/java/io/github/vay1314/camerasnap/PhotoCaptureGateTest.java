package io.github.vay1314.camerasnap;

import org.junit.Test;
import static org.junit.Assert.*;
import static io.github.vay1314.camerasnap.PhotoCaptureGate.Decision.*;

public class PhotoCaptureGateTest {
    @Test public void firstPhotoWaitsForPreviewWarmupEvenIfMetadataIsReady() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(0, 200);
        assertEquals(WAIT, gate.update(100, true, 2, 2, 2));
        assertEquals(READY, gate.update(200, true, 2, 2, 2));
    }

    @Test public void subsequentPhotosDoNotPayAnotherPreviewWarmup() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(1000, 200);
        assertEquals(READY, gate.update(1001, true, 2, 2, 2));
    }

    @Test public void failedLockedFocusRetriesOnceBeforeBestEffortCapture() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(0, 200);
        assertEquals(WAIT, gate.update(0, true, 5, 2, 2));
        assertEquals(REFOCUS, gate.update(350, true, 5, 2, 2));
        assertEquals(WAIT, gate.update(500, true, 5, 2, 2));
        assertEquals(FOCUS_FALLBACK, gate.update(700, true, 5, 2, 2));
        assertEquals(FOCUS_FALLBACK, gate.update(800, true, 5, 2, 2));
    }

    @Test public void recoveredFocusCapturesImmediatelyAfterRetry() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(0, 200);
        gate.update(0, true, 6, 2, 2);
        assertEquals(REFOCUS, gate.update(350, true, 6, 2, 2));
        assertEquals(READY, gate.update(400, true, 4, 2, 2));
    }

    @Test public void focusFailureDoesNotSkipExposureAndWhiteBalanceSettling() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(0, 200);
        assertEquals(WAIT, gate.update(350, true, 5, 1, 1));
        assertEquals(WAIT, gate.update(700, true, 5, 2, 2));
        assertEquals(REFOCUS, gate.update(850, true, 5, 2, 2));
        assertEquals(WAIT, gate.update(1200, true, 5, 1, 2));
        assertEquals(DEADLINE, gate.update(1500, true, 5, 1, 2));
    }

    @Test public void activeFocusAndUnsettledExposureHaveABoundedWait() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(1000, 1200);
        assertEquals(WAIT, gate.update(2000, true, 3, 1, 1));
        assertEquals(WAIT, gate.update(2499, true, 3, 1, 1));
        assertEquals(DEADLINE, gate.update(2500, true, 3, 1, 1));
    }

    @Test public void missingOptionalMetadataAndFixedFocusStillWork() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(0, 200);
        assertEquals(READY, gate.update(200, true, null, null, null));
        gate.reset(1000, 200);
        assertEquals(READY, gate.update(1000, false, 0, 2, 2));
    }

    @Test public void inactiveAutofocusGetsOneExplicitRecoveryAttempt() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(0, 200);
        assertEquals(WAIT, gate.update(0, true, 0, 2, 2));
        assertEquals(WAIT, gate.update(500, true, 0, 2, 2));
        assertEquals(REFOCUS, gate.update(700, true, 0, 2, 2));
        assertEquals(FOCUS_FALLBACK, gate.update(1050, true, 0, 2, 2));
    }

    @Test public void resetDoesNotReuseMeteringOrRetryStateFromPreviousPhoto() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(0, 200);
        gate.update(0, true, 5, 2, 2);
        gate.update(350, true, 5, 2, 2);
        gate.reset(2000, 200);
        assertEquals(WAIT, gate.update(2350, true, 5, 2, 2));
        assertEquals(REFOCUS, gate.update(2500, true, 5, 2, 2));
    }

    @Test public void missingTriggerStartCallbackHasABoundedGracePeriod() {
        PhotoCaptureGate gate = new PhotoCaptureGate();
        gate.reset(1000, 1200);
        assertFalse(gate.triggerMarkerTimedOut(1349));
        assertTrue(gate.triggerMarkerTimedOut(1350));
        gate.update(1000, true, 5, 2, 2);
        assertEquals(REFOCUS, gate.update(1400, true, 5, 2, 2));
        assertFalse(gate.triggerMarkerTimedOut(1600));
        assertTrue(gate.triggerMarkerTimedOut(1750));
    }
}
