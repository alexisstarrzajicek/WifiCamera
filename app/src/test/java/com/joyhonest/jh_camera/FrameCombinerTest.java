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
}
