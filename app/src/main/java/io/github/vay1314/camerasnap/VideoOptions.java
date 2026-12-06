package io.github.vay1314.camerasnap;

import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.camera2.CameraCharacteristics;
import android.util.Range;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.util.Size;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntPredicate;

final class VideoOptions {
    static final int DEFAULT_FPS = 30;

    static final class FrameRate {
        final int minimum, maximum;
        FrameRate(int minimum, int maximum) { this.minimum = minimum; this.maximum = maximum; }
    }

    static List<FrameRate> filterRates(int[][] ranges, long minimumDuration, IntPredicate encoderSupports) {
        Map<Integer, FrameRate> result = new TreeMap<>();
        for (int[] range : ranges) {
            if (range.length != 2 || range[0] <= 0 || range[0] > range[1]) continue;
            int fps = range[1];
            if (fps < 24 || fps > 60 || (minimumDuration > 0 && minimumDuration > 1_000_000_000L / fps + 1)) continue;
            if (!encoderSupports.test(fps)) continue;
            FrameRate old = result.get(fps);
            if (old == null || range[0] > old.minimum) result.put(fps, new FrameRate(range[0], fps));
        }
        return new ArrayList<>(result.values());
    }

    static List<FrameRate> frameRates(CameraCharacteristics camera, PhotoOptions.Resolution size) {
        StreamConfigurationMap map = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Range<Integer>[] ranges = camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (map == null || ranges == null) return new ArrayList<>();
        int[][] values = new int[ranges.length][2];
        for (int i = 0; i < ranges.length; i++) {
            values[i][0] = ranges[i].getLower();
            values[i][1] = ranges[i].getUpper();
        }
        long duration = map.getOutputMinFrameDuration(MediaRecorder.class, new Size(size.width, size.height));
        MediaCodecList codecs = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
        return filterRates(values, duration, fps -> encoderBitrate(codecs, size, fps) > 0);
    }

    static FrameRate chooseRate(List<FrameRate> rates, int selected) {
        for (FrameRate rate : rates) if (rate.maximum == selected) return rate;
        for (FrameRate rate : rates) if (rate.maximum == DEFAULT_FPS) return rate;
        return rates.stream().min(Comparator.comparingInt(rate -> rate.maximum))
                .orElseThrow(() -> AppText.failure(R.string.no_compatible_video));
    }

    static List<PhotoOptions.Resolution> supported(CameraCharacteristics camera) {
        StreamConfigurationMap map = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Map<String, PhotoOptions.Resolution> result = new LinkedHashMap<>();
        if (map == null) return new ArrayList<>();
        Size[] sizes = map.getOutputSizes(MediaRecorder.class);
        if (sizes == null) return new ArrayList<>();
        for (Size size : sizes) {
            int width = size.getWidth(), height = size.getHeight();
            if (!allowed(width, height)) continue;
            PhotoOptions.Resolution resolution = new PhotoOptions.Resolution(width, height);
            if (!frameRates(camera, resolution).isEmpty()) {
                String tier = Math.max(width, height) + "x" + Math.min(width, height);
                PhotoOptions.Resolution existing = result.get(tier);
                if (existing == null || width > height) result.put(tier, resolution);
            }
        }
        List<PhotoOptions.Resolution> sorted = new ArrayList<>(result.values());
        sorted.sort(Comparator.comparingLong(PhotoOptions.Resolution::pixels).reversed().thenComparing(PhotoOptions.Resolution::key));
        return sorted;
    }

    private static int encoderBitrate(MediaCodecList codecs, PhotoOptions.Resolution size, int fps) {
        for (MediaCodecInfo codec : codecs.getCodecInfos()) {
            if (!codec.isEncoder()) continue;
            try {
                MediaCodecInfo.CodecCapabilities capabilities = codec.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC);
                boolean surface = false;
                for (int color : capabilities.colorFormats)
                    if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface) surface = true;
                MediaCodecInfo.VideoCapabilities video = capabilities.getVideoCapabilities();
                if (surface && video != null && video.areSizeAndRateSupported(size.width, size.height, fps))
                    return video.getBitrateRange().clamp(bitrate(size, fps));
            } catch (IllegalArgumentException ignored) { }
        }
        return 0;
    }

    static int recordingBitrate(PhotoOptions.Resolution size, int fps) {
        int value = encoderBitrate(new MediaCodecList(MediaCodecList.REGULAR_CODECS), size, fps);
        if (value <= 0) throw AppText.failure(R.string.no_compatible_video);
        return value;
    }

    static boolean allowed(int width, int height) {
        int larger = Math.max(width, height), smaller = Math.min(width, height);
        return (larger == 3840 && smaller == 2160) || (larger == 2560 && smaller == 1440) ||
                (larger == 1920 && smaller == 1080);
    }

    static String label(PhotoOptions.Resolution size) {
        if (!allowed(size.width, size.height)) throw new IllegalArgumentException("Unsupported video resolution");
        int width = Math.max(size.width, size.height), height = Math.min(size.width, size.height);
        String name = width == 3840 ? "4K" : width == 2560 ? "2.5K" : "1080P";
        return name + " · " + width + "×" + height;
    }

    static int bitrate(PhotoOptions.Resolution size) { return bitrate(size, DEFAULT_FPS); }

    static int bitrate(PhotoOptions.Resolution size, int fps) {
        return (int) Math.max(2_000_000, Math.min(100_000_000, size.pixels() * 10_000_000L * fps / (1920L * 1080 * DEFAULT_FPS)));
    }

    static long requestedPixels(String selected) {
        if (selected == null) return 0;
        String[] parts = selected.split("x", -1);
        if (parts.length != 2) return 0;
        try {
            int width = Integer.parseInt(parts[0]), height = Integer.parseInt(parts[1]);
            return allowed(width, height) ? (long) width * height : 0;
        } catch (NumberFormatException ignored) { return 0; }
    }

    static PhotoOptions.Resolution nextLower(List<PhotoOptions.Resolution> sizes, PhotoOptions.Resolution current) {
        return sizes.stream().filter(size -> allowed(size.width, size.height) && size.pixels() < current.pixels())
                .max(Comparator.comparingLong(PhotoOptions.Resolution::pixels)).orElse(null);
    }

    static PhotoOptions.Resolution choose(List<PhotoOptions.Resolution> sizes, String selected) {
        List<PhotoOptions.Resolution> choices = new ArrayList<>();
        for (PhotoOptions.Resolution size : sizes) {
            if (!allowed(size.width, size.height)) continue;
            if (size.key().equals(selected)) return size;
            choices.add(size);
        }
        long requested = requestedPixels(selected);
        if (requested > 0) return choices.stream().filter(size -> size.pixels() <= requested)
                .max(Comparator.comparingLong(PhotoOptions.Resolution::pixels))
                .orElseThrow(() -> AppText.failure(R.string.no_compatible_video));
        return choices.stream().min(Comparator.comparingLong(PhotoOptions.Resolution::pixels))
                .orElseThrow(() -> AppText.failure(R.string.no_compatible_video));
    }
}
