package com.drremote.dsp408.proxy.server;

import com.drremote.dsp408.proxy.model.ProxySessionLog;
import com.drremote.dsp408.proxy.model.TrafficDirection;
import com.drremote.dsp408.proxy.stream.TrafficSink;
import de.drremote.dsp408.protocol.DspFrameDecoder;
import de.drremote.dsp408.usb.hid.DspUsbTransport;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

public final class DspConnectionManager implements AutoCloseable {
    private final ProxyConfig config;
    private final TrafficSink sink;
    private final DspUsbTransport.Opener usbOpener;
    private final boolean usbTarget;
    private final Object connectLock = new Object();
    private final ReentrantLock controlTxLock = new ReentrantLock();
    private final Condition controlReleased = controlTxLock.newCondition();
    private final AtomicBoolean controlTxActive = new AtomicBoolean(false);
    private volatile long controlLeaseUntilMs = 0L;

    private volatile Session current;
    private boolean closed;

    public DspConnectionManager(ProxyConfig config, TrafficSink sink) {
        this(config, sink, DspUsbTransport::open);
    }

    DspConnectionManager(ProxyConfig config, TrafficSink sink, DspUsbTransport.Opener usbOpener) {
        this.config = config;
        this.sink = sink;
        this.usbOpener = usbOpener;
        this.usbTarget = config.targetTransport() == ProxyConfig.TargetTransport.USB;
    }

    public boolean isConnected() {
        return current != null;
    }

    public boolean isReady() {
        return isConnected();
    }

    public boolean isControlTransactionActive() {
        return controlTxActive.get();
    }

    public boolean ensureConnected() {
        try {
            connect();
            return true;
        } catch (IOException | IllegalArgumentException error) {
            System.out.println("[PROXY] DSP-Verbindung fehlgeschlagen: " + error.getMessage());
            return false;
        }
    }

    private Session connect() throws IOException {
        synchronized (connectLock) {
            if (closed) throw new IOException("Proxy wurde beendet.");
            if (current != null) return current;
            return startConnection();
        }
    }

    public void registerClient(Socket clientSocket) {
        if (clientSocket == null) {
            return;
        }
        try {
            synchronized (connectLock) {
                var session = connect();
                var client = new ClientConnection(clientSocket, session);
                session.clients.add(client);
                session.logger.addNote("Client verbunden: " + client.address);
                client.start();
            }
        } catch (IOException | IllegalArgumentException error) {
            System.out.println("[PROXY] Client-Initialisierung fehlgeschlagen: " + error.getMessage());
            closeQuietly(clientSocket);
        }
    }

    public void injectPcToDsp(byte[] chunk) throws IOException {
        if (chunk == null || chunk.length == 0) return;
        writeToTarget(current, usbTarget ? DspTarget.usbPayload(chunk) : chunk);
    }

    void connectAndInject(byte[] frame) throws IOException {
        byte[] request = usbTarget ? DspTarget.usbPayload(frame) : frame;
        var session = connect();
        if (request != null && request.length > 0) writeToTarget(session, request);
    }

    private void writeToTarget(Session session, byte[] request) throws IOException {
        if (session == null) throw new IOException("DSP-Stream nicht bereit.");
        try {
            synchronized (session.writeLock) {
                if (current != session) throw new IOException("DSP-Session wurde beendet.");
                byte[] sent = session.target.write(request);
                session.logger.acceptChunk(TrafficDirection.PC_TO_DSP, sent);
            }
        } catch (IOException error) {
            endSession(session, "PC_TO_DSP Fehler: " + error.getMessage());
            throw error;
        }
    }

    public boolean beginControlTransaction(long timeoutMs) {
        long leaseMs = timeoutMs > 0 ? timeoutMs : 7000L;
        long now = System.currentTimeMillis();
        controlTxLock.lock();
        try {
            if (controlTxActive.get()) {
                if (controlLeaseUntilMs > 0 && now >= controlLeaseUntilMs) {
                    controlTxActive.set(false);
                } else {
                    return false;
                }
            }
            controlTxActive.set(true);
            controlLeaseUntilMs = now + leaseMs;
            return true;
        } finally {
            controlTxLock.unlock();
        }
    }

