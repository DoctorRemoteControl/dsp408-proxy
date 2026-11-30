package com.drremote.dsp408.proxy.cli;

import com.drremote.dsp408.proxy.server.ProxyConfig.TargetTransport;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProxyMainTest {
    @Test
    void namesAnIndependentTargetAndRejectsUnsafeIds() {
        assertEquals("subwoofer-1", ProxyMain.fromArgs(new String[]{"--device-id", "subwoofer-1"}).deviceId());
        for (String id : new String[]{"../device", "white space", "a".repeat(65)}) {
            assertThrows(IllegalArgumentException.class, () -> ProxyMain.fromArgs(new String[]{"--device-id", id}));
        }
    }

    @Test
    void usesTcpUnlessUsbTargetIsSelected() {
        var config = ProxyMain.fromArgs(new String[]{"--target-ip", "127.0.0.2", "--target-port", "19761"});
        assertEquals(TargetTransport.TCP, config.targetTransport());
        assertEquals("127.0.0.2", config.targetHost());
        assertEquals(19761, config.targetPort());
        assertNull(config.usbDevice());
    }

    @Test
    void supportsAutomaticAndExplicitUsbSelectionWithTcpControl() {
        var automatic = ProxyMain.fromArgs(new String[]{"--target-transport", "usb"});
        assertEquals(TargetTransport.USB, automatic.targetTransport());
        assertNull(automatic.usbDevice());
        assertNull(automatic.targetHost());
        assertEquals(0, automatic.targetPort());

        var path = Path.of(System.getProperty("java.io.tmpdir"), "hidraw42").toAbsolutePath().toString();
        var explicit = ProxyMain.fromArgs(new String[]{"--target-transport=usb", "--usb-device", path,
                "--control-host", "127.0.0.1", "--control-port", "19082"});
        assertEquals(path, explicit.usbDevice());
        assertTrue(explicit.controlEnabled());
    }

    @Test
    void acceptsWindowsHidSelectorWithCaseInsensitiveHex() {
        var hex = "0123456789abcdef".repeat(4);
        var lowerCase = ProxyMain.fromArgs(new String[]{"--target-transport", "usb", "--usb-device", "hid:" + hex});
        assertEquals("hid:" + hex, lowerCase.usbDevice());

        var upperCase = ProxyMain.fromArgs(new String[]{"--target-transport=usb",
                "--usb-device=HID:" + "0123456789ABCDEF".repeat(4)});
        assertEquals("hid:" + hex, upperCase.usbDevice());
    }

    @Test
    void rejectsWindowsHidSelectorsWithIncorrectLengthOrNonHexDigits() {
        for (var token : new String[]{"hid:" + "a".repeat(63), "hid:" + "a".repeat(65), "HID:" + "g".repeat(64)}) {
            var error = assertThrows(IllegalArgumentException.class,
                    () -> ProxyMain.fromArgs(new String[]{"--target-transport", "usb", "--usb-device", token}));
            assertTrue(error.getMessage().contains("hid:"), error::getMessage);
        }
    }

    @Test
    void rejectsConflictingOrMissingTransportOptions() {
        assertThrows(IllegalArgumentException.class,
                () -> ProxyMain.fromArgs(new String[]{"--target-transport", "serial"}));
        assertThrows(IllegalArgumentException.class,
                () -> ProxyMain.fromArgs(new String[]{"--usb-device", "/dev/hidraw42"}));
        assertThrows(IllegalArgumentException.class,
                () -> ProxyMain.fromArgs(new String[]{"--target-transport", "usb", "--usb-device"}));
        assertThrows(IllegalArgumentException.class,
                () -> ProxyMain.fromArgs(new String[]{"--target-transport", "usb", "--target-port", "9761"}));
    }
}
