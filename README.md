# DSP408 proxy

[![Verify](https://github.com/DoctorRemoteControl/dsp408-proxy/actions/workflows/verify.yml/badge.svg)](https://github.com/DoctorRemoteControl/dsp408-proxy/actions/workflows/verify.yml)

The proxy accepts TCP clients and connects to a DSP over TCP or over USB HID
on Linux and Windows. It logs DSP frames and can expose a passive event stream
and an active control channel for DSP Raider.

**Mini and Mini Pro over USB.** For a DSP that identifies as `4x4MINI V010`
or `4x4MINIPRO V010`, the [USB target setup](#usb-target-on-linux-and-windows)
lets TCP clients send session and read requests and observe the resulting DSP
frames in the event stream. For a local configuration snapshot, start with
[direct USB reads in Raider](https://github.com/DoctorRemoteControl/DSP408-Raider#read-or-capture-a-live-device).

## Build and help

Use JDK 21 and Maven. For a standalone Bash build, clone both repositories
into the same parent directory and check out the commit in
[`ci/protocol-revision`](ci/protocol-revision).

```bash
git clone https://github.com/DoctorRemoteControl/dsp408-protocol.git
git clone https://github.com/DoctorRemoteControl/dsp408-proxy.git
cd dsp408-proxy
git -C ../dsp408-protocol checkout --detach "$(cat ci/protocol-revision)"
bash ci/verify.sh
```

The script installs the wire and USB HID modules before verifying the proxy.
Use `DSP408_PROTOCOL_DIR` to supply a protocol checkout in another location.
Maven resolves third-party dependencies on the first build. For a standalone
build in PowerShell, check out the same protocol commit, run the two Maven
install commands in the protocol checkout, and run `mvn -B -ntp verify` from
the proxy checkout. [Protocol install commands](https://github.com/DoctorRemoteControl/dsp408-protocol#building)

In the shared DSP408 workspace, run `mvn -B -ntp verify` from the directory
containing the workspace POM. [Multi-project build](https://github.com/DoctorRemoteControl/DSP408-Raider/blob/main/docs/DEVELOPMENT.md#building)

After building, run help from the proxy checkout.

```bash
java -jar target/dsp408-proxy-0.1.0-SNAPSHOT-all.jar --help
```

## Start for Raider

For a TCP target, replace `192.0.2.10` with your DSP's address and use its
actual port. Run from the proxy checkout. This example binds the listeners to
loopback for an editor and Raider on the same computer as the proxy.

```bash
java -jar target/dsp408-proxy-0.1.0-SNAPSHOT-all.jar \
  --listen-host 127.0.0.1 --listen-port 9761 \
  --target-host 192.0.2.10 --target-port 9761 \
  --stream-host 127.0.0.1 --stream-port 19081 \
  --control-host 127.0.0.1 --control-port 19082
```

Logs go to `proxy_logs` relative to the working directory by default.
Use `--log-dir` to choose another location.

Supply both host and port for each stream and control listener to enable it.
Without arguments, the proxy prompts for its configuration in the terminal.

Keep the terminal open. The proxy accepts `status` and `quit` there; EOF on
stdin also stops it. Starting it in the background with stdin immediately
detached therefore does not create a persistent service.

### USB target on Linux and Windows

Select USB on the proxy and keep the TCP stream and control addresses in Raider.
The proxy automatically selects a single supported HID interface.

On Linux, run the following command.

```bash
java -jar target/dsp408-proxy-0.1.0-SNAPSHOT-all.jar \
  --target-transport usb \
  --stream-host 127.0.0.1 --stream-port 19081 \
  --control-host 127.0.0.1 --control-port 19082
```

Add `--usb-device /dev/hidrawN` to select one explicitly. The process needs read
and write permission for that HID device.

On Windows, run the proxy from PowerShell.

```powershell
java -jar target/dsp408-proxy-0.1.0-SNAPSHOT-all.jar --target-transport usb --stream-host 127.0.0.1 --stream-port 19081 --control-host 127.0.0.1 --control-port 19082
```

To select a device explicitly, copy its selector from Raider's `usb-devices`
output and pass it with `--usb-device`. Windows selectors use `hid:` followed by
64 hexadecimal characters. Linux bench tests verified configuration reads on
DSP408 V0104 and FIR408 V0113P. Windows CI verifies HID library loading and
enumeration. A physical DSP exchange under native Windows remains unverified.
[Shared USB transport](https://github.com/DoctorRemoteControl/dsp408-protocol/tree/main/dsp408-usb-hid)

USB forwarding accepts validated DSP session and read commands, including
Raider `connect`, `identify` and `dump` through the proxy. Keep Raider on its
default proxy transport for these commands. Use Raider's `--transport usb`
when Raider opens the local USB interface itself. [Direct USB reads](https://github.com/DoctorRemoteControl/DSP408-Raider/blob/main/docs/WORKFLOWS.md#2-read-current-state)

Control requests for other opcodes return a JSON error. A binary client that
sends a malformed frame or an unsupported command is disconnected and the
reason is recorded in the log. For raw USB transfers, use a USB capture tool
on the host and analyze the recording with Raider's `usb-decode`. [Raw USB capture](https://github.com/DoctorRemoteControl/DSP408-Raider/blob/main/docs/USB-CAPTURE.md)

## What does each connection do?

| Example endpoint | Protocol / role | Client |
| --- | --- | --- |
| `192.0.2.10:9761` | example target device, binary DSP protocol | proxy |
| `127.0.0.1:9761` | proxy's GUI/DSP client listener | original software or another DSP client |
| `127.0.0.1:19081` | NDJSON over TCP, passive event stream | Raider `capture` and stream consumers |
| `127.0.0.1:19082` | JSON lines over TCP, control channel | Raider `connect`/`identify`/`dump`, `apply` with TCP targets, active scripts and tools |

`--listen-host`, `--stream-host` and `--control-host` are local bind addresses
on the proxy computer. Raider uses reachable addresses when connecting. The
stream and control channels both use JSON lines over TCP.

Event fields, control commands and the distinction between proxy responses
and DSP responses are documented in the [interface reference](PROTOCOL.md).
Raider's explicit application workflow checks the DSP ACKs and readback for
each transmitted change. [Raider execution guide](https://github.com/DoctorRemoteControl/DSP408-Raider/blob/main/docs/EXECUTION.md)

For reads, control can establish or reuse a device session. The GUI does not
need to run. For GUI captures, the original software must connect through the
GUI listener. On the same computer, it uses `127.0.0.1:9761`. On another
computer, it must use a reachable address of the proxy computer; explicitly
set the required bind address there with `--listen-host`.

## Options

| Option | Default / meaning |
| --- | --- |
| `--listen-host` | `127.0.0.1`; GUI listener |
| `--listen-port` | `9761` |
| `--target-transport` | `tcp` (default) or `usb` |
| `--target-host` | `192.168.0.166`; alias `--target-ip` |
| `--target-port` | `9761` |
| `--usb-device` | Optional Linux HID path or Windows HID selector in USB mode |
| `--log-dir` | `proxy_logs` |
| `--stream-host`, `--stream-port` | optional pair to enable the stream |
| `--control-host`, `--control-port` | optional pair to enable control |
| `--help`, `-h` | help without starting a connection |

## Data and analysis

Both traffic directions use the
[shared protocol library](https://github.com/DoctorRemoteControl/dsp408-protocol). The declared length
field determines frame boundaries; `10 03` inside a payload does not terminate
a frame prematurely. Checksum status is retained in recordings.

The proxy carries the original firmware identity and configuration replies.
Keep the identity reply with a recording so Raider can select the matching
profile and report fields supported by firmware evidence. With control
enabled, use Raider's `identify` command to check which DSP the proxy
reached. [Raider CLI reference](https://github.com/DoctorRemoteControl/DSP408-Raider/blob/main/docs/CLI.md)

Saved sessions can be analyzed with the included analysis CLI:

```bash
java -cp target/dsp408-proxy-0.1.0-SNAPSHOT-all.jar com.drremote.dsp408.proxy.cli.ProxyAnalyzeMain proxy_session.json
```

Replace `proxy_session.json` with the path to a saved session file. Without an
argument, this analysis program displays its usage; it does not recognize
`--help` as a separate option.

## Troubleshooting

| Observation | Check |
| --- | --- |
| Raider cannot reach stream/control | Both host/port pairs set at startup? Correct endpoint? Proxy still active? |
| No events in capture | Stream connection active, but possibly no traffic during the window; GUI actions require the GUI to connect through the proxy |
| DSP unreachable | Target IP/port and existing device session; a running listener does not prove a device connection |
| USB DSP unreachable | Check the selected HID path or selector, device access, and whether another program holds the device |
| GUI works but Raider does not | GUI listener 9761 is separate from stream 19081 and control 19082 |
| Proxy exits after startup | stdin closed? The interactive program needs an open terminal |
| Maven cannot find a library | Use the workspace build or install the shared modules with `bash ci/verify.sh` |

[Raider workflows](https://github.com/DoctorRemoteControl/DSP408-Raider/blob/main/docs/WORKFLOWS.md) cover recording and offline analysis. [Architecture](https://github.com/DoctorRemoteControl/DSP408-Raider/blob/main/docs/ARCHITECTURE.md) shows the framing, transport and parameter layers.

## Automated verification

GitHub Actions runs `ci/verify.sh` with Java 21 and a fresh Maven repository.
It checks out the protocol commit named in `ci/protocol-revision`. Local
verification builds the source checkout supplied by the caller, including any
local changes. The hosted workflow expects readable protocol source and uses
saved, synthetic or local test data. [Workflow](.github/workflows/verify.yml)

After a reviewed protocol update, set `ci/protocol-revision` to that full
commit SHA once it is available in the source repository. The proxy is built
from source and currently has no project license file.

## Multiple named DSP targets

Run one proxy instance per processor. Give each instance an explicit USB
selector or Ethernet address and unique listener, stream and control ports.
Set `--device-id subwoofer` for one and `--device-id monitor` for the other.
The configured name is included in the control status, stream announcement
and recorded sessions. Raider can verify the device ID and that both ports
belong to the same proxy before issuing a read or write.
