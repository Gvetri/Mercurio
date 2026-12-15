#!/usr/bin/env bash
set -euo pipefail

workspace="${GITHUB_WORKSPACE:?GITHUB_WORKSPACE is required}"
evidence_dir="$workspace/artifacts/journey-evidence"
mkdir -p "$evidence_dir"

keystore="$workspace/fixtures/mercurio/journey-tls/journey-gateway.p12"
ca_file="$workspace/fixtures/mercurio/journey-tls/journey-ca.pem"
apk="$workspace/app/build/outputs/apk/debug/app-debug.apk"
scenario_dir="$workspace/fixtures/mercurio/journey/scenarios"
flow_dir="$workspace/fixtures/mercurio/journey/flows"

log() { printf '%s\n' "$*"; }

require_root_adb() {
    for _ in $(seq 1 10); do
        timeout 30 adb root >/dev/null 2>&1 || true
        timeout 30 adb wait-for-device >/dev/null 2>&1 || true
        if [ "$(timeout 30 adb shell id -u 2>/dev/null | tr -d '\r')" = "0" ]; then
            return 0
        fi
        sleep 1
    done
    log "Emulator adbd did not provide a root shell $1. Device state:"
    adb devices || true
    exit 1
}

journeys=(
    connection
    session-list-first
    empty-sessions
    pending-creation
    session-lifecycle
    pagination-search
    active-run-isolation
    streaming
    live-streaming
    interrupted-sse-refetch
    sse-idle-gap-streaming
    composer-stop
    run-control
    unknown-run-resolution
    unknown-run-closed
    steer-mid-run
    terminal-success
    terminal-failure
    explicit-retry
    stale-recoverable
    failed-offline-send
    offline-session-list
    markdown-links
    markdown-blocks
    capabilities-additive
    capabilities-missing-required
    accessibility-controls
    settings
    settings-cache-clear
    connection-removal-purge
    cache-clear-repopulates
    offline-cache-read
    cache-run-isolation
    diagnostics-recording
    confirmed-send
    model-picker-advertised
    model-picker-absent
    model-picker-refusal
    model-catalog-row-mismatch
    message-fold
    transcript-tool-rows
    transcript-reasoning-block
    text-settings
    multi-profile-switch
)

flow_selection=""
shard_index=""
shard_total=""
allow_arm_translation=false

while [ "$#" -gt 0 ]; do
    case "$1" in
        --apk)
            if [ "$#" -lt 2 ] || [ -z "$2" ]; then
                log "--apk requires a non-empty APK path."
                exit 1
            fi
            apk="$2"
            shift 2
            ;;
        --flow)
            if [ "$#" -lt 2 ] || [ -z "$2" ]; then
                log "--flow requires a non-empty journey name."
                exit 1
            fi
            flow_selection="$2"
            shift 2
            ;;
        --arm-translation)
            allow_arm_translation=true
            shift
            ;;
        *)
            if [[ "$1" == -* ]]; then
                log "Unknown option: $1. Pass --apk <path>, --flow <journey>, --arm-translation, or a shard index and total."
                exit 1
            fi
            if [ -z "$shard_index" ]; then
                shard_index="$1"
            elif [ -z "$shard_total" ]; then
                shard_total="$1"
            else
                log "Too many positional arguments: $*."
                exit 1
            fi
            shift
            ;;
    esac
done

if [[ -n "$flow_selection" && ( -n "$shard_index" || -n "$shard_total" ) ]]; then
    log "A single flow selection cannot be combined with a shard selection."
    exit 1
fi

if [[ -n "$shard_index" || -n "$shard_total" ]]; then
    if [[ -z "$shard_index" || -z "$shard_total" ]] \
        || ! [[ "$shard_index" =~ ^[1-9][0-9]*$ ]] \
        || ! [[ "$shard_total" =~ ^[1-9][0-9]*$ ]] \
        || [ "$shard_index" -gt "$shard_total" ] \
        || [ "$shard_total" -gt "${#journeys[@]}" ]; then
        log "Invalid shard selection: pass a 1-based shard index and shard total within the ${#journeys[@]} pinned journeys."
        exit 1
    fi
    log "Running deterministic journey shard ${shard_index} of ${shard_total}."
fi

if [[ -n "$flow_selection" ]]; then
    flow_known=false
    for journey in "${journeys[@]}"; do
        if [ "$journey" = "$flow_selection" ]; then
            flow_known=true
        fi
    done
    if [ "$flow_known" != true ]; then
        log "Unknown journey flow: $flow_selection. Choose one pinned journey: ${journeys[*]}."
        exit 1
    fi
    if [ ! -f "$flow_dir/$flow_selection.yaml" ]; then
        log "The journey flow file is missing: $flow_dir/$flow_selection.yaml."
        exit 1
    fi
fi

if [ ! -f "$apk" ]; then
    log "The APK to install is missing: $apk."
    exit 1
fi
if [ ! -r "$apk" ]; then
    log "The APK to install is not readable: $apk."
    exit 1
fi

if [[ -n "$flow_selection" ]]; then
    log "Running the single journey $flow_selection against $apk."
fi

