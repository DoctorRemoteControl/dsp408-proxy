# DSP408 proxy

[![Verify](https://github.com/DoctorRemoteControl/dsp408-proxy/actions/workflows/verify.yml/badge.svg)](https://github.com/DoctorRemoteControl/dsp408-proxy/actions/workflows/verify.yml)

The proxy accepts TCP clients and connects to the DSP over TCP or USB HID on Linux and Windows.
It logs frames and can provide a passive event stream and an active control channel.
It is an independent Java 21/Maven project.

## Build and help

Run the Maven reactor from the root of the
[shared DSP408 workspace](https://github.com/DoctorRemoteControl/dsp-raider/blob/main/docs/DEVELOPMENT.md#building).

```bash
mvn -B -ntp verify
```

For a standalone build, place a [`dsp408-protocol` source checkout](https://github.com/DoctorRemoteControl/dsp408-protocol)
beside the proxy checkout. Run this command with Bash from the proxy checkout.

```bash
bash ci/verify.sh
```

The script installs the shared wire protocol and its `dsp408-usb-hid` module
locally, then verifies the proxy. Use a protocol checkout containing the HID module.
Set `DSP408_PROTOCOL_DIR` for another source location. For the same library
source as the hosted build, use the exact commit recorded in
[`ci/protocol-revision`](ci/protocol-revision). Then display help:

```bash
java -jar target/dsp408-proxy-0.1.0-SNAPSHOT-all.jar --help
```

## Automated verification

The [GitHub Actions workflow](.github/workflows/verify.yml) prepares
verification on pushes, pull requests and manual runs. It checks out
`DoctorRemoteControl/dsp408-protocol` at the full commit SHA recorded in
`ci/protocol-revision`, validates the SHA format and runs `ci/verify.sh` with
Java 21 and a fresh temporary Maven repository. The actions themselves are
pinned to full commits; no dependency cache or physical DSP is used.

Source repository: [DoctorRemoteControl/dsp408-proxy](https://github.com/DoctorRemoteControl/dsp408-proxy).
[GitHub Actions](https://github.com/DoctorRemoteControl/dsp408-proxy/actions/workflows/verify.yml)
records the result for each published revision. A proxy clone alone does not
include the protocol source or its Maven artifact. The workflow currently
assumes readable protocol source without an additional secret; private
cross-repository access needs separate authentication configuration. No Maven
package is currently published here. No license file has been selected.

After a reviewed protocol update, publish its source commit and update
`ci/protocol-revision` to the exact full SHA for hosted verification. The
previous wire-only revision lacks the required HID module.
Local `ci/verify.sh` builds the supplied source checkout, including local
changes; it does not automatically fetch or enforce the hosted revision.

## Start for Raider

Run this command from the proxy project. It starts live access; the IP is the
local example setup. Set `--target-host` to the intended DSP when working with
both firmware variants.

```bash
java -jar target/dsp408-proxy-0.1.0-SNAPSHOT-all.jar \
  --listen-host 127.0.0.1 --listen-port 9761 \
  --target-host 192.168.0.166 --target-port 9761 \
  --stream-host 127.0.0.1 --stream-port 19081 \
  --control-host 127.0.0.1 --control-port 19082
```

Logs go to `proxy_logs` relative to the working directory by default.
Use `--log-dir` to choose another location.

**Stream and control are enabled only when both host and port are specified
for each.** They are not automatically included in a default startup.
Without arguments, an interactive configuration dialog opens.

Keep the terminal open. The proxy accepts `status` and `quit` there; EOF on
stdin also stops it. Starting it in the background with stdin immediately
detached therefore does not create a persistent service.

### USB target on Linux and Windows

Select USB on the proxy and keep the TCP stream and control addresses in Raider.
The proxy automatically selects a single supported HID interface.

On Linux, run the proxy with the following options.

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
64 hexadecimal characters. Native Windows DSP exchanges still await hardware
verification. See the [shared USB transport notes](https://github.com/DoctorRemoteControl/dsp408-protocol/tree/main/dsp408-usb-hid).

USB forwarding accepts validated DSP session and read commands, including
Raider `connect`, `identify` and `dump` through the proxy. Control requests for
other opcodes return a JSON error. A binary client that sends a malformed frame
or an unsupported command is disconnected and the reason is recorded in the log.

## What does each connection do?

| Example endpoint | Protocol / role | Client |
| --- | --- | --- |
| `192.168.0.166:9761` | target device, binary DSP protocol | proxy |
| `127.0.0.1:9761` | proxy's GUI/DSP client listener | original software or another DSP client |
| `127.0.0.1:19081` | NDJSON over TCP, passive event stream | Raider `capture` and stream consumers |
| `127.0.0.1:19082` | JSON lines over TCP, control channel | Raider `connect`/`identify`/`dump`, `apply` with TCP targets, active scripts and tools |

`stream-host` is a **server's local bind address**. The analyzer connects to
this listener; no receiving server needs to run on the analyzer. Control is
also a TCP listener, not an HTTP or WebSocket API.

Event fields, control commands and the distinction between proxy responses
and DSP responses are documented in the [interface reference](PROTOCOL.md).
Raider's explicit [application workflow](https://github.com/DoctorRemoteControl/dsp-raider/blob/main/docs/EXECUTION.md)
checks actual DSP ACKs and readback; a successful proxy control response alone
is insufficient.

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

The proxy carries the original firmware identity and configuration replies
for both DSP408 V0104 and FIR408 V0113P. Keep the identity reply with a
recording so the consumer can select the matching catalog. Raider interprets
the recorded fields according to their firmware and source evidence.
After enabling control, Raider's `identify` command checks which DSP the
proxy reached. The [CLI reference](https://github.com/DoctorRemoteControl/dsp-raider/blob/main/docs/CLI.md)
describes identity and dump commands.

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

[Raider workflows](https://github.com/DoctorRemoteControl/dsp-raider/blob/main/docs/WORKFLOWS.md) describe subsequent
recording and offline analysis. [Architecture](https://github.com/DoctorRemoteControl/dsp-raider/blob/main/docs/ARCHITECTURE.md) shows the
separation between framing, transport and the parameter model.
