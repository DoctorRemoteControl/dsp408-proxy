package com.drremote.dsp408.proxy.server;

import com.drremote.dsp408.proxy.control.ProxyControlServer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.drremote.dsp408.protocol.DecodedFrame;
import de.drremote.dsp408.protocol.DspFrameCodec;
import de.drremote.dsp408.usb.hid.DspUsbTransport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DspProxyUsbTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LOOPBACK = "127.0.0.1";
    private static final String USB_DEVICE = "/dev/hidraw42";
    private static final byte[] INIT = hex("100200010110100311");
    private static final byte[] INIT_REPLY = hex("100201000110100311");
    private static final byte[] IDENTIFY = hex("100200010113100312");
    private static final byte[] IDENTIFY_REPLY = hex("10020100051364737021100350");
    private static final byte[] MUTATION = hex("1002000104340790011003a6");

    @TempDir
    Path logs;

    @Test
    void controlReadWritesUsbPayloadAndPublishesWireFrames() throws Exception {
        var opened = new LinkedBlockingQueue<FakeUsb>();
        ProxyConfig config;
        try (var streamPort = new ServerSocket(0); var controlPort = new ServerSocket(0)) {
            config = usbConfig(streamPort.getLocalPort(), controlPort.getLocalPort());
        }
        try (var proxy = new DspProxyServer(config, selector -> {
            assertEquals(Optional.of(USB_DEVICE), selector);
            var usb = new FakeUsb();
            opened.add(usb);
            return usb;
        }); var control = new ProxyControlServer(LOOPBACK, config.controlPort(), proxy)) {
            proxy.start();
            control.start();
            try (var api = connect(config.controlPort())) {
                var requests = reader(api);
                assertTrue(request(api, requests, "{\"type\":\"ensure_session\"}").path("injectReady").asBoolean());
                var usb = opened.poll(2, TimeUnit.SECONDS);
                assertNotNull(usb);

                try (var stream = connect(config.streamPort())) {
                    var events = reader(stream);
                    var started = event(events);
                    assertEquals("session_started", started.path("type").asText());
                    assertEquals("usb", started.path("targetTransport").asText());
                    assertEquals(USB_DEVICE, started.path("usbDevice").asText());

                    var sent = request(api, requests, "{\"type\":\"send_payload\",\"payloadHex\":\"00010110\"}");
                    assertTrue(sent.path("ok").asBoolean(), sent::toString);
                    assertArrayEquals(hex("00010110"), usb.writes.poll(2, TimeUnit.SECONDS));
                    assertFrame(event(events), "PC_TO_DSP", INIT);
                    assertFrame(event(events), "DSP_TO_PC", INIT_REPLY);

                    assertTrue(request(api, requests, "{\"type\":\"reset_session\"}").path("ok").asBoolean());
                    assertTrue(usb.closed);
                    var resetNote = event(events);
                    assertEquals("note", resetNote.path("type").asText());
                    var ended = event(events);
                    assertEquals("session_ended", ended.path("type").asText());
                    assertEquals(2, ended.path("frameCount").asInt());
                    assertEquals(INIT.length, ended.path("bytesPcToDsp").asInt());
                    assertEquals(INIT_REPLY.length, ended.path("bytesDspToPc").asInt());
                }
                assertTrue(request(api, requests, "{\"type\":\"ensure_session\"}").path("injectReady").asBoolean());
                var reopened = opened.poll(2, TimeUnit.SECONDS);
                assertNotNull(reopened);
                assertTrue(request(api, requests, "{\"type\":\"send_frame\",\"frameHex\":\"100200010113100312\"}")
                        .path("ok").asBoolean());
                assertArrayEquals(hex("00010113"), reopened.writes.poll(2, TimeUnit.SECONDS));
            }
        }

        try (var recordings = Files.list(logs)) {
            var files = recordings.toList();
            assertEquals(2, files.size());
            for (Path file : files) {
                var saved = JSON.readTree(file.toFile());
                assertEquals("usb", saved.path("targetTransport").asText());
                assertEquals(USB_DEVICE, saved.path("usbDevice").asText());
                assertTrue(saved.path("endedAt").isTextual());
            }
        }
    }

    @Test
    void controlRejectsUsbMutationsAndMalformedFramesBeforeOpeningDevice() throws Exception {
        var config = usbConfig(null, freePort());
        try (var proxy = new DspProxyServer(config, selector -> {
            fail("Unsupported requests must not open a USB device");
            return null;
        }); var control = new ProxyControlServer(LOOPBACK, config.controlPort(), proxy)) {
            proxy.start();
            control.start();
            try (var api = connect(config.controlPort())) {
                var replies = reader(api);
                var mutation = request(api, replies, "{\"type\":\"send_payload\",\"payloadHex\":\"00010434079001\"}");
                assertFalse(mutation.path("ok").asBoolean());
                assertTrue(mutation.path("error").asText().contains("0x34"), mutation::toString);

                var corrupt = request(api, replies, "{\"type\":\"send_frame\",\"frameHex\":\"1002000101101003ff\"}");
                assertFalse(corrupt.path("ok").asBoolean());
                assertTrue(corrupt.path("error").isTextual());

                var malformed = request(api, replies, "{\"type\":\"send_payload\",\"payloadHex\":\"00010210\"}");
                assertFalse(malformed.path("ok").asBoolean());
                assertTrue(malformed.path("error").isTextual());
                assertFalse(proxy.isSessionActive());
            }
        }
    }

    @Test
    void binaryClientsKeepTheirOwnUsbFrameBoundariesAndCannotSendMutations() throws Exception {
        var usb = new FakeUsb();
        var config = usbConfig(null, null);
        try (var proxy = new DspProxyServer(config, selector -> usb)) {
            proxy.start();
            try (var first = connect(proxy.listenPort()); var second = connect(proxy.listenPort())) {
                first.getOutputStream().write(INIT, 0, 3);
                second.getOutputStream().write(IDENTIFY);
                assertArrayEquals(hex("00010113"), usb.writes.poll(2, TimeUnit.SECONDS));
                assertArrayEquals(IDENTIFY_REPLY, second.getInputStream().readNBytes(IDENTIFY_REPLY.length));

                first.getOutputStream().write(INIT, 3, INIT.length - 3);
                assertArrayEquals(hex("00010110"), usb.writes.poll(2, TimeUnit.SECONDS));
                assertArrayEquals(INIT_REPLY, second.getInputStream().readNBytes(INIT_REPLY.length));

                second.getOutputStream().write(MUTATION);
                assertEquals(-1, second.getInputStream().read());
                assertTrue(usb.writes.isEmpty());
                assertTrue(proxy.isInjectReady());
            }
        }
        try (var recordings = Files.list(logs)) {
            var saved = JSON.readTree(recordings.findFirst().orElseThrow().toFile());
            assertEquals(4, saved.path("frames").size());
            assertTrue(saved.path("notes").toString().contains("0x34"));
        }
    }

    @Test
    void tcpTargetStillForwardsArbitraryBytesInBothDirections() throws Exception {
        try (var target = new ServerSocket(0)) {
            target.setSoTimeout(2000);
            var config = new ProxyConfig(LOOPBACK, 0, LOOPBACK, target.getLocalPort(),
                    logs, null, null, null, null);
            try (var proxy = new DspProxyServer(config)) {
                proxy.start();
                try (var client = connect(proxy.listenPort()); var device = target.accept()) {
                    device.setSoTimeout(2000);
                    var request = hex("ff012310");
                    client.getOutputStream().write(request);
                    assertArrayEquals(request, device.getInputStream().readNBytes(request.length));
                    var reply = hex("8f10");
                    device.getOutputStream().write(reply);
                    assertArrayEquals(reply, client.getInputStream().readNBytes(reply.length));
                }
            }
        }
    }

    private ProxyConfig usbConfig(Integer streamPort, Integer controlPort) {
        return new ProxyConfig(LOOPBACK, 0, null, 0, logs,
                LOOPBACK, streamPort, LOOPBACK, controlPort, ProxyConfig.TargetTransport.USB, USB_DEVICE);
    }

    private static int freePort() throws IOException {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static Socket connect(int port) throws IOException {
        var socket = new Socket(LOOPBACK, port);
        socket.setSoTimeout(2000);
        return socket;
    }

    private static BufferedReader reader(Socket socket) throws IOException {
        return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
    }

    private static JsonNode request(Socket socket, BufferedReader reply, String body) throws IOException {
        socket.getOutputStream().write((body + "\n").getBytes(StandardCharsets.UTF_8));
        return event(reply);
    }

    private static JsonNode event(BufferedReader reader) throws IOException {
        return JSON.readTree(reader.readLine());
    }

    private static void assertFrame(JsonNode event, String direction, byte[] wire) {
        assertEquals("frame", event.path("type").asText());
        assertEquals(direction, event.path("frame").path("direction").asText());
        assertTrue(event.path("frame").path("validFrame").asBoolean());
        assertArrayEquals(wire, hex(event.path("frame").path("frameHex").asText()));
    }

    private static byte[] hex(String value) {
        return HexFormat.of().parseHex(value.replace(" ", ""));
    }

    private static final class FakeUsb implements DspUsbTransport {
        private final LinkedBlockingQueue<byte[]> writes = new LinkedBlockingQueue<>();
        private final LinkedBlockingQueue<DecodedFrame> replies = new LinkedBlockingQueue<>();
        private volatile boolean closed;

        @Override
        public byte[] writePayload(byte[] payload) throws IOException {
            if (closed) throw new IOException("USB device is closed");
            writes.add(payload.clone());
            if (Arrays.equals(payload, hex("00010110"))) {
                replies.add(DspFrameCodec.decode(INIT_REPLY));
            } else if (Arrays.equals(payload, hex("00010113"))) {
                replies.add(DspFrameCodec.decode(IDENTIFY_REPLY));
            }
            return DspFrameCodec.encode(payload);
        }

        @Override
        public Optional<DecodedFrame> readFrame(Duration timeout) throws IOException {
            try {
                return Optional.ofNullable(replies.poll(timeout.toMillis(), TimeUnit.MILLISECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
