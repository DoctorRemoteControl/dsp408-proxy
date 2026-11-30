package com.drremote.dsp408.proxy.server;

import java.nio.file.Path;

public record ProxyConfig(
        String listenHost,
        int listenPort,
        String targetHost,
        int targetPort,
        Path logDir,
        String streamHost,
        Integer streamPort,
        String controlHost,
        Integer controlPort,
        TargetTransport targetTransport,
        String usbDevice,
        String deviceId
) {
    public ProxyConfig {
        if (deviceId != null && !deviceId.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,63}")) {
            throw new IllegalArgumentException("--device-id erwartet eine ID aus 1 bis 64 Buchstaben, Ziffern, Punkten, Unterstrichen oder Bindestrichen");
        }
    }

    public enum TargetTransport {
        TCP, USB
    }

    public ProxyConfig(String listenHost, int listenPort, String targetHost, int targetPort,
                       Path logDir, String streamHost, Integer streamPort, String controlHost,
                       Integer controlPort) {
        this(listenHost, listenPort, targetHost, targetPort, logDir, streamHost, streamPort,
                controlHost, controlPort, TargetTransport.TCP, null, null);
    }

    public ProxyConfig(String listenHost, int listenPort, String targetHost, int targetPort,
                       Path logDir, String streamHost, Integer streamPort, String controlHost,
                       Integer controlPort, TargetTransport transport, String usbDevice) {
        this(listenHost, listenPort, targetHost, targetPort, logDir, streamHost, streamPort,
                controlHost, controlPort, transport, usbDevice, null);
    }

    public boolean streamEnabled() {
        return streamHost != null
                && !streamHost.isBlank()
                && streamPort != null
                && streamPort > 0;
    }

    public boolean controlEnabled() {
        return controlHost != null
                && !controlHost.isBlank()
                && controlPort != null
                && controlPort > 0;
    }
}