    public void endControlTransaction() {
        controlTxLock.lock();
        try {
            controlTxActive.set(false);
            controlLeaseUntilMs = 0L;
            controlReleased.signalAll();
        } finally {
            controlTxLock.unlock();
        }
    }

    public void resetSession() {
        synchronized (connectLock) {
            endSession(current, "Session reset requested");
        }
    }

    private void waitForControlRelease() throws InterruptedException {
        if (!controlTxActive.get()) {
            return;
        }
        controlTxLock.lock();
        try {
            while (controlTxActive.get()) {
                long now = System.currentTimeMillis();
                long remaining = controlLeaseUntilMs - now;
                if (remaining <= 0) {
                    controlTxActive.set(false);
                    controlLeaseUntilMs = 0L;
                    controlReleased.signalAll();
                    return;
                }
                controlReleased.awaitNanos(remaining * 1_000_000L);
            }
        } finally {
            controlTxLock.unlock();
        }
    }

    private Session startConnection() throws IOException {
        var session = new Session(DspTarget.open(config, usbOpener));
        try {
            sink.onSessionStarted(session.log);
        } catch (IOException e) {
            System.out.println("[PROXY] Session-Start konnte nicht an Sink gesendet werden: " + e.getMessage());
        }

        current = session;
        session.writer = Thread.ofVirtual().name("dsp-proxy-writer").start(() -> liveWriterLoop(session));
        Thread.Builder reader = usbTarget ? Thread.ofPlatform().daemon() : Thread.ofVirtual();
        reader.name("dsp-proxy-dsp-reader").start(() -> dspReaderLoop(session));
        return session;
    }

    private void dspReaderLoop(Session session) {
        byte[] buffer = new byte[2048];
        String note = "DSP-Verbindung beendet";
        try {
            while (current == session) {
                byte[] chunk = session.target.read(buffer);
                if (chunk == null) return;
                if (chunk.length == 0) continue;

                synchronized (session.writeLock) {
                    if (current != session) return;
                    session.logger.acceptChunk(TrafficDirection.DSP_TO_PC, chunk);
                }
                for (ClientConnection client : session.clients) {
                    client.send(chunk);
                }
            }
        } catch (IOException e) {
            note = "DSP_TO_PC Fehler: " + e.getMessage();
        } finally {
            endSession(session, note);
        }
    }

