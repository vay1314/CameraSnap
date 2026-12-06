package io.github.vay1314.camerasnap;

import android.hardware.camera2.CaptureResult;

final class PhotoCaptureGate {
    static final long MAX_WAIT_MS = 1500;
    private static final long RETRY_GRACE_MS = 350;
    private static final long METERING_STABLE_MS = 150;
    enum Decision { WAIT, READY, REFOCUS, FOCUS_FALLBACK, DEADLINE }
    private long started, notBefore, focusAttempt, meteringReadySince;
    private boolean retried;
    private Integer af, ae, awb;
    private int results;

    void reset(long now, long previewReadyAt) {
        started = now;
        notBefore = Math.max(now, previewReadyAt);
        focusAttempt = now;
        meteringReadySince = -1;
        retried = false;
        af = ae = awb = null;
        results = 0;
    }

    Decision update(long now, boolean autofocus, Integer focus, Integer exposure, Integer balance) {
        af = focus;
        ae = exposure;
        awb = balance;
        results++;
        boolean metering = CaptureReadiness.ready(false, af, ae, awb);
        if (!metering) meteringReadySince = -1;
        else if (meteringReadySince < 0) meteringReadySince = now;
        if (now >= started + MAX_WAIT_MS) return Decision.DEADLINE;
        if (now < notBefore) return Decision.WAIT;
        if (CaptureReadiness.ready(autofocus, af, ae, awb)) return Decision.READY;
        boolean failedFocus = af != null && (af == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED ||
                af == CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED);
        boolean inactiveFocus = af != null && af == CaptureResult.CONTROL_AF_STATE_INACTIVE &&
                (retried || now - started >= 700);
        if (autofocus && (failedFocus || inactiveFocus) && metering && now - meteringReadySince >= METERING_STABLE_MS &&
                now - focusAttempt >= RETRY_GRACE_MS) {
            if (!retried) {
                retried = true;
                focusAttempt = now;
                return Decision.REFOCUS;
            }
            return Decision.FOCUS_FALLBACK;
        }
        return Decision.WAIT;
    }

    boolean triggerMarkerTimedOut(long now) { return now - focusAttempt >= RETRY_GRACE_MS; }

    String states() { return "af=" + af + " ae=" + ae + " awb=" + awb + " results=" + results + " retried=" + retried; }
}
