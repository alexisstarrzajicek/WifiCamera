package com.joyhonest.jh_camera;

import java.util.Locale;

final class FrameCombiner {
    static final long MAX_EXPOSURE_DURATION_MS = 5 * 60 * 1000L;
    static final long[] EXPOSURE_DURATION_STEPS_MS = new long[]{
            0L,
            200L,
            500L,
            1_000L,
            2_000L,
            5_000L,
            10_000L,
            15_000L,
            30_000L,
            60_000L,
            120_000L,
            180_000L,
            240_000L,
            MAX_EXPOSURE_DURATION_MS
    };

    private FrameCombiner() {
    }

    static int clampDurationStepIndex(int index) {
        return Math.max(0, Math.min(EXPOSURE_DURATION_STEPS_MS.length - 1, index));
    }

    static long durationForStepIndex(int index) {
        return EXPOSURE_DURATION_STEPS_MS[clampDurationStepIndex(index)];
    }

    static long effectiveCaptureDurationMs(long subExposureMs, long photoAverageMs) {
        return Math.max(0L, Math.max(subExposureMs, photoAverageMs));
    }

    static String formatDurationShort(long durationMs) {
        if (durationMs <= 0L) {
            return "Off";
        }
        if (durationMs < 1_000L) {
            return String.format(Locale.US, "%.1fs", durationMs / 1000.0);
        }

        long totalSeconds = (durationMs + 500L) / 1_000L;
        if (totalSeconds < 60L) {
            return totalSeconds + "s";
        }

        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        if (seconds == 0L) {
            return minutes + "m";
        }
        return minutes + "m " + seconds + "s";
    }

    static String formatClock(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs) / 1_000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    static String formatClockProgress(long elapsedMs, long targetMs) {
        long safeTarget = Math.max(0L, targetMs);
        long clampedElapsed = Math.max(0L, Math.min(elapsedMs, safeTarget));
        return formatClock(clampedElapsed) + " / " + formatClock(safeTarget);
    }

    static int addWithSaturation(int accumulated, int sample) {
        int red = Math.min(255, ((accumulated >>> 16) & 0xFF) + ((sample >>> 16) & 0xFF));
        int green = Math.min(255, ((accumulated >>> 8) & 0xFF) + ((sample >>> 8) & 0xFF));
        int blue = Math.min(255, (accumulated & 0xFF) + (sample & 0xFF));
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    static int average(int previousMean, int sample, int previousSamples) {
        if (previousSamples == 0) {
            return 0xFF000000 | (sample & 0x00FFFFFF);
        }

        int totalSamples = previousSamples + 1;
        int red = ((((previousMean >>> 16) & 0xFF) * previousSamples)
                + ((sample >>> 16) & 0xFF) + totalSamples / 2) / totalSamples;
        int green = ((((previousMean >>> 8) & 0xFF) * previousSamples)
                + ((sample >>> 8) & 0xFF) + totalSamples / 2) / totalSamples;
        int blue = (((previousMean & 0xFF) * previousSamples)
                + (sample & 0xFF) + totalSamples / 2) / totalSamples;
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    static int applyDigitalGain(int pixel, int gainTenths) {
        int opaquePixel = 0xFF000000 | (pixel & 0x00FFFFFF);
        if (gainTenths <= 10) {
            return opaquePixel;
        }

        int red = Math.min(255, (((opaquePixel >>> 16) & 0xFF) * gainTenths + 5) / 10);
        int green = Math.min(255, (((opaquePixel >>> 8) & 0xFF) * gainTenths + 5) / 10);
        int blue = Math.min(255, ((opaquePixel & 0xFF) * gainTenths + 5) / 10);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    static void applyDigitalGainToBuffer(int[] sourcePixels, int gainTenths, int[] outPixels) {
        for (int i = 0; i < outPixels.length; i++) {
            outPixels[i] = applyDigitalGain(sourcePixels[i], gainTenths);
        }
    }

    static void accumulateRgbSums(
            int[] sourcePixels,
            int targetOffset,
            int length,
            int[] redSums,
            int[] greenSums,
            int[] blueSums) {
        for (int i = 0; i < length; i++) {
            int pixel = sourcePixels[i];
            int targetIndex = targetOffset + i;
            redSums[targetIndex] += (pixel >>> 16) & 0xFF;
            greenSums[targetIndex] += (pixel >>> 8) & 0xFF;
            blueSums[targetIndex] += pixel & 0xFF;
        }
    }

    static void resolveAveragedPixels(
            int[] redSums,
            int[] greenSums,
            int[] blueSums,
            int sampleCount,
            int gainTenths,
            int[] outPixels) {
        if (sampleCount <= 0) {
            return;
        }

        int half = sampleCount / 2;
        for (int i = 0; i < outPixels.length; i++) {
            int red = Math.min(255, (redSums[i] + half) / sampleCount);
            int green = Math.min(255, (greenSums[i] + half) / sampleCount);
            int blue = Math.min(255, (blueSums[i] + half) / sampleCount);
            int averagedPixel = 0xFF000000 | (red << 16) | (green << 8) | blue;
            outPixels[i] = applyDigitalGain(averagedPixel, gainTenths);
        }
    }
}
