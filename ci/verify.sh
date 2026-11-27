#!/usr/bin/env bash
set -euo pipefail

proxy_source_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)"
protocol_source_dir="${DSP408_PROTOCOL_DIR:-${proxy_source_dir}/../dsp408-protocol}"

if [[ ! -f "${protocol_source_dir}/pom.xml" ]]; then
    printf '%s\n' 'Missing dsp408-protocol source checkout.' 'Place it alongside the proxy or set DSP408_PROTOCOL_DIR to its directory.' >&2
    exit 2
fi

usb_source_dir="${protocol_source_dir}/dsp408-usb-hid"
if [[ ! -f "${usb_source_dir}/pom.xml" ]]; then
    printf '%s\n' 'Missing dsp408-usb-hid module.' 'Use a dsp408-protocol checkout that includes Linux USB HID support.' >&2
    exit 2
fi

mvn -B -ntp -f "${protocol_source_dir}/pom.xml" install
mvn -B -ntp -f "${usb_source_dir}/pom.xml" install
mvn -B -ntp -f "${proxy_source_dir}/pom.xml" verify
