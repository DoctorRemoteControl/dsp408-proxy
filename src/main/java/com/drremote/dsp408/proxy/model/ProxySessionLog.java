package com.drremote.dsp408.proxy.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;

public class ProxySessionLog {
    private String sessionId;
    private String deviceId;
    private String startedAt;
    private String endedAt;
    private String listenHost;
    private int listenPort;
    private String targetHost;
    private int targetPort;
    private String targetTransport;
    private String usbDevice;
    private String clientAddress;
    private long bytesPcToDsp;
    private long bytesDspToPc;
    private List<String> notes = new ArrayList<>();
    private List<LoggedFrame> frames = new ArrayList<>();

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(String startedAt) {
        this.startedAt = startedAt;
    }

    public String getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(String endedAt) {
        this.endedAt = endedAt;
    }

    public String getListenHost() {
        return listenHost;
    }

    public void setListenHost(String listenHost) {
        this.listenHost = listenHost;
    }

    public int getListenPort() {
        return listenPort;
    }

    public void setListenPort(int listenPort) {
        this.listenPort = listenPort;
    }

    public String getTargetHost() {
        return targetHost;
    }

    public void setTargetHost(String targetHost) {
        this.targetHost = targetHost;
    }

    public int getTargetPort() {
        return targetPort;
    }

    public void setTargetPort(int targetPort) {
        this.targetPort = targetPort;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getTargetTransport() {
        return targetTransport;
    }

    public void setTargetTransport(String targetTransport) {
        this.targetTransport = targetTransport;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getUsbDevice() {
        return usbDevice;
    }

    public void setUsbDevice(String usbDevice) {
        this.usbDevice = usbDevice;
    }

    public String getClientAddress() {
        return clientAddress;
    }

    public void setClientAddress(String clientAddress) {
        this.clientAddress = clientAddress;
    }

    public long getBytesPcToDsp() {
        return bytesPcToDsp;
    }

    public void setBytesPcToDsp(long bytesPcToDsp) {
        this.bytesPcToDsp = bytesPcToDsp;
    }

    public long getBytesDspToPc() {
        return bytesDspToPc;
    }

    public void setBytesDspToPc(long bytesDspToPc) {
        this.bytesDspToPc = bytesDspToPc;
    }

    public List<String> getNotes() {
        return notes;
    }

    public void setNotes(List<String> notes) {
        this.notes = notes;
    }

    public List<LoggedFrame> getFrames() {
        return frames;
    }

    public void setFrames(List<LoggedFrame> frames) {
        this.frames = frames;
    }

    public void addNote(String note) {
        notes.add(note);
    }

    public void addFrame(LoggedFrame frame) {
        frames.add(frame);
    }
}
