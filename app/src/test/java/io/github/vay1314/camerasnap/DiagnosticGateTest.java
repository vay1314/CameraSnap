package io.github.vay1314.camerasnap;

import org.junit.Test;
import static org.junit.Assert.*;

public class DiagnosticGateTest {
    @Test public void disabledUntilExplicitlyEnabled() {
        DiagnosticGate gate = new DiagnosticGate();
        assertFalse(gate.isEnabled());
        assertEquals(-1, gate.token());
        assertFalse(gate.accepts(-1));
        assertFalse(gate.accepts(0));
    }

    @Test public void enabledSessionAcceptsNewRecords() {
        DiagnosticGate gate = new DiagnosticGate();
        gate.setEnabled(true);
        assertTrue(gate.isEnabled());
        assertTrue(gate.accepts(gate.token()));
    }

    @Test public void disablingRejectsAlreadyQueuedRecords() {
        DiagnosticGate gate = new DiagnosticGate();
        gate.setEnabled(true);
        long token = gate.token();
        gate.setEnabled(false);
        assertFalse(gate.accepts(token));
        assertEquals(-1, gate.token());
    }

    @Test public void reenablingCannotReviveOldQueuedRecords() {
        DiagnosticGate gate = new DiagnosticGate();
        gate.setEnabled(true);
        long token = gate.token();
        gate.setEnabled(false);
        gate.setEnabled(true);
        assertFalse(gate.accepts(token));
        assertTrue(gate.accepts(gate.token()));
    }

    @Test public void repeatedConfigurationDoesNotInvalidateCurrentSession() {
        DiagnosticGate gate = new DiagnosticGate();
        gate.setEnabled(true);
        long token = gate.token();
        gate.setEnabled(true);
        assertTrue(gate.accepts(token));
    }
}