    private void liveWriterLoop(Session session) {
        while (current == session) {
            try {
                Thread.sleep(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                synchronized (session.log) {
                    if (current != session) return;
                    DspProxySessionWriter.write(session.file, session.log);
                }
            } catch (IOException e) {
                System.out.println("[PROXY] Live-Write fehlgeschlagen: " + e.getMessage());
            }
        }
    }

    private void endSession(Session session, String note) {
        synchronized (connectLock) {
            if (session == null || current != session) return;
            current = null;
            endControlTransaction();
            for (ClientConnection client : session.clients) {
                client.close();
            }
            closeQuietly(session.target);
            session.writer.interrupt();

            synchronized (session.writeLock) {
                session.logger.addNote(note);
            }
            try {
                synchronized (session.log) {
                    session.log.setEndedAt(TimeUtil.nowUtc());
                    DspProxySessionWriter.write(session.file, session.log);
                }
            } catch (IOException e) {
                System.out.println("[PROXY] Konnte Sitzung nicht speichern: " + e.getMessage());
            }

            try {
                sink.onSessionEnded(session.log);
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    public void close() {
        synchronized (connectLock) {
            closed = true;
            endSession(current, "Proxy beendet");
        }
    }

    private final class Session {
        final DspTarget target;
        final Object writeLock = new Object();
        final CopyOnWriteArrayList<ClientConnection> clients = new CopyOnWriteArrayList<>();
        final ProxySessionLog log = new ProxySessionLog();
        final Path file;
        final DspTrafficLogger logger;
        Thread writer;

        Session(DspTarget target) {
            this.target = target;
            String timestamp = TimeUtil.fileTimestamp();
            if (config.deviceId() != null) timestamp = config.deviceId() + "_" + timestamp;
            String id = timestamp;
            Path recording = recordingPath(id);
            for (int suffix = 2; Files.exists(recording); suffix++) {
                id = timestamp + "_" + suffix;
                recording = recordingPath(id);
            }
            log.setSessionId(id);
            log.setDeviceId(config.deviceId());
            log.setStartedAt(TimeUtil.nowUtc());
            log.setListenHost(config.listenHost());
            log.setListenPort(config.listenPort());
            log.setTargetHost(config.targetHost());
            log.setTargetPort(config.targetPort());
            if (usbTarget) {
                log.setTargetTransport("usb");
                log.setUsbDevice(config.usbDevice());
            }
            log.setClientAddress("MULTI");
            file = recording;
            logger = new DspTrafficLogger(log, sink);
        }

        private Path recordingPath(String id) {
            return config.logDir().resolve("proxy_session_" + id + ".json");
        }
    }

    private final class ClientConnection {
        private final Socket socket;
        private final String address;
        private final InputStream in;
        private final OutputStream out;
        private final Session session;
        private final DspFrameDecoder decoder;
        private final AtomicBoolean active = new AtomicBoolean(true);

        ClientConnection(Socket socket, Session session) throws IOException {
            this.socket = socket;
            this.session = session;
            this.address = String.valueOf(socket.getRemoteSocketAddress());
            this.in = socket.getInputStream();
            this.out = socket.getOutputStream();
            this.decoder = usbTarget ? new DspFrameDecoder() : null;
        }

        void start() {
            Thread.ofVirtual().name("dsp-proxy-client-reader").start(this::readerLoop);
        }

        void readerLoop() {
            byte[] buffer = new byte[2048];
            try {
                while (active.get() && current == session) {
                    int read = in.read(buffer);
                    if (read < 0) {
                        if (decoder != null && decoder.pendingBytes() > 0) {
                            throw new IOException("Unvollstaendiger DSP-Frame fuer USB.");
                        }
                        return;
                    }
                    if (read == 0) {
                        continue;
                    }
                    byte[] chunk = Arrays.copyOf(buffer, read);
                    waitForControlRelease();
                    if (decoder == null) {
                        writeToTarget(session, chunk);
                    } else {
                        forwardUsbFrames(chunk);
                    }
                }
            } catch (IOException | IllegalArgumentException error) {
                synchronized (session.writeLock) {
                    if (current == session && active.get()) {
                        session.logger.addNote("Client-Fehler (" + address + "): " + error.getMessage());
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                disconnect();
            }
        }

        private void forwardUsbFrames(byte[] chunk) throws IOException {
            var frames = decoder.accept(chunk);
            if (decoder.discardedBytes() > 0) {
                throw new IOException("Ungueltige DSP-Frame-Grenzen fuer USB.");
            }
            for (var frame : frames) {
                writeToTarget(session, DspTarget.usbPayload(frame.raw()));
            }
        }

        void send(byte[] chunk) {
            if (!active.get()) return;
            try {
                out.write(chunk);
                out.flush();
            } catch (IOException e) {
                disconnect();
            }
        }

        private void disconnect() {
            if (!close()) return;
            synchronized (session.writeLock) {
                if (current == session) session.logger.addNote("Client getrennt: " + address);
            }
        }

        boolean close() {
            if (active.compareAndSet(true, false)) {
                session.clients.remove(this);
                closeQuietly(socket);
                return true;
            }
            return false;
        }
    }

    private static void closeQuietly(Closeable connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (IOException ignored) {
            }
        }
    }
}
