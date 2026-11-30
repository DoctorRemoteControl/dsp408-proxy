package com.drremote.dsp408.proxy.analysis;

import com.drremote.dsp408.proxy.core.DspHex;
import com.drremote.dsp408.proxy.model.LoggedFrame;
import com.drremote.dsp408.proxy.model.ProxySessionLog;

import java.util.List;
import java.util.Locale;

public final class DspProxySessionAnalyzer {
    private DspProxySessionAnalyzer() {
    }

    public static DspProxySessionReport analyze(ProxySessionLog session) {
        DspProxySessionReport report = new DspProxySessionReport();
        if (session == null || session.getFrames() == null) {
            return report;
        }

        List<LoggedFrame> frames = session.getFrames();
        report.setTotalFrames(frames.size());

        int validFrames = 0;
        int commandFrames = 0;
        int readCommands = 0;
        int writeCommands = 0;
        int otherCommands = 0;

        for (LoggedFrame frame : frames) {
            if (frame == null) {
                continue;
            }
            if (!"PC_TO_DSP".equalsIgnoreCase(frame.getDirection())) {
                continue;
            }
            if (!frame.isValidFrame()) {
                continue;
            }

            validFrames++;
            String payloadHex = frame.getPayloadHex();
            if (payloadHex == null || payloadHex.isBlank()) {
                continue;
            }

            byte[] payload;
            try {
                payload = DspHex.hexToBytes(payloadHex);
            } catch (Exception e) {
                continue;
            }

            DspProxyCommand command = DspProxyCommandClassifier.classify(payload);
            if (command.commandCode() >= 0) {
                commandFrames++;
            }

            switch (command.type()) {
                case READ -> readCommands++;
                case WRITE -> writeCommands++;
                case OTHER -> otherCommands++;
            }

            if (command.type() == DspProxyCommandType.WRITE
                    && (command.commandCode() == 0x34 || command.commandCode() == 0x33)) {
                report.addWriteCandidate(buildWriteCandidate(frame, command));
            }
        }

        report.setValidFrames(validFrames);
        report.setCommandFrames(commandFrames);
        report.setReadCommands(readCommands);
        report.setWriteCommands(writeCommands);
        report.setOtherCommands(otherCommands);
        return report;
    }

    private static DspProxyWriteCandidate buildWriteCandidate(LoggedFrame frame, DspProxyCommand command) {
        byte[] data = command.data();
        int channelIndex = Byte.toUnsignedInt(data[0]);
        int rawValue;
        Double approxDb = null;
        String note = "";

        if (command.commandCode() == 0x34) {
            rawValue = word(data, 1);
            if (rawValue <= 400) {
                approxDb = DspGainMapping.deviceValueToApproxDb(rawValue);
            } else {
                note = "Channel gain outside the decoded range";
            }
        } else {
            rawValue = word(data, 2);
            if (rawValue <= 240) {
                approxDb = (rawValue - 120) / 10.0;
            }
            note = String.format(Locale.ROOT, "PEQ band=%d frequencyRaw=%d qRaw=%d typeRaw=%d bypassRaw=%d",
                    Byte.toUnsignedInt(data[1]) + 1, word(data, 4), Byte.toUnsignedInt(data[6]),
                    Byte.toUnsignedInt(data[7]), Byte.toUnsignedInt(data[8]));
        }

        return new DspProxyWriteCandidate(
                frame.getIndex(),
                frame.getTimestampUtc(),
                frame.getDirection(),
                command.commandCode(),
                command.commandName(),
                channelIndex,
                rawValue,
                approxDb,
                frame.getPayloadPrettyHex(),
                note
        );
    }

    private static int word(byte[] data, int offset) {
        return Byte.toUnsignedInt(data[offset]) | (Byte.toUnsignedInt(data[offset + 1]) << 8);
    }
}
