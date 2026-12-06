package io.github.vay1314.camerasnap;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;
import java.io.IOException;

final class VideoFrameStats {
    private long count, first = Long.MAX_VALUE, last = Long.MIN_VALUE;

    void add(long presentationTimeUs) {
        if (presentationTimeUs < 0) return;
        count++;
        first = Math.min(first, presentationTimeUs);
        last = Math.max(last, presentationTimeUs);
    }

    double averageFps() {
        if (count < 2 || last <= first) return Double.NaN;
        return (count - 1) * 1_000_000.0 / (last - first);
    }

    static double measure(Context context, Uri uri) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(context, uri, null);
            int video = -1;
            for (int track = 0; track < extractor.getTrackCount(); track++) {
                String mime = extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) { video = track; break; }
            }
            if (video < 0) return Double.NaN;
            extractor.selectTrack(video);
            VideoFrameStats stats = new VideoFrameStats();
            long deadline = SystemClock.elapsedRealtime() + 5000;
            while (extractor.getSampleTime() >= 0) {
                if (SystemClock.elapsedRealtime() > deadline) throw new IOException("Video frame measurement timed out");
                if ((extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) == 0)
                    stats.add(extractor.getSampleTime());
                if (!extractor.advance()) break;
            }
            return stats.averageFps();
        } finally { extractor.release(); }
    }
}