gateway_pid=""
active_journey=""
stop_gateway() {
    if [[ -z "$gateway_pid" ]]; then
        return 0
    fi

    local pid="$gateway_pid"
    if [[ -n "$active_journey" ]]; then
        local telemetry_log="$evidence_dir/${active_journey}-telemetry.json"
        if ! curl --cacert "$ca_file" --connect-timeout 2 --max-time 5 -fsS \
            -H "X-Journey-Probe: evidence" \
            "https://127.0.0.1:18443/__fixture/telemetry" > "$telemetry_log"; then
            log "Failed to capture Journey Gateway telemetry for $active_journey."
        else
            log "Captured Journey Gateway telemetry for $active_journey."
        fi
        active_journey=""
    fi

    if kill -0 "$pid" 2>/dev/null && ! kill "$pid" 2>/dev/null; then
        if kill -0 "$pid" 2>/dev/null; then
            log "Failed to stop Journey Gateway process $pid."
            return 1
        fi
    fi

    local wait_status=0
    wait "$pid" 2>/dev/null || wait_status=$?
    gateway_pid=""
    if [[ "$wait_status" -ne 0 && "$wait_status" -ne 143 ]]; then
        log "Journey Gateway process $pid exited with unexpected status $wait_status."
        return 1
    fi
    log "Journey Gateway process $pid stopped and reaped."
}

finish_gateway() {
    local exit_status=$?
    trap - EXIT
    if ! stop_gateway; then
        exit_status=1
    fi
    exit "$exit_status"
}

trap finish_gateway EXIT

log "Installing the journey test CA into the emulator system trust store."
require_root_adb "before installing the TLS CA"
ca_hash="$(openssl x509 -inform PEM -subject_hash_old -in "$ca_file" | head -1)"
ca_device_path="/system/etc/security/cacerts/${ca_hash}.0"
if ! timeout 120 adb remount >/dev/null 2>&1 ||
    ! timeout 120 adb push "$ca_file" "$ca_device_path" >/dev/null 2>&1; then
    if [ "$allow_arm_translation" != true ]; then
        log "Emulator /system partition did not remount writable for the TLS CA. Device state:"
        adb devices || true
        exit 1
    fi
    ca_staging_dir="/data/local/tmp/journey-cacerts"
    log "The system trust store is not directly writable; bind-mounting a writable copy (no reboot)."
    if ! timeout 120 adb shell "rm -rf $ca_staging_dir && mkdir -p $ca_staging_dir && cp /system/etc/security/cacerts/* $ca_staging_dir/"; then
        log "Failed to stage the system trust store for the journey test CA."
        exit 1
    fi
    if ! timeout 120 adb push "$ca_file" "${ca_staging_dir}/${ca_hash}.0" >/dev/null; then
        log "Failed to copy the journey test CA into the staged trust store."
        exit 1
    fi
    if ! timeout 60 adb shell "nsenter --mount=/proc/1/ns/mnt -- mount --bind $ca_staging_dir /system/etc/security/cacerts"; then
        log "Failed to bind the staged trust store over the system store."
        exit 1
    fi
fi
if ! timeout 30 adb shell chmod 644 "$ca_device_path"; then
    log "Failed to set the journey test CA permissions. Device state:"
    adb devices || true
    exit 1
fi
if ! timeout 30 adb shell test -f "$ca_device_path"; then
    log "The journey test CA is not present in the emulator trust store. Device state:"
    adb devices || true
    exit 1
fi

log "Installing the exact candidate APK."
if ! timeout 180 adb install --no-streaming -r "$apk" >/dev/null; then
    log "Failed to install the candidate APK."
    exit 1
fi

log "Installing pinned Maestro CLI ${MAESTRO_CLI_VERSION}."
if [[ ! -f maestro.zip ]]; then
    curl -fsSL -o maestro.zip "https://github.com/mobile-dev-inc/maestro/releases/download/cli-${MAESTRO_CLI_VERSION}/maestro.zip"
fi
unzip -q -o maestro.zip -d maestro-cli
maestro_cli="$workspace/maestro-cli/maestro/bin/maestro"
"$maestro_cli" --version

log "Extracting the pinned Maestro Android driver APKs."
driver_dir="$workspace/maestro-driver"
mkdir -p "$driver_dir"
unzip -j -o "$workspace/maestro-cli/maestro/lib/maestro-client.jar" \
    "maestro-app.apk" "maestro-server.apk" -d "$driver_dir" >/dev/null

log "Preparing the journey Gateway classpath."
( cd "$workspace" && ./gradlew :fixtures:mercurio:runner:journeyGatewayClasspath --console=plain -q )
classpath_file="$workspace/fixtures/mercurio/runner/build/journey-classpath.txt"
classpath="$(cat "$classpath_file")"

