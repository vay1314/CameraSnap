package io.github.vay1314.camerasnap;

import org.junit.Test;
import static org.junit.Assert.*;

public class VideoFrameStatsTest {
    @Test public void calculatesActualRateFromSampleTimesInsteadOfNominalRate() {
        VideoFrameStats stats = new VideoFrameStats();
        for (int frame = 0; frame < 301; frame++) stats.add(1_000_000 + Math.round(frame * 1_000_000.0 / 30));
        assertEquals(30.0, stats.averageFps(), 0.0001);
    }

    @Test public void handlesFractionalRatesAndNonzeroTimestampOrigin() {
        VideoFrameStats stats = new VideoFrameStats();
        for (int frame = 0; frame < 599; frame++) stats.add(8_000_000 + Math.round(frame * 1_000_000.0 / 59.8));
        assertEquals(59.8, stats.averageFps(), 0.0001);
    }

    @Test public void reorderedBFramesUsePresentationSpan() {
        VideoFrameStats stats = new VideoFrameStats();
        stats.add(1_000_000);
        stats.add(1_100_000);
        stats.add(1_033_333);
        stats.add(1_066_667);
        assertEquals(30.0, stats.averageFps(), 0.0001);
    }

    @Test public void emptySingleFrameAndZeroSpanAreUnavailable() {
        VideoFrameStats stats = new VideoFrameStats();
        stats.add(-1);
        assertTrue(Double.isNaN(stats.averageFps()));
        stats.add(100);
        assertTrue(Double.isNaN(stats.averageFps()));
        stats.add(100);
        assertTrue(Double.isNaN(stats.averageFps()));
    }

    @Test public void lostFramesReduceMeasuredAverage() {
        VideoFrameStats stats = new VideoFrameStats();
        stats.add(0);
        stats.add(50_000);
        stats.add(100_000);
        assertEquals(20.0, stats.averageFps(), 0.0001);
    }
}
