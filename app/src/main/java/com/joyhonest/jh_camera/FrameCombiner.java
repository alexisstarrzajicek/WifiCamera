package com.joyhonest.jh_camera;

final class FrameCombiner {
    private FrameCombiner() {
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
        if (gainTenths <= 10) {
            return pixel;
        }

        int red = Math.min(255, (((pixel >>> 16) & 0xFF) * gainTenths + 5) / 10);
        int green = Math.min(255, (((pixel >>> 8) & 0xFF) * gainTenths + 5) / 10);
        int blue = Math.min(255, ((pixel & 0xFF) * gainTenths + 5) / 10);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }
}