for journey_slot in "${!journeys[@]}"; do
    journey="${journeys[$journey_slot]}"
    if [[ -n "$flow_selection" && "$journey" != "$flow_selection" ]]; then
        continue
    fi
    if [[ -n "$shard_total" ]] && [ $((journey_slot % shard_total)) -ne $((shard_index - 1)) ]; then
        continue
    fi
    log "Journey: $journey"
    journey_attempt=1
    while :; do
    gateway_log="$evidence_dir/${journey}-gateway.log"
    java -Dfixture.repositoryRoot="$workspace" \
        -cp "$classpath" \
        org.mercurio.client.fixture.journey.JourneyGatewayMainKt \
        "$scenario_dir/$journey.json" "$keystore" >"$gateway_log" 2>&1 &
    gateway_pid=$!
    active_journey="$journey"
    started=false
    for _ in $(seq 1 60); do
        if grep -q "journey-gateway-endpoint=" "$gateway_log" 2>/dev/null; then
            started=true
            break
        fi
        if ! kill -0 "$gateway_pid" 2>/dev/null; then
            break
        fi
        sleep 1
    done
    if [ "$started" != "true" ]; then
        log "Journey Gateway failed to start for $journey."
        exit 1
    fi
    if ! curl -kfsS -H "X-Journey-Probe: readiness" "https://127.0.0.1:18443/health" >/dev/null; then
        log "Journey Gateway health check failed for $journey."
        exit 1
    fi
    capability_credential="$(grep -oE '"require_bearer_credential"[[:space:]]*:[[:space:]]*"[^"]*"' \
        "$scenario_dir/$journey.json" | sed -E 's/.*:[[:space:]]*"([^"]*)"$/\1/' || true)"
    capability_probe=(curl -kfsS -H "X-Journey-Probe: readiness")
    if [[ -n "$capability_credential" ]]; then
        capability_probe+=(-H "Authorization: Bearer $capability_credential")
    fi
    capabilities_body="$("${capability_probe[@]}" "https://127.0.0.1:18443/v1/capabilities")" || {
        log "Journey Gateway capability check failed for $journey."
        exit 1
    }
    if ! printf '%s' "$capabilities_body" | python3 \
        "$workspace/.github/scripts/verify-journey-capabilities.py" \
        "$workspace/fixtures/mercurio/contracts/capabilities/success.json" "$journey"; then
        log "Journey Gateway capability check failed for $journey."
        exit 1
    fi

    maestro_log="$evidence_dir/${journey}-maestro.log"
    if ! timeout 60 adb shell pm path dev.mobile.maestro >/dev/null 2>&1 ||
        ! timeout 60 adb shell pm path dev.mobile.maestro.test >/dev/null 2>&1; then
        log "Installing the pinned Maestro driver APKs."
        if ! timeout 180 adb install --no-streaming -r "$driver_dir/maestro-app.apk" >/dev/null ||
            ! timeout 180 adb install --no-streaming -r "$driver_dir/maestro-server.apk" >/dev/null; then
            log "Failed to install the Maestro driver APKs for $journey."
            exit 1
        fi
    fi
    set +e
    timeout --signal=TERM --kill-after=15s 300s "$maestro_cli" test --no-reinstall-driver "$flow_dir/$journey.yaml" >"$maestro_log" 2>&1
    maestro_status=$?
    set -e
    if [ "$maestro_status" -ne 0 ]; then
        if [ "$maestro_status" -eq 124 ] || [ "$maestro_status" -eq 137 ]; then
            log "Maestro journey timed out after 300 seconds: $journey"
        fi
        if [ "$journey_attempt" -eq 1 ] && [ "$journey" = "session-lifecycle" ]; then
            cp -r "$HOME/.maestro/tests" "$evidence_dir/${journey}-maestro-tests-attempt1" 2>/dev/null || true
            mv "$maestro_log" "$evidence_dir/${journey}-maestro-attempt1.log"
            log "Maestro journey failed on attempt 1: $journey"
            log "Retrying $journey once (bounded platform-flake retry; both attempts are retained as evidence)."
            stop_gateway
            if [ -f "$evidence_dir/${journey}-telemetry.json" ]; then
                mv "$evidence_dir/${journey}-telemetry.json" "$evidence_dir/${journey}-telemetry-attempt1.json"
            fi
            if [ -f "$gateway_log" ]; then
                mv "$gateway_log" "$evidence_dir/${journey}-gateway-attempt1.log"
            fi
            journey_attempt=2
            continue
        fi
        cp -r "$HOME/.maestro/tests" "$evidence_dir/${journey}-maestro-tests" 2>/dev/null || true
        if [ "$journey_attempt" -eq 2 ]; then
            log "Maestro journey failed on both attempts: $journey"
        else
            log "Maestro journey failed: $journey"
        fi
        exit "$maestro_status"
    fi

    java -Dfixture.repositoryRoot="$workspace" \
        -cp "$classpath" \
        org.mercurio.client.fixture.journey.JourneyVerifierKt \
        "https://127.0.0.1:18443/__fixture/telemetry" "$journey" "$keystore" ||
        {
            cp -r "$HOME/.maestro/tests" "$evidence_dir/${journey}-maestro-tests" 2>/dev/null || true
            log "Journey verifier failed for $journey."
            exit 1
        }

    stop_gateway
    sleep 1
        break
    done
done

if [[ -n "$flow_selection" ]]; then
    log "Single journey passed: $flow_selection."
else
    log "All deterministic journeys passed."
fi
