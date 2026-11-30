package com.drremote.dsp408.proxy.server;

import com.drremote.dsp408.proxy.control.ProxyControlServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class NamedTargetTest {
    @TempDir Path logs;

    @Test
    void announcesTheSameNamedTargetOnIdleStreamAndControlPorts() throws Exception {
        int streamPort, controlPort;
        try (var streamReservation = new ServerSocket(0); var controlReservation = new ServerSocket(0)) {
            streamPort = streamReservation.getLocalPort();
            controlPort = controlReservation.getLocalPort();
        }
        String host = "127.0.0.1";
        var config = new ProxyConfig(host, 0, host, 9761, logs,
                host, streamPort, host, controlPort, ProxyConfig.TargetTransport.TCP, null, "monitor");
        try (var proxy = new DspProxyServer(config); var api = new ProxyControlServer(host, controlPort, proxy)) {
            proxy.start();
            api.start();
            try (var stream = new Socket(host, streamPort); var control = new Socket(host, controlPort);
                 var streamInput = new BufferedReader(new InputStreamReader(stream.getInputStream(), StandardCharsets.UTF_8));
                 var controlInput = new BufferedReader(new InputStreamReader(control.getInputStream(), StandardCharsets.UTF_8));
                 var output = new PrintWriter(new OutputStreamWriter(control.getOutputStream(), StandardCharsets.UTF_8), true)) {
                stream.setSoTimeout(2000);
                control.setSoTimeout(2000);
                var mapper = new ObjectMapper();
                var announced = mapper.readTree(streamInput.readLine());
                output.println("{\"type\":\"status\"}");
                var status = mapper.readTree(controlInput.readLine());
                assertEquals("proxy_target", announced.path("type").asText());
                assertEquals("monitor", announced.path("deviceId").asText());
                assertEquals(announced.get("deviceId"), status.get("deviceId"));
                assertEquals(announced.get("targetInstance"), status.get("targetInstance"));
                assertFalse(status.path("sessionActive").asBoolean());
            }
        }
    }
}
