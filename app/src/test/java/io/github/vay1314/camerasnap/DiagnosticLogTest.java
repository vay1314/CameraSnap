package io.github.vay1314.camerasnap;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import static org.junit.Assert.*;

public class DiagnosticLogTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void policyBufferRetainsNewestAndReportsDroppedEvents() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(2);
        buffer.add("old"); buffer.add("middle"); buffer.add("latest");
        assertEquals("Older policy events discarded=1\nmiddle\nlatest", buffer.drain());
        assertEquals("", buffer.drain());
    }

    @Test public void clearingPolicyBufferRemovesDropCount() {
        DiagnosticBuffer buffer = new DiagnosticBuffer(1);
        buffer.add("old"); buffer.add("new"); buffer.clear();
        assertEquals("", buffer.drain());
    }

    @Test public void logsSurviveReopeningAndKeepChronologicalOrder() throws Exception {
        File directory = folder.newFolder();
        DiagnosticStore store = new DiagnosticStore(directory, 100);
        store.append("first");
        new DiagnosticStore(directory, 100).append("second");
        assertEquals("first\nsecond\n", store.read());
    }

    @Test public void rotationBoundsStorageAndKeepsLatestFiles() throws Exception {
        File directory = folder.newFolder();
        DiagnosticStore store = new DiagnosticStore(directory, 8);
        store.append("1111"); store.append("2222"); store.append("3333");
        assertEquals("2222\n3333\n", store.read());
        assertTrue(new File(directory, "current.txt").length() <= 8);
        assertTrue(new File(directory, "previous.txt").length() <= 8);
    }

    @Test public void oversizedEntryCannotExceedStorageLimit() throws Exception {
        File directory = folder.newFolder();
        DiagnosticStore store = new DiagnosticStore(directory, 12);
        store.append("x".repeat(1000));
        assertTrue(new File(directory, "current.txt").length() <= 12);
        assertFalse(store.read().contains("xxx"));
    }

    @Test public void clearingRemovesCurrentAndRotatedLogs() throws Exception {
        DiagnosticStore store = new DiagnosticStore(folder.newFolder(), 8);
        store.append("1111"); store.append("2222"); store.clear();
        assertEquals("", store.read());
        store.append("after");
        assertEquals("after\n", store.read());
    }
}
