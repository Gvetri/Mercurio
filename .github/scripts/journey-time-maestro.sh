#!/usr/bin/env bash
# Runs the whole journey suite on Maestro with the emulator that is already booted
# and records the wall clock.
#
# The app trusts only the journey CA, so the emulator has to trust it too before the
# first flow runs. Everything is in this file because the emulator action executes
# `script:` one line at a time, so a multi-line block cannot be passed to it.
set -euo pipefail

workspace="${GITHUB_WORKSPACE:?GITHUB_WORKSPACE is required}"
gateway="${GATEWAY:?GATEWAY is required}"
gateway_host="${GATEWAY_HOST:?GATEWAY_HOST is required}"
device="${JOURNEY_DEVICE:-emulator-5554}"
timeout_ms="${JOURNEY_TIMEOUT_MS:-45000}"
out_dir="$workspace/artifacts/journey-time"
ca_file="$workspace/fixtures/mercurio/journey-tls/journey-ca.pem"

adb_root() {
    for _ in $(seq 1 10); do
        timeout 30 adb root >/dev/null 2>&1 || true
        timeout 30 adb wait-for-device >/dev/null 2>&1 || true
        if [ "$(timeout 30 adb shell id -u 2>/dev/null | tr -d '\r')" = "0" ]; then
            return 0
        fi
        sleep 1
    done
    echo "The emulator did not give a root shell." >&2
    adb devices >&2 || true
    return 1
}

install_journey_ca() {
    local ca_hash
    adb_root
    ca_hash="$(openssl x509 -inform PEM -subject_hash_old -in "$ca_file" | head -1)"
    timeout 120 adb remount >/dev/null
    timeout 120 adb push "$ca_file" "/system/etc/security/cacerts/${ca_hash}.0" >/dev/null
}

install_journey_ca
mkdir -p "$out_dir/evidence"

started=$SECONDS
status=0
python3 "$workspace/fixtures/mercurio/journey/sensei/run_journeys.py" \
    --engine maestro \
    --repo "$workspace" \
    --flows fixtures/mercurio/journey/flows \
    --scenarios fixtures/mercurio/journey/scenarios \
    --apk app/build/outputs/apk/debug/app-debug.apk \
    --keystore fixtures/mercurio/journey-tls/journey-gateway.p12 \
    --classpath-file fixtures/mercurio/runner/build/journey-classpath.txt \
    --device "$device" \
    --gateway "$gateway" \
    --gateway-host "$gateway_host" \
    --timeout "$timeout_ms" \
    --evidence "$out_dir/evidence" \
    --json "$out_dir/maestro.json" || status=$?

echo "$((SECONDS - started))" > "$out_dir/wall.txt"

echo "harness exit status: $status (a failed journey is data, not a lane failure)"

# This lane measures; it does not gate. A journey that fails is data the comparison needs, so
# the lane fails only when the harness produced no result at all.
if [ ! -f "$out_dir/maestro.json" ]; then
    echo "the harness produced no result" >&2
    exit 1
fi
echo "emulator wall clock: $((SECONDS - started))s"
exit 0
