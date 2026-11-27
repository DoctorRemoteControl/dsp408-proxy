package com.drremote.dsp408.proxy.server;

import com.drremote.dsp408.proxy.core.DspFrameCodec;
import de.drremote.dsp408.protocol.DecodedFrame;
import de.drremote.dsp408.protocol.DspPayloads;
import de.drremote.dsp408.usb.hid.DspUsbTransport;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;

interface DspTarget extends Closeable {
    byte[] NO_DATA = new byte[0];

    static DspTarget open(ProxyConfig config, DspUsbTransport.Opener usbOpener) throws IOException {
        if (config.targetTransport() == ProxyConfig.TargetTransport.USB) {
            return new Usb(usbOpener.open(Optional.ofNullable(config.usbDevice())));
        }
        var socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(config.targetHost(), config.targetPort()), 3000);
            return new Tcp(socket, socket.getInputStream(), socket.getOutputStream());
        } catch (IOException | RuntimeException error) {
            try {
                socket.close();
            } catch (IOException closeError) {
                error.addSuppressed(closeError);
            }
            throw error;
        }
    }

    static byte[] usbPayload(byte[] frame) {
        byte[] payload = DspFrameCodec.extractPayload(frame);
        try {
            DspUsbTransport.validateSessionOrReadPayload(payload);
        } catch (IllegalArgumentException error) {
            Integer command = DspPayloads.command(payload);
            String label = command == null ? "USB-Anfrage" : "USB-Opcode " + DspPayloads.commandHex(command);
            throw new IllegalArgumentException(label + ": " + error.getMessage(), error);
        }
        return payload;
    }

    /** Returns the wire bytes sent for logging. */
    byte[] write(byte[] request) throws IOException;

    /** Returns wire bytes, an empty array for a timeout, or null at EOF. */
    byte[] read(byte[] buffer) throws IOException;

    record Tcp(Socket socket, InputStream in, OutputStream out) implements DspTarget {
        @Override
        public byte[] write(byte[] request) throws IOException {
            out.write(request);
            out.flush();
            return request;
        }

        @Override
        public byte[] read(byte[] buffer) throws IOException {
            int count = in.read(buffer);
            return count < 0 ? null : Arrays.copyOf(buffer, count);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    record Usb(DspUsbTransport transport) implements DspTarget {
        private static final Duration READ_TIMEOUT = Duration.ofMillis(100);

        @Override
        public byte[] write(byte[] request) throws IOException {
            return transport.writePayload(request);
        }

        @Override
        public byte[] read(byte[] buffer) throws IOException {
            return transport.readFrame(READ_TIMEOUT).map(DecodedFrame::raw).orElse(NO_DATA);
        }

        @Override
        public void close() {
            transport.close();
        }
    }
}
