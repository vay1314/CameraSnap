package io.github.vay1314.camerasnap;

import android.os.SystemClock;
import android.util.Log;

final class CaptureTrace {
    static final String START_ELAPSED = "capture_start_elapsed";
    private final long session, started;
    private final String scope;
    private long previous;

    CaptureTrace(long session, long started) { this(session, started, "app"); }

    CaptureTrace(long session, long started, String scope) {
        this.scope = scope;
        long now = SystemClock.elapsedRealtime();
        this.session = session;
        this.started = started > 0 && started <= now ? started : now;
        previous = this.started;
    }

    synchronized void mark(String stage, String details) {
        long now = SystemClock.elapsedRealtime();
        Log.i(HookEntry.TAG, "CaptureTiming session=" + session + " scope=" + scope + " stage=" + stage +
                " totalMs=" + (now - started) + " stageMs=" + (now - previous) + " " + details);
        previous = now;
    }
}
