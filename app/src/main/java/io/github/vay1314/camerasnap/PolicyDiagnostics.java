package io.github.vay1314.camerasnap;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import java.time.Instant;

final class PolicyDiagnostics {
    static final String ACTION = SnapConfig.PACKAGE + ".DIAGNOSTICS";
    static final String PERMISSION = SnapConfig.PACKAGE + ".permission.DIAGNOSTICS";
    private final DiagnosticGate gate = new DiagnosticGate();
    private final DiagnosticBuffer buffer = new DiagnosticBuffer(256);

    synchronized void setEnabled(boolean enabled) {
        boolean changed = gate.isEnabled() != enabled;
        gate.setEnabled(enabled);
        if (!enabled) buffer.clear();
        else if (changed) record("policy_logging_enabled " + AppLog.build());
    }

    boolean isEnabled() { return gate.isEnabled(); }

    synchronized void record(String message) {
        if (!gate.isEnabled()) return;
        String line = Instant.now() + " elapsed=" + SystemClock.elapsedRealtime() + " " + message;
        buffer.add(line.length() > 768 ? line.substring(0, 768) : line);
    }

    void clear() { buffer.clear(); }

    synchronized Bundle take() {
        if (!gate.isEnabled()) return Bundle.EMPTY;
        Bundle result = new Bundle();
        result.putString("policy_log", buffer.drain());
        result.putString("policy_build", AppLog.build());
        result.putLong("policy_epoch", gate.token());
        return result;
    }

    synchronized void restore(Bundle batch) {
        if (!gate.accepts(batch.getLong("policy_epoch", -1))) return;
        String text = batch.getString("policy_log", "");
        if (!text.isEmpty()) for (String line : text.split("\n")) buffer.add(line);
    }

    boolean flush(Context context) {
        if (!isEnabled()) return false;
        Bundle batch = take();
        try {
            Bundle result = context.getContentResolver().call(SnapConfig.URI, "diagnostics", null, batch);
            if (result == null) throw new IllegalStateException("No diagnostic acknowledgment");
            return true;
        } catch (RuntimeException e) {
            restore(batch);
            Log.w(HookEntry.TAG, "Cannot export policy diagnostics", e);
            return false;
        }
    }
}
