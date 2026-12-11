package com.joyhonest.jh_camera;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class FrameCombinerTest {
    @Test
    public void accumulationAddsFrameValuesAndSaturatesAtWhite() {
        int first = 0xFF123040;
        int second = 0xFF20803F;

        assertEquals(0xFF32B07F, FrameCombiner.addWithSaturation(first, second));
        assertEquals(0xFFFFFFFF, FrameCombiner.addWithSaturation(0xFFB08040, 0xFF80A0C0));
    }

    @Test
    public void averageCombinesSamplesAcrossMultipleFrames() {
        int mean = FrameCombiner.average(0, 0xFF000000, 0);
        mean = FrameCombiner.average(mean, 0xFF646464, 1);
        mean = FrameCombiner.average(mean, 0xFFC8C8C8, 2);

        assertEquals(0xFF646464, mean);
    }

    @Test
    public void digitalGainMultipliesChannelsAndClampsTo255() {
        assertEquals(0xFF3232FF,
                FrameCombiner.applyDigitalGain(0xFF1919A0, 20));
        assertEquals(0xFFFFFFFF,
                FrameCombiner.applyDigitalGain(0xFFFF8040, 40));
    }

    @Test
    public void durationStepsReachFiveMinutesAndFormatCleanly() {
        int lastStep = FrameCombiner.EXPOSURE_DURATION_STEPS_MS.length - 1;
        assertEquals(0L, FrameCombiner.durationForStepIndex(-1));
        assertEquals(300_000L, FrameCombiner.durationForStepIndex(lastStep));
        assertEquals(300_000L, FrameCombiner.durationForStepIndex(lastStep + 5));
        assertEquals(300_000L, FrameCombiner.effectiveCaptureDurationMs(1_000L, 300_000L));
        assertEquals(60_000L, FrameCombiner.effectiveCaptureDurationMs(60_000L, 0L));

        assertEquals("Off", FrameCombiner.formatDurationShort(0L));
        assertEquals("0.2s", FrameCombiner.formatDurationShort(200L));
        assertEquals("30s", FrameCombiner.formatDurationShort(30_000L));
        assertEquals("5m", FrameCombiner.formatDurationShort(300_000L));
        assertEquals("1m 24s", FrameCombiner.formatDurationShort(84_200L));
        assertEquals("0:14 / 5:00", FrameCombiner.formatClockProgress(14_900L, 300_000L));
    }

    @Test
    public void rgbSumAveragingHandlesFiveMinuteFrameCountsWithoutQuantizationDrift() {
        int[] redSums = new int[2];
        int[] greenSums = new int[2];
        int[] blueSums = new int[2];
        int[] subExposureA = new int[]{
                FrameCombiner.addWithSaturation(0xFF201005, 0xFF441005),
                0xFF646464
        };
        int[] subExposureB = new int[]{
                FrameCombiner.addWithSaturation(0xFF221405, 0xFF421007),
                0xFF686868
        };

        // 4,500 pairs = 9,000 stacked sub-exposures (30 fps for 5 minutes)
        for (int i = 0; i < 4_500; i++) {
            FrameCombiner.accumulateRgbSums(subExposureA, 0, 2, redSums, greenSums, blueSums);
            FrameCombiner.accumulateRgbSums(subExposureB, 0, 2, redSums, greenSums, blueSums);
        }

        int[] out = new int[2];
        FrameCombiner.resolveAveragedPixels(redSums, greenSums, blueSums, 9_000, 15, out);

        // Pixel 0: subA = (0x64, 0x20, 0x0A), subB = (0x64, 0x24, 0x0C) -> avg = (100, 34, 11)
        // With 1.5x digital gain: (150, 51, 17) = 0xFF963311
        assertEquals(0xFF963311, out[0]);
        // Pixel 1: avg of 100 and 104 across 9,000 samples = 102 -> 1.5x gain = 153 = 0x99
        assertEquals(0xFF999999, out[1]);
    }
}
