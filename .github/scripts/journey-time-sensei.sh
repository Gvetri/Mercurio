#!/usr/bin/env bash
# Runs the whole journey suite on Sensei with droidsim and records the wall clock.
#
# droidsim runs the app as an ordinary Linux process: no emulator, no KVM, no boot.
# This script exists because the emulator action executes `script:` one line at a
# time, so the work has to live in a file that is invoked in a single line.
set -euo pipefail

workspace="${GITHUB_WORKSPACE:?GITHUB_WORKSPACE is required}"
sensei="${SENSEI_BIN:?SENSEI_BIN is required}"
timeout_ms="${JOURNEY_TIMEOUT_MS:-12000}"
out_dir="$workspace/artifacts/journey-time"
mkdir -p "$out_dir/evidence"

started=$SECONDS
status=0
python3 "$workspace/fixtures/mercurio/journey/sensei/run_journeys.py" \
    --engine sensei \
    --repo "$workspace" \
    --flows fixtures/mercurio/journey/flows \
    --scenarios fixtures/mercurio/journey/scenarios \
    --apk app/build/outputs/apk/debug/app-debug.apk \
    --keystore fixtures/mercurio/journey-tls/journey-gateway.p12 \
    --classpath-file fixtures/mercurio/runner/build/journey-classpath.txt \
    --sensei "$sensei" \
    --gateway https://127.0.0.1:18443 \
    --gateway-host 127.0.0.1:18443 \
    --timeout "$timeout_ms" \
    --evidence "$out_dir/evidence" \
    --json "$out_dir/sensei.json" || status=$?

echo "$((SECONDS - started))" > "$out_dir/wall.txt"

echo "harness exit status: $status (a failed journey is data, not a lane failure)"

# This lane measures; it does not gate. A journey that fails is data the comparison needs, so
# the lane fails only when the harness produced no result at all.
if [ ! -f "$out_dir/sensei.json" ]; then
    echo "the harness produced no result" >&2
    exit 1
fi
echo "droidsim wall clock: $((SECONDS - started))s"
exit 0
