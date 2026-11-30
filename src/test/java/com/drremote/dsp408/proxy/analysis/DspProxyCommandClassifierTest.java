package com.drremote.dsp408.proxy.analysis;

import com.drremote.dsp408.proxy.core.DspHex;
import com.drremote.dsp408.proxy.model.LoggedFrame;
import com.drremote.dsp408.proxy.model.ProxySessionLog;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DspProxyCommandClassifierTest {
    @Test
    void checksTheCoefficientFragmentAgainstItsTotalAndIndex() {
        for (String hex : List.of("0007094e0b0001003f800000", "0007094e04010d003f800000")) {
            assertEquals(DspProxyCommandType.WRITE, DspProxyCommandClassifier.classify(DspHex.hexToBytes(hex)).type());
        }
        for (String hex : List.of("0007094e0b0101003f800000", "0007094e040000003f800000",
                "0007094e0b0000023f800000", "0007094e040001053f800000")) {
            assertEquals(DspProxyCommandType.OTHER, DspProxyCommandClassifier.classify(DspHex.hexToBytes(hex)).type());
        }
    }

    @Test
    void decodedGainRetainsTheExactDecimalFaderPosition() {
        assertEquals(-0.1, DspGainMapping.deviceValueToApproxDb(279));
        assertEquals(0.1, DspGainMapping.deviceValueToApproxDb(281));
    }

    @Test
    void classifiesReadParameterBlock() {
        byte[] payload = DspHex.hexToBytes("0001022700");
        DspProxyCommand command = DspProxyCommandClassifier.classify(payload);

        assertEquals(0x27, command.commandCode());
        assertEquals("Read-Parameterblock", command.commandName());
        assertEquals(DspProxyCommandType.READ, command.type());
    }

    @Test
    void classifiesSetGain() {
        byte[] payload = DspHex.hexToBytes("00010434000100");
        DspProxyCommand command = DspProxyCommandClassifier.classify(payload);

        assertEquals(0x34, command.commandCode());
        assertEquals(DspProxyCommandType.WRITE, command.type());
    }

    @Test
    void distinguishesTestToneWritesFromMeterReadsInCapturedTraffic() {
        var tone = DspProxyCommandClassifier.classify(DspHex.hexToBytes("00010339031E"));
        assertEquals(DspProxyCommandType.WRITE, tone.type());
        var meters = DspProxyCommandClassifier.classify(DspHex.hexToBytes("00010140"));
        assertEquals(DspProxyCommandType.READ, meters.type());
    }

    @Test
    void classifiesChannelWritesAndTheirDocumentedCrossoverForms() {
        for (String hex : new String[]{
                "000106320baa000a18", "000105310baa000a", "000103350b01", "000103360b01",
                "000104380b6000", "0001033b0b80", "0001032a0405", "0001033a0403", "0001054106031701",
                "0001022001", "0001022113"
        }) {
            assertEquals(DspProxyCommandType.WRITE, DspProxyCommandClassifier.classify(DspHex.hexToBytes(hex)).type(), hex);
        }
    }

    @Test
    void rejectsMalformedOrReversedRequestsAndKeepsFirWindowReadsDistinct() {
        for (String hex : new String[]{"010003350b01", "000104350b01", "000103350b0100",
                "000102350b", "000103320baa", "00010429000102", "000104340000"}) {
            assertEquals(DspProxyCommandType.OTHER, DspProxyCommandClassifier.classify(DspHex.hexToBytes(hex)).type(), hex);
        }
        for (String hex : new String[]{"0001022900", "00010456002700", "00010114", "00010122"}) {
            assertEquals(DspProxyCommandType.READ, DspProxyCommandClassifier.classify(DspHex.hexToBytes(hex)).type(), hex);
        }
    }

    @Test
    void recognizesRequestsToTheEditorTargetAddress() {
        for (int address : new int[]{1, 2, 250, 254}) {
            var request = new byte[]{0, (byte) address, 3, 0x35, 11, 1};
            assertEquals(DspProxyCommandType.WRITE, DspProxyCommandClassifier.classify(request).type());
        }
        for (int address : new int[]{0, 255}) {
            var request = new byte[]{0, (byte) address, 3, 0x35, 11, 1};
            assertEquals(DspProxyCommandType.OTHER, DspProxyCommandClassifier.classify(request).type());
        }
    }

    @Test
    void sessionReportUsesThePeqGainWordAndSkipsInvalidCandidates() {
        var frames = List.of("00010A3306015A00AA00100001", "000104340b00", "000103350b01").stream()
                .map(hex -> {
                    var frame = new LoggedFrame();
                    frame.setDirection("PC_TO_DSP");
                    frame.setValidFrame(true);
                    frame.setPayloadHex(hex);
                    return frame;
                }).toList();
        var session = new ProxySessionLog();
        session.setFrames(frames);
        var report = DspProxySessionAnalyzer.analyze(session);
        assertEquals(2, report.getWriteCommands());
        assertEquals(1, report.getOtherCommands());
        assertEquals(1, report.getWriteCandidates().size());
        var peq = report.getWriteCandidates().getFirst();
        assertEquals(6, peq.getChannelIndex());
        assertEquals(90, peq.getRawValue());
        assertEquals(-3.0, peq.getApproxDb());
    }
}
