package io.github.vay1314.camerasnap;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class VideoOptionsTest {
    private static PhotoOptions.Resolution size(int w, int h) { return new PhotoOptions.Resolution(w, h); }

    @Test public void autoPreserves1080pAndManualAllows4k() {
        PhotoOptions.Resolution hd = size(1920, 1080), uhd = size(3840, 2160);
        assertSame(hd, VideoOptions.choose(Arrays.asList(uhd, hd, size(1280, 720)), ""));
        assertSame(uhd, VideoOptions.choose(Arrays.asList(uhd, hd), "3840x2160"));
    }

    @Test public void unavailableChoiceFallsBackToActualCameraSizes() {
        PhotoOptions.Resolution hd = size(1920, 1080);
        assertSame(hd, VideoOptions.choose(Collections.singletonList(hd), "3840x2160"));
    }

    @Test public void autoUsesSmallestIfCameraHasOnlyLargeOutputs() {
        PhotoOptions.Resolution qhd = size(2560, 1440);
        assertSame(qhd, VideoOptions.choose(Arrays.asList(size(3840, 2160), qhd), ""));
    }

    @Test public void portraitAutoPreservesOriginalDimensions() {
        PhotoOptions.Resolution portrait = size(1080, 1920);
        assertSame(portrait, VideoOptions.choose(Arrays.asList(size(2160, 3840), portrait), ""));
    }

    @Test public void resolutionNamesIncludeExactPixels() {
        assertEquals("4K · 3840×2160", VideoOptions.label(size(3840, 2160)));
        assertEquals("2.5K · 2560×1440", VideoOptions.label(size(2560, 1440)));
        assertEquals("1080P · 1920×1080", VideoOptions.label(size(1920, 1080)));
    }

    @Test public void bitrateScalesWithSizeAndStaysBounded() {
        assertEquals(10_000_000, VideoOptions.bitrate(size(1920, 1080)));
        assertEquals(40_000_000, VideoOptions.bitrate(size(3840, 2160)));
        assertEquals(100_000_000, VideoOptions.bitrate(size(7680, 4320)));
        assertEquals(2_000_000, VideoOptions.bitrate(size(320, 240)));
    }
    @Test public void allowsOnlyThreeStandardTiersIncludingPortrait() {
        assertTrue(VideoOptions.allowed(3840, 2160));
        assertTrue(VideoOptions.allowed(2560, 1440));
        assertTrue(VideoOptions.allowed(1920, 1080));
        assertTrue(VideoOptions.allowed(1080, 1920));
        assertFalse(VideoOptions.allowed(4096, 2160));
        assertFalse(VideoOptions.allowed(2048, 1080));
        assertFalse(VideoOptions.allowed(1920, 1440));
        assertFalse(VideoOptions.allowed(1280, 720));
        assertFalse(VideoOptions.allowed(720, 480));
        assertFalse(VideoOptions.allowed(7680, 4320));
    }

    @Test public void storedLowResolutionCannotBypassMinimum() {
        PhotoOptions.Resolution hd = size(1920, 1080);
        assertSame(hd, VideoOptions.choose(Arrays.asList(size(720, 480), size(1280, 720), hd), "1280x720"));
        assertSame(hd, VideoOptions.choose(Arrays.asList(size(720, 480), hd), ""));
    }

    @Test(expected = AppText.Failure.class) public void noLowResolutionFallbackWhenStandardTiersUnavailable() {
        VideoOptions.choose(Arrays.asList(size(1280, 720), size(720, 480)), "");
    }

    @Test public void frameRatesIntersectCameraStreamAndEncoderLimits() {
        int[][] ranges = {{15, 30}, {30, 30}, {30, 60}, {60, 60}, {120, 120}};
        java.util.List<VideoOptions.FrameRate> rates = VideoOptions.filterRates(ranges, 33_333_333, fps -> true);
        assertEquals(1, rates.size());
        assertEquals(30, rates.get(0).minimum);
        assertEquals(30, rates.get(0).maximum);
        rates = VideoOptions.filterRates(ranges, 16_666_667, fps -> fps == 30);
        assertEquals(1, rates.size());
        assertEquals(30, rates.get(0).maximum);
    }

    @Test public void prefersFixedRangesAndDefaultThirty() {
        java.util.List<VideoOptions.FrameRate> rates = VideoOptions.filterRates(
                new int[][] {{15, 30}, {30, 30}, {30, 60}, {60, 60}, {24, 24}}, 0, fps -> true);
        assertEquals(3, rates.size());
        assertEquals(60, VideoOptions.chooseRate(rates, 60).minimum);
        assertEquals(30, VideoOptions.chooseRate(rates, 50).maximum);
        assertEquals(24, VideoOptions.chooseRate(VideoOptions.filterRates(
                new int[][] {{24, 24}, {60, 60}}, 0, fps -> true), 30).maximum);
    }

    @Test public void variableRangeRetainsActualExposureBounds() {
        VideoOptions.FrameRate rate = VideoOptions.chooseRate(VideoOptions.filterRates(
                new int[][] {{15, 30}}, 0, fps -> true), 30);
        assertEquals(15, rate.minimum);
        assertEquals(30, rate.maximum);
    }

    @Test public void invalidAndHighSpeedRangesAreNotOfferedInRegularRecording() {
        assertTrue(VideoOptions.filterRates(new int[][] {{0, 30}, {60, 30}, {120, 120}, {15, 15}},
                0, fps -> true).isEmpty());
        assertTrue(VideoOptions.filterRates(new int[][] {{30, 30}}, 0, fps -> false).isEmpty());
    }

    @Test public void higherFrameRateUsesProportionallyHigherBitrate() {
        assertEquals(20_000_000, VideoOptions.bitrate(size(1920, 1080), 60));
        assertEquals(80_000_000, VideoOptions.bitrate(size(3840, 2160), 60));
    }

    @Test public void missing4kFallsBackToNearestLowerTier() {
        PhotoOptions.Resolution qhd = size(2560, 1440), hd = size(1920, 1080);
        assertSame(qhd, VideoOptions.choose(Arrays.asList(hd, qhd), "3840x2160"));
        assertSame(hd, VideoOptions.choose(Collections.singletonList(hd), "2560x1440"));
        assertSame(qhd, VideoOptions.choose(Arrays.asList(hd, qhd), "2160x3840"));
    }

    @Test public void retryOrderIsStrictlyDescendingAndTerminatesAt1080p() {
        PhotoOptions.Resolution uhd = size(3840, 2160), qhd = size(2560, 1440), hd = size(1920, 1080);
        java.util.List<PhotoOptions.Resolution> available = Arrays.asList(hd, uhd, qhd, size(1280, 720));
        assertSame(qhd, VideoOptions.nextLower(available, uhd));
        assertSame(hd, VideoOptions.nextLower(available, qhd));
        assertNull(VideoOptions.nextLower(available, hd));
        assertSame(hd, VideoOptions.nextLower(Arrays.asList(hd, uhd), uhd));
    }

    @Test(expected = AppText.Failure.class) public void unavailable1080pDoesNotSilentlyUpgradeTo4k() {
        VideoOptions.choose(Collections.singletonList(size(3840, 2160)), "1920x1080");
    }
}
