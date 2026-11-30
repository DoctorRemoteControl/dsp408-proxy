package com.drremote.dsp408.proxy.analysis;

import java.util.Arrays;

import static com.drremote.dsp408.proxy.analysis.DspProxyCommandType.OTHER;
import static com.drremote.dsp408.proxy.analysis.DspProxyCommandType.READ;
import static com.drremote.dsp408.proxy.analysis.DspProxyCommandType.WRITE;

public final class DspProxyCommandClassifier {
    private DspProxyCommandClassifier() {
    }

    // Lengths count the opcode and data, as in the request's length byte.
    // Category describes a request seen on the wire, irrespective of its eventual ACK.
    private enum Request {
        INIT(0x10, OTHER, "Handshake-Init", 1),
        CONFIRM(0x12, OTHER, "KeepAlive", 1),
        IDENTIFY(0x13, OTHER, "Handshake-Ack", 1),
        ACTIVE_PRESET(0x14, READ, "Read-Active-Preset", 1),
        DELAY_UNIT(0x15, WRITE, "Set-Delay-Unit", 2),
        RECALL(0x20, WRITE, "Recall-Preset", 2),
        STORE(0x21, WRITE, "Store-Preset", 2),
        DIRECTORY(0x22, READ, "Read-Preset-Availability", 1),
        PRESET_NAME(0x26, WRITE, "Set-Preset-Name", 15),
        BLOCK(0x27, READ, "Read-Parameterblock", 2),
        SLOT_NAME(0x29, READ, "Read-Presetname", 2),
        COPY(0x2A, WRITE, "Copy-Channel", 3),
        SYSTEM(0x2C, READ, "SystemInfo", 1),
        LOGIN(0x2D, WRITE, "Login-PIN", 6),
        COMPRESSOR(0x30, WRITE, "Set-Compressor", 12, 16),
        LOW_PASS(0x31, WRITE, "Set-Low-Pass", 5, 6),
        HIGH_PASS(0x32, WRITE, "Set-High-Pass", 5, 6),
        PEQ(0x33, WRITE, "Write-Parameter", 10),
        GAIN(0x34, WRITE, "Set-Gain", 4),
        MUTE(0x35, WRITE, "Set-Mute", 3),
        PHASE(0x36, WRITE, "Set-Polarity", 3),
        DELAY(0x38, WRITE, "Set-Delay", 4),
        TONE(0x39, WRITE, "Set-Test-Tone", 3),
        ROUTE(0x3A, WRITE, "Set-Routing", 3),
        LINK(0x3B, WRITE, "Set-Link-Row", 3),
        PEQ_BYPASS(0x3C, WRITE, "Set-PEQ-Bypass", 3),
        NAME(0x3D, WRITE, "Set-Channel-Name", 10),
        GATE(0x3E, WRITE, "Set-Gate", 10),
        LIMITER(0x3F, WRITE, "Set-Limiter", 10, 12),
        METERS(0x40, READ, "Read-Meters", 1),
        MATRIX_GAIN(0x41, WRITE, "Set-Matrix-Gain", 5),
        GEQ(0x48, WRITE, "Set-GEQ", 5),
        GEQ_BYPASS(0x49, WRITE, "Set-GEQ-Bypass", 3),
        FIR_FILTER(0x4B, WRITE, "Set-FIR-Filter", 10),
        FIR_MODE(0x4C, WRITE, "Set-FIR-Mode", 3),
        FIR_COEFFICIENTS(0x4E, WRITE, "Set-FIR-Coefficients"),
        FIR_INPUT(0x4F, WRITE, "Set-FIR-Input-State", 3),
        FIR_WINDOW(0x56, READ, "Read-FIR-Window", 4),
        FIR_NAME(0x5B, WRITE, "Set-FIR-Name", 10);

        private final int code;
        private final DspProxyCommandType type;
        private final String label;
        private final int[] lengths;

        Request(int code, DspProxyCommandType type, String label, int... lengths) {
            this.code = code;
            this.type = type;
            this.label = label;
            this.lengths = lengths;
        }

        boolean matchesShape(int length, byte[] data) {
            if (this == FIR_COEFFICIENTS) {
                if (data.length < 4) return false;
                int taps = Byte.toUnsignedInt(data[2]) | Byte.toUnsignedInt(data[3]) << 8;
                int remaining = taps - 12 * Byte.toUnsignedInt(data[1]);
                return taps <= 1024 && remaining > 0 && data.length - 4 == 4 * Math.min(12, remaining);
            }
            for (int allowed : lengths) {
                if (length == allowed) return true;
            }
            return false;
        }
    }

    public static DspProxyCommand classify(byte[] payload) {
        if (payload == null || payload.length < 4) {
            return new DspProxyCommand(-1, "Unknown", OTHER,
                    payload == null ? 0 : payload.length, new byte[0], "Short payload");
        }
        // The editor addresses individual DSPs from 1 to 254.
        int target = Byte.toUnsignedInt(payload[1]);
        if (payload[0] != 0x00 || target == 0 || target == 255) {
            return new DspProxyCommand(-1, "Unknown", OTHER, payload.length,
                    Arrays.copyOf(payload, payload.length), "Unknown request header");
        }

        int length = Byte.toUnsignedInt(payload[2]);
        int code = Byte.toUnsignedInt(payload[3]);
        byte[] data = Arrays.copyOfRange(payload, 4, payload.length);
        if (payload.length == length + 3) {
            for (Request request : Request.values()) {
                if (request.code == code && request.matchesShape(length, data)) {
                    return new DspProxyCommand(code, request.label, request.type, length, data, "");
                }
            }
        }
        return new DspProxyCommand(code, "Cmd-0x%02X".formatted(code), OTHER, length, data, "Unrecognized request shape");
    }
}
