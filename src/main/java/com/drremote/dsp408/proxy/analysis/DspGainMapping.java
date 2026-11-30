package com.drremote.dsp408.proxy.analysis;

public final class DspGainMapping {
    private DspGainMapping() {
    }

    public static double deviceValueToApproxDb(int value) {
        if (value < 0 || value > 400) {
            throw new IllegalArgumentException("Device-Value ausserhalb des erwarteten Bereichs: " + value);
        }
        if (value <= 80) {
            return (value - 120) / 2.0;
        }
        return (value - 280) / 10.0;
    }
}
