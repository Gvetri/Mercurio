"""Execute the checked-in CI shell with controlled job outcomes."""
import http.server
import os
import json
import re
import signal
from pathlib import Path
import shutil
import subprocess
import textwrap
import tempfile
import threading
import time
import unittest

ROOT = Path(__file__).resolve().parents[3]
PREFETCH_ACTION = ROOT / ".github/actions/prefetch-robolectric-runtime/action.yml"
PREFETCH_ATTEMPTS = 2
PREFETCH_HOSTS = 2
WORKFLOW = ROOT / ".github/workflows/quality-gate.yml"
JOURNEY_RUNNER = ROOT / ".github/scripts/journey-run.sh"
JOURNEY_RETRY_TARGET = "session-lifecycle"
JOURNEY_MAX_ATTEMPTS = 2
MAESTRO_SHARD_TOTAL = 3
MAESTRO_SHARD_KEYS = tuple(f"maestro_shard_{shard}" for shard in range(1, MAESTRO_SHARD_TOTAL + 1))
MAESTRO_LANE_KEYS = (
    "ui_paths",
    "formatting",
    "static_analysis",
    "detekt",
    "unit_tests",
    "fixture_descriptor",
    "fixture_lifecycle",
    "fixture_contract",
    "android_build",
    "coverage_mutation",
    "compose_test",
)
MAESTRO_LANE_NEEDS = "needs: [" + ", ".join(MAESTRO_LANE_KEYS) + "]"
MAESTRO_UMBRELLA_NEEDS = (
    "needs: [api24_instrumentation, " + ", ".join(MAESTRO_LANE_KEYS + MAESTRO_SHARD_KEYS) + "]"
)


def parse_journeys(runner_text):
    block = runner_text.split("journeys=(", 1)[1].split("\n)", 1)[0]
    return [line.strip() for line in block.splitlines() if line.strip()]


def maestro_region(workflow):
    return workflow.split("  maestro_journeys:\n", 1)[1].split("\n  create_nightly_failure_issue:", 1)[0]


def trust_store_region(runner):
    return runner.split('log "Installing the journey test CA into the emulator system trust store."', 1)[1].split(
        'log "Installing the exact candidate APK."', 1
    )[0]


def maestro_umbrella_block(workflow):
    return maestro_region(workflow).split("\n  maestro_shard_1:", 1)[0]


def maestro_shard_block(workflow, shard):
    block = maestro_region(workflow).split(f"  maestro_shard_{shard}:\n", 1)[1]
    for following in range(shard + 1, MAESTRO_SHARD_TOTAL + 1):
        block = block.split(f"\n  maestro_shard_{following}:", 1)[0]
    return block


def shard_journeys(journeys, shard):
    return [journey for slot, journey in enumerate(journeys) if slot % MAESTRO_SHARD_TOTAL == shard - 1]


def journey_attempts(journey, *, retried=JOURNEY_RETRY_TARGET, max_attempts=JOURNEY_MAX_ATTEMPTS):
    return max_attempts if journey == retried else 1


def fake_adb_script(root_failures=0, root_works=True, system_store_writable=True):
    root_outcome = 'touch "$ADB_ROOT_MARKER"' if root_works else "exit 1"
    writable = 1 if system_store_writable else 0
    return f"""#!/usr/bin/env bash
printf '%s\\n' "$*" >> "${{ADB_CALLS_FILE:-/dev/null}}"
if [[ "$*" == *"shell id -u"* ]]; then
    if [[ -n "${{ADB_ROOT_MARKER:-}}" && ! -f "$ADB_ROOT_MARKER" ]]; then
        printf '1\\n'
    else
        printf '0\\n'
    fi
    exit 0
fi
if [[ "$*" == *"push"*"/system/etc/security/cacerts/"* && "{writable}" -eq 0 ]]; then
    printf 'adb: error: failed to copy: Read-only file system\\n' >&2
    exit 1
fi
if [[ "$*" == "root" ]]; then
    root_count=0
    [[ -f "$ADB_ROOT_COUNT" ]] && read -r root_count < "$ADB_ROOT_COUNT"
    root_count=$((root_count + 1))
    printf '%s\\n' "$root_count" > "$ADB_ROOT_COUNT"
    if [[ "$root_count" -le "{root_failures}" ]]; then
        printf 'adb: unable to connect for root: closed\\n' >&2
        exit 1
    fi
    {root_outcome}
    exit 0
fi
if [[ "$*" == "devices" ]]; then
    printf 'List of devices attached\\nemulator-5554\\tdevice\\n'
    exit 0
fi
exit 0
"""



def write_default_apk(workspace):
    default_apk = workspace / "app/build/outputs/apk/debug/app-debug.apk"
    default_apk.parent.mkdir(parents=True, exist_ok=True)
    default_apk.write_text("fixture-debug-apk")


def installed_apk_paths(workspace):
    adb_log = workspace / "adb.calls"
    if not adb_log.is_file():
        return []
    calls = adb_log.read_text().splitlines()
    return [call.rsplit(" ", 1)[-1] for call in calls if call.startswith("install")]


class TestJobs(unittest.TestCase):
    def test_workflow_connects_required_results_and_safe_report_uploads(self):
        workflow = WORKFLOW.read_text()
        issue_job = workflow.split("  create_nightly_failure_issue:", 1)[1].split("  quality-gate:", 1)[0]
        self.assertIn("github.event_name == 'schedule'", issue_job)
        self.assertIn(
            "needs: [unit_tests, compose_test, api24_instrumentation, maestro_journeys, coverage_mutation]",
            issue_job,
        )
        for job in ("unit_tests", "compose_test", "api24_instrumentation", "maestro_journeys", "coverage_mutation"):
            self.assertIn(f"needs.{job}.result != 'success'", issue_job)
        self.assertIn(
            '"coverage_mutation":"${{ needs.coverage_mutation.result }}"',
            issue_job,
            "the issue payload must carry the nightly coverage result",
        )
        aggregate = workflow.split("  quality-gate:", 1)[1]
        self.assertIn("      - api24_instrumentation", aggregate)
        self.assertIn("      - maestro_journeys", aggregate)
        for job in ("unit_tests", "compose_test"):
            block = workflow.split(f"  {job}:\n", 1)[1]
            block = block.split("\n  fixture_descriptor:" if job == "unit_tests" else "\n  conformance:", 1)[0]
            self.assertNotIn("continue-on-error", block)
            self.assertIn("actions/upload-artifact@", block)
            report_id = "redact_jvm_reports" if job == "unit_tests" else "redact_compose_reports"
            self.assertIn(f"failure() && steps.{report_id}.outcome == 'success'", block)
            self.assertIn("redact-test-reports.py", block)
        self.assertIn("--tests org.mercurio.client.buildlogic.QualityGateConfigurationTest", workflow)
        self.assertIn("      - buildsrc_contracts", aggregate)
        contracts_job = workflow.split("  buildsrc_contracts:\n", 1)[1].split("\n  buildsrc_contracts_shard_1:", 1)[0]
        self.assertIn("    name: buildsrc-contracts", contracts_job)
        self.assertIn(
            "    needs: [ui_paths, buildsrc_contracts_shard_1, buildsrc_contracts_shard_2, buildsrc_contracts_shard_3]",
            contracts_job,
        )
        self.assertIn("SHARD_RESULTS: ${{ needs.buildsrc_contracts_shard_1.result }}", contracts_job)
        self.assertNotIn("./gradlew -p buildSrc test", contracts_job)
        for shard in range(1, 4):
            shard_job = workflow.split(f"  buildsrc_contracts_shard_{shard}:\n", 1)[1]
            next_job = f"\n  buildsrc_contracts_shard_{shard + 1}:" if shard < 3 else "\n  coverage_mutation:"
            shard_job = shard_job.split(next_job, 1)[0]
            self.assertIn(f"    name: buildsrc-contracts-shard-{shard}-of-3", shard_job)
            self.assertIn("    needs: [ui_paths]", shard_job)
            self.assertIn("./gradlew -p buildSrc test", shard_job)
        architecture = workflow.split("  architecture_check:\n", 1)[1].split("\n  buildsrc_contracts:", 1)[0]
        self.assertIn("./gradlew architectureRuleTests verifyNoMocks verifyDeterministicFakes --no-daemon", architecture)
        self.assertNotIn("./gradlew -p buildSrc test", architecture)

    def test_maestro_journeys_skip_when_a_required_lane_fails_on_a_pull_request(self):
        workflow = WORKFLOW.read_text()
        for shard in range(1, MAESTRO_SHARD_TOTAL + 1):
            job = maestro_shard_block(workflow, shard)
            self.assertIn(
                MAESTRO_LANE_NEEDS,
                job,
                "the emulator tail must wait for every lane that concludes before it starts",
            )
            self.assertNotIn(
                "api24_instrumentation",
                job,
                "a journey shard must start in parallel with the device check instead of waiting for it",
            )
            self.assertIn(
                "(github.event_name != 'pull_request' || !contains(needs.*.result, 'failure'))",
                job,
                "a failed required lane must skip the doomed emulator tail on pull requests while nightly validations run to completion",
            )
        umbrella = maestro_umbrella_block(workflow)
        self.assertIn(
            MAESTRO_UMBRELLA_NEEDS,
            umbrella,
            "the shard aggregate must wait for every lane, the device check, and every shard",
        )
        self.assertIn(
            "needs.api24_instrumentation.result == 'success'",
            umbrella,
            "the shard aggregate must still wait for a passing API 24 suite",
        )
        for lane in (
            "ui_paths", "formatting", "static_analysis", "detekt", "unit_tests",
            "fixture_descriptor", "fixture_lifecycle", "fixture_contract", "android_build",
            "coverage_mutation", "compose_test",
        ):
            self.assertIn(
                f"needs.{lane}.result != 'failure'",
                umbrella,
                "a failed required lane must skip the shard aggregate on pull requests exactly as it skipped the unsharded emulator tail",
            )

    def test_maestro_journeys_aggregates_every_shard(self):
        workflow = WORKFLOW.read_text()
        umbrella = maestro_umbrella_block(workflow)
        self.assertIn("    name: maestro-journeys\n", umbrella)
        self.assertIn(
            "SHARD_RESULTS: ${{ needs.maestro_shard_1.result }} ${{ needs.maestro_shard_2.result }}"
            " ${{ needs.maestro_shard_3.result }}",
            umbrella,
        )
        self.assertIn("Required maestro shard", umbrella)
        for shard in range(1, MAESTRO_SHARD_TOTAL + 1):
            job = maestro_shard_block(workflow, shard)
            self.assertIn(f"    name: maestro-journeys-shard-{shard}-of-3\n", job)
            self.assertIn(f"MAESTRO_CLI_VERSION: '2.10.0'", job)
            self.assertIn(f".github/scripts/journey-run.sh {shard} {MAESTRO_SHARD_TOTAL}\n", job)
            self.assertNotIn(
                ".github/scripts/journey-run.sh\n",
                job.replace("chmod +x .github/scripts/journey-run.sh\n", ""),
                "a shard must never run the unsharded journey set",
            )
            self.assertIn(
                f"name: journey-evidence-shard-{shard}-" + "${{ github.run_id }}-${{ github.run_attempt }}",
                job,
            )
            self.assertIn(
                f"name: journey-retry-evidence-shard-{shard}-" + "${{ github.run_id }}-${{ github.run_attempt }}",
                job,
            )
        region = maestro_region(workflow)
        self.assertEqual(MAESTRO_SHARD_TOTAL, region.count(".github/scripts/journey-run.sh "))
        self.assertEqual(MAESTRO_SHARD_TOTAL, region.count("uses: reactivecircus/android-emulator-runner@v2"))

    def test_maestro_failure_artifact_upload_runs_for_continue_on_error_step(self):
        workflow = WORKFLOW.read_text()
        for shard in range(1, MAESTRO_SHARD_TOTAL + 1):
            job = maestro_shard_block(workflow, shard)
            upload = job.split("      - name: Upload journey failure evidence\n", 1)[1].split("\n      - name:", 1)[0]
            redaction = job.split("      - name: Redact journey failure evidence\n", 1)[1].split("\n      - name:", 1)[0]
            self.assertIn("        id: journeys", job)
            self.assertIn("        continue-on-error: true", job)
            self.assertIn("        id: redact_journey_evidence", redaction)
            self.assertIn("if: ${{ always() && steps.journeys.outcome != 'success' }}", redaction)
            self.assertIn("redact-test-reports.py", redaction)
            self.assertIn("steps.redact_journey_evidence.outcome == 'success'", upload)
            self.assertIn("uses: actions/upload-artifact@v4", upload)

    def test_maestro_journey_emulator_uses_writable_system_for_test_ca(self):
        workflow = WORKFLOW.read_text()
        for shard in range(1, MAESTRO_SHARD_TOTAL + 1):
            job = maestro_shard_block(workflow, shard)
            journey_step = job.split("      - name: Run deterministic Maestro journeys\n", 1)[1]
            journey_step = journey_step.split("\n      - name: Upload journey failure evidence", 1)[0]
            self.assertIn("emulator-options: -no-window -no-audio -no-boot-anim -writable-system", journey_step)

    def test_journey_runner_preinstalls_the_pinned_driver_and_skips_the_dadb_reinstall(self):
        runner = (ROOT / ".github/scripts/journey-run.sh").read_text()
        extract = runner.index('"maestro-app.apk" "maestro-server.apk"')
        self.assertIn('"$workspace/maestro-cli/maestro/lib/maestro-client.jar"', runner)
        guard_app = runner.index("adb shell pm path dev.mobile.maestro >/dev/null")
        guard_server = runner.index("adb shell pm path dev.mobile.maestro.test >/dev/null")
        install_app = runner.index('timeout 180 adb install --no-streaming -r "$driver_dir/maestro-app.apk"')
        install_server = runner.index('timeout 180 adb install --no-streaming -r "$driver_dir/maestro-server.apk"')
        maestro_call = runner.index('test --no-reinstall-driver "$flow_dir/$journey.yaml"')
        self.assertLess(extract, install_app, "driver APKs must be extracted before installation")
        self.assertLess(guard_app, install_app, "the driver install must be guarded by a presence check")
        self.assertLess(guard_server, install_app, "both driver packages must be checked before installing")
        self.assertLess(install_app, install_server, "both driver APKs must be installed")
        self.assertLess(install_server, maestro_call, "driver APKs must be installed before Maestro runs")
        self.assertIn("Failed to install the Maestro driver APKs", runner)

    def test_journey_runner_checks_health_and_capabilities_before_each_journey(self):
        runner = (ROOT / ".github/scripts/journey-run.sh").read_text()
        health = runner.index('curl -kfsS -H "X-Journey-Probe: readiness" "https://127.0.0.1:18443/health"')
        capabilities = runner.index('"${capability_probe[@]}"')
        maestro_call = runner.index('test --no-reinstall-driver "$flow_dir/$journey.yaml"')
        self.assertLess(health, capabilities, "the health check must precede the capability check")
        self.assertLess(capabilities, maestro_call, "the capability check must precede the journey flow")
        self.assertIn("Journey Gateway capability check failed", runner)
        self.assertIn('"require_bearer_credential"', runner)

    def test_journey_runner_probes_capabilities_with_the_scenario_bearer_credential(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        scenario_dir = ROOT / "fixtures/mercurio/journey/scenarios"
        credentials = [
            json.loads((scenario_dir / f"{journey}.json").read_text()).get("require_bearer_credential")
            for journey in journeys
        ]
        self.assertTrue(any(credentials), "at least one pinned journey must require a bearer credential")
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, _ = self._prepare_journey_runner_fixture(workspace, "none", 0)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh")],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            calls = [call for call in (workspace / "curl.calls").read_text().splitlines() if "/v1/capabilities" in call]
            self.assertEqual(len(journeys), len(calls), "every journey must probe the capability route exactly once")
            for journey, credential, call in zip(journeys, credentials, calls):
                if credential:
                    self.assertIn(
                        f"Authorization: Bearer {credential}",
                        call,
                        f"the capability probe for {journey} must send the credential its scenario declares",
                    )
                else:
                    self.assertNotIn(
                        "Authorization:",
                        call,
                        f"the capability probe for {journey} must not send a credential its scenario does not declare",
                    )

    def test_journey_runner_reuses_a_restored_maestro_archive_and_ci_caches_it(self):
        runner = (ROOT / ".github/scripts/journey-run.sh").read_text()
        guard = runner.index('if [[ ! -f maestro.zip ]]')
        download = runner.index('curl -fsSL -o maestro.zip')
        unzip = runner.index("unzip -q -o maestro.zip -d maestro-cli")
        self.assertLess(guard, download, "the archive download must be guarded by a cache-friendly presence check")
        self.assertLess(download, unzip)
        workflow = WORKFLOW.read_text()
        for shard in range(1, MAESTRO_SHARD_TOTAL + 1):
            job = maestro_shard_block(workflow, shard)
            self.assertIn("uses: actions/cache@v4", job)
            self.assertIn("key: maestro-cli-${{ env.MAESTRO_CLI_VERSION }}", job)

    def test_maestro_journey_timeout_preserves_failure_evidence(self):
        runner = (ROOT / ".github/scripts/journey-run.sh").read_text()
        timeout_call = runner.index("timeout --signal=TERM --kill-after=15s 300s")
        artifact_copy = runner.index('cp -r "$HOME/.maestro/tests"', timeout_call)
        self.assertLess(timeout_call, artifact_copy)
        self.assertIn('log "Maestro journey timed out after 300 seconds: $journey"', runner)

    def test_journey_runner_remounts_and_installs_the_ca_on_the_live_system_partition(self):
        runner = (ROOT / ".github/scripts/journey-run.sh").read_text()
        remount = runner.index("adb remount")
        push = runner.index('adb push "$ca_file"')
        chmod = runner.index("adb shell chmod 644")
        ca_check = runner.index('if ! timeout 30 adb shell test -f "$ca_device_path"; then')
        apk_install = runner.index('timeout 180 adb install --no-streaming -r "$apk"')
        self.assertLess(remount, push)
        self.assertLess(push, chmod)
        self.assertLess(chmod, ca_check)
        self.assertLess(ca_check, apk_install)

    def test_journey_runner_bind_mounts_the_trust_store_when_the_system_partition_is_read_only(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, _ = self._prepare_journey_runner_fixture(
                workspace, "", 0, system_store_writable=False)
            result = subprocess.run(
                ["bash", str(JOURNEY_RUNNER), "--flow", "terminal-success", "--arm-translation"],
                cwd=workspace, env=environment, capture_output=True, text=True, timeout=120,
            )
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertIn("bind-mounting a writable copy (no reboot).", result.stdout)
            calls = (workspace / "adb.calls").read_text()
            self.assertIn(
                f"push {workspace}/fixtures/mercurio/journey-tls/journey-ca.pem /system/etc/security/cacerts/",
                calls,
            )
            self.assertIn(
                "shell nsenter --mount=/proc/1/ns/mnt -- mount --bind /data/local/tmp/journey-cacerts /system/etc/security/cacerts",
                calls,
            )
            self.assertIn("Single journey passed: terminal-success.", result.stdout)

    def test_journey_runner_keeps_the_trust_store_failure_strict_without_the_arm_translation_option(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, _ = self._prepare_journey_runner_fixture(
                workspace, "", 0, system_store_writable=False)
            result = subprocess.run(
                ["bash", str(JOURNEY_RUNNER), "--flow", "terminal-success"],
                cwd=workspace, env=environment, capture_output=True, text=True, timeout=120,
            )
            self.assertNotEqual(0, result.returncode)
            self.assertIn("did not remount writable for the TLS CA", result.stdout)
            self.assertNotIn("bind-mounting a writable copy", result.stdout)
            self.assertNotIn("Single journey passed", result.stdout)

    def test_journey_runner_does_not_restart_the_guest_for_the_trust_store(self):
        runner = (ROOT / ".github/scripts/journey-run.sh").read_text()
        self.assertNotIn(
            "adb reboot",
            runner,
            "a guest restart with the writable-system overlay active can leave the emulator unreachable",
        )
        self.assertNotIn(
            "sys.boot_completed",
            runner,
            "no runner step waits for a guest boot; the trust store install runs against the live guest and the app starts afterwards",
        )
        self.assertNotIn("for boot_attempt in 1 2", runner)
        self.assertNotIn("retrying the boot wait", runner)

    def test_journey_runner_confirms_a_root_shell_before_touching_the_trust_store(self):
        runner = JOURNEY_RUNNER.read_text()
        self.assertIn("require_root_adb() {", runner)
        self.assertLess(runner.index("require_root_adb() {"), runner.index("adb root"))
        helper = runner.split("require_root_adb() {", 1)[1].split("\n}", 1)[0]
        self.assertIn("for _ in $(seq 1 10)", helper)
        self.assertIn("adb shell id -u", helper)
        self.assertIn('= "0"', helper)
        self.assertIn('log "Emulator adbd did not provide a root shell', helper)
        self.assertIn("adb devices", helper)
        self.assertNotIn("\nadb root >/dev/null\n", runner)
        trust_store = trust_store_region(runner)
        root_guard = trust_store.index('require_root_adb "before installing the TLS CA"')
        self.assertLess(root_guard, trust_store.index("adb remount"))
        self.assertLess(root_guard, trust_store.index('adb push "$ca_file"'))

    def test_journey_runner_bounds_every_device_call_in_the_trust_store_sequence(self):
        runner = (ROOT / ".github/scripts/journey-run.sh").read_text()
        unbounded = [
            line.strip()
            for line in trust_store_region(runner).splitlines()
            if re.search(r"(^|[\s!;(])adb ", re.sub(r"timeout [0-9]+ adb |adb devices", "", line))
        ]
        self.assertEqual([], unbounded, "every adb call in the trust store sequence must carry a timeout")

    def test_journey_runner_recovers_when_the_first_root_call_races_the_emulator_boot(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, _ = self._prepare_journey_runner_fixture(workspace, "", 0, root_failures=1)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh")],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertIn("All deterministic journeys passed.", result.stdout)
            self.assertNotIn("did not provide a root shell", result.stdout)
            self.assertGreaterEqual(int((workspace / "adb-root.count").read_text().strip()), 2)

    def test_journey_runner_fails_fast_when_adbd_never_provides_a_root_shell(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, _ = self._prepare_journey_runner_fixture(workspace, "", 0, root_works=False)
            started = time.monotonic()
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh")],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            elapsed = time.monotonic() - started
            self.assertEqual(1, result.returncode, result.stdout + result.stderr)
            self.assertIn("Emulator adbd did not provide a root shell before installing the TLS CA.", result.stdout)
            self.assertIn("emulator-5554", result.stdout)
            self.assertNotIn("Installing the exact candidate APK.", result.stdout)
            self.assertLess(elapsed, 60)

    def test_journey_runner_captures_telemetry_before_reaping_gateway_after_health_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            gateway_pid_file = workspace / "gateway.pid"
            classpath_file = workspace / "fixtures/mercurio/runner/build/journey-classpath.txt"
            classpath_file.parent.mkdir(parents=True)
            classpath_file.write_text("fixture-classpath")
            write_default_apk(workspace)
            for relative in (
                ".github/scripts/verify-journey-capabilities.py",
                "fixtures/mercurio/contracts/capabilities/success.json",
            ):
                copied = workspace / relative
                copied.parent.mkdir(parents=True, exist_ok=True)
                copied.write_text((ROOT / relative).read_text())
            capabilities = json.loads((ROOT / "fixtures/mercurio/contracts/capabilities/success.json").read_text())["response"]["body"]

            def add_executable(name, body):
                executable = workspace / name
                executable.write_text(textwrap.dedent(body))
                executable.chmod(0o755)

            add_executable("gradlew", """
                #!/usr/bin/env bash
                exit 0
            """)
            add_executable("adb", fake_adb_script())
            add_executable("openssl", """
                #!/usr/bin/env bash
                printf 'fixture-hash\\n'
            """)
            add_executable("curl", """
                #!/usr/bin/env bash
                printf '%s\\n' "$*" >> "$CURL_CALLS_FILE"
                if [[ "$*" == *"/v1/capabilities"* ]]; then
                    printf '%s\\n' "$CAPABILITIES_BODY"
                    exit 0
                fi
                if [[ "$*" == *"/__fixture/telemetry"* ]]; then
                    active_pid=""
                    while IFS= read -r candidate; do active_pid="$candidate"; done < "$GATEWAY_PID_FILE"
                    kill -0 "$active_pid" 2>/dev/null && printf '%s\\n' "$active_pid" >> "$TELEMETRY_PID_FILE"
                fi
                if [[ "$*" == *"/health"* ]]; then
                    count=0
                    [[ -f "$HEALTH_COUNT_FILE" ]] && read -r count < "$HEALTH_COUNT_FILE"
                    count=$((count + 1))
                    printf '%s\\n' "$count" > "$HEALTH_COUNT_FILE"
                    [[ "$count" -eq 2 ]] && exit 22
                    exit 0
                fi
                printf 'fixture-archive\\n' > maestro.zip
            """)
            add_executable("unzip", """
                #!/usr/bin/env bash
                mkdir -p maestro-cli/maestro/bin
                printf '#!/usr/bin/env bash\\nexit 0\\n' > maestro-cli/maestro/bin/maestro
                chmod +x maestro-cli/maestro/bin/maestro
            """)
            add_executable("java", """
                #!/usr/bin/env bash
                if [[ "$*" == *"JourneyVerifierKt"* ]]; then
                    exit 0
                fi
                printf '%s\\n' "$$" >> "$GATEWAY_PID_FILE"
                printf '%s\\n' 'journey-gateway-endpoint=https://127.0.0.1:18443'
                exec sleep 300
            """)

            environment = {
                "PATH": f"{workspace}{os.pathsep}{os.environ['PATH']}",
                "GITHUB_WORKSPACE": str(workspace),
                "GATEWAY_PID_FILE": str(gateway_pid_file),
                "HEALTH_COUNT_FILE": str(workspace / "health.count"),
                "CURL_CALLS_FILE": str(workspace / "curl.calls"),
                "TELEMETRY_PID_FILE": str(workspace / "telemetry.pids"),
                "HOME": str(workspace),
                "MAESTRO_CLI_VERSION": "test",
                "CAPABILITIES_BODY": json.dumps(capabilities),
                "ADB_ROOT_COUNT": str(workspace / "adb-root.count"),
            }
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh")],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=20,
            )
            self.assertEqual(1, result.returncode, result.stdout + result.stderr)
            self.assertIn("Journey: session-list-first", result.stdout)
            self.assertIn("health check failed for session-list-first", result.stdout)
            self.assertEqual(2, result.stdout.count("stopped and reaped"))
            gateway_pids = [int(pid) for pid in gateway_pid_file.read_text().splitlines()]
            self.assertEqual(2, len(gateway_pids))
            curl_calls = (workspace / "curl.calls").read_text().splitlines()
            telemetry_calls = [call for call in curl_calls if "/__fixture/telemetry" in call]
            self.assertEqual(2, len(telemetry_calls))
            self.assertTrue(all("--cacert" in call and "--max-time 5" in call for call in telemetry_calls))
            self.assertEqual(gateway_pids, [int(pid) for pid in (workspace / "telemetry.pids").read_text().splitlines()])
            evidence_dir = workspace / "artifacts/journey-evidence"
            self.assertTrue((evidence_dir / "connection-telemetry.json").is_file())
            self.assertTrue((evidence_dir / "session-list-first-telemetry.json").is_file())
            try:
                for gateway_pid in gateway_pids:
                    with self.assertRaises(ProcessLookupError):
                        os.kill(gateway_pid, 0)
            finally:
                for gateway_pid in gateway_pids:
                    try:
                        os.kill(gateway_pid, signal.SIGKILL)
                    except ProcessLookupError:
                        pass

    def _prepare_journey_runner_fixture(self, workspace, fail_journey, fail_times, root_failures=0, root_works=True, system_store_writable=True):
        gateway_pid_file = workspace / "gateway.pid"
        classpath_file = workspace / "fixtures/mercurio/runner/build/journey-classpath.txt"
        classpath_file.parent.mkdir(parents=True)
        classpath_file.write_text("fixture-classpath")
        write_default_apk(workspace)
        shutil.copytree(
            ROOT / "fixtures/mercurio/journey/flows",
            workspace / "fixtures/mercurio/journey/flows",
        )
        for relative in (
            ".github/scripts/verify-journey-capabilities.py",
            "fixtures/mercurio/contracts/capabilities/success.json",
        ):
            copied = workspace / relative
            copied.parent.mkdir(parents=True, exist_ok=True)
            copied.write_text((ROOT / relative).read_text())
        shutil.copytree(ROOT / "fixtures/mercurio/journey/scenarios", workspace / "fixtures/mercurio/journey/scenarios")
        capabilities = json.loads((ROOT / "fixtures/mercurio/contracts/capabilities/success.json").read_text())["response"]["body"]
        count_dir = workspace / "maestro.counts"
        count_dir.mkdir()

        def add_executable(name, body):
            executable = workspace / name
            executable.write_text(textwrap.dedent(body))
            executable.chmod(0o755)

        add_executable("gradlew", "#!/usr/bin/env bash\nexit 0\n")
        add_executable("adb", fake_adb_script(root_failures=root_failures, root_works=root_works,
                                              system_store_writable=system_store_writable))
        add_executable("openssl", "#!/usr/bin/env bash\nprintf 'fixture-hash\\n'\n")
        add_executable(
            "curl",
            """#!/usr/bin/env bash
            printf '%s\\n' "$*" >> "$CURL_CALLS_FILE"
            if [[ "$*" == *"/v1/capabilities"* ]]; then
                printf '%s\\n' "$CAPABILITIES_BODY"
                exit 0
            fi
            if [[ "$*" == *"/__fixture/telemetry"* ]]; then
                active_pid=""
                while IFS= read -r candidate; do active_pid="$candidate"; done < "$GATEWAY_PID_FILE"
                if kill -0 "$active_pid" 2>/dev/null; then
                    printf '%s\\n' "$active_pid" >> "$TELEMETRY_PID_FILE"
                    printf '%s\\n' "$active_pid"
                fi
                exit 0
            fi
            if [[ "$*" == *"/health"* ]]; then
                exit 0
            fi
            printf 'fixture-archive\\n' > maestro.zip
            """,
        )
        add_executable(
            "unzip",
            """\
            #!/usr/bin/env bash
            mkdir -p maestro-cli/maestro/bin
            cat > maestro-cli/maestro/bin/maestro <<'STUB'
            #!/usr/bin/env bash
            if [[ "$1" == "--version" ]]; then
                printf 'fixture-maestro\\n'
                exit 0
            fi
            flow="${!#}"
            journey="$(basename "$flow" .yaml)"
            count_file="$MAESTRO_COUNT_DIR/$journey"
            count=0
            [[ -f "$count_file" ]] && read -r count < "$count_file"
            count=$((count + 1))
            printf '%s\\n' "$count" > "$count_file"
            mkdir -p "$HOME/.maestro/tests/$journey"
            printf 'flow %s attempt %s\\n' "$journey" "$count" > "$HOME/.maestro/tests/$journey/log.txt"
            if [[ "$journey" == "$MAESTRO_FAIL_JOURNEY" && "$count" -le "$MAESTRO_FAIL_TIMES" ]]; then
                printf 'Element not found: Pin Session\\n'
                exit 1
            fi
            printf 'COMPLETED\\n'
            exit 0
            STUB
            chmod +x maestro-cli/maestro/bin/maestro
            exit 0
            """,
        )
        add_executable(
            "java",
            """#!/usr/bin/env bash
            if [[ "$*" == *"JourneyVerifierKt"* ]]; then
                exit 0
            fi
            printf '%s\\n' "$$" >> "$GATEWAY_PID_FILE"
            printf '%s\\n' 'journey-gateway-endpoint=https://127.0.0.1:18443'
            exec sleep 300
            """,
        )
        environment = {
            "PATH": f"{workspace}{os.pathsep}{os.environ['PATH']}",
            "GITHUB_WORKSPACE": str(workspace),
            "GATEWAY_PID_FILE": str(gateway_pid_file),
            "TELEMETRY_PID_FILE": str(workspace / "telemetry.pids"),
            "CURL_CALLS_FILE": str(workspace / "curl.calls"),
            "HOME": str(workspace),
            "MAESTRO_CLI_VERSION": "test",
            "CAPABILITIES_BODY": json.dumps(capabilities),
            "MAESTRO_COUNT_DIR": str(count_dir),
            "MAESTRO_FAIL_JOURNEY": fail_journey,
            "MAESTRO_FAIL_TIMES": str(fail_times),
            "ADB_ROOT_COUNT": str(workspace / "adb-root.count"),
            "ADB_ROOT_MARKER": str(workspace / "adb-root.marker"),
            "ADB_CALLS_FILE": str(workspace / "adb.calls"),
        }
        return environment, count_dir

    def test_journey_runner_retries_a_failed_journey_once_and_keeps_both_attempts(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        expected_attempts = sum(journey_attempts(journey) for journey in journeys)
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, JOURNEY_RETRY_TARGET, 1)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh")],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertIn(f"Maestro journey failed on attempt 1: {JOURNEY_RETRY_TARGET}", result.stdout)
            self.assertEqual(1, result.stdout.count("Maestro journey failed on attempt 1:"))
            self.assertIn("All deterministic journeys passed.", result.stdout)
            self.assertEqual(str(journey_attempts(JOURNEY_RETRY_TARGET)), (count_dir / JOURNEY_RETRY_TARGET).read_text().strip())
            self.assertEqual(str(journey_attempts(journeys[0])), (count_dir / journeys[0]).read_text().strip())
            self.assertEqual(expected_attempts, sum(int((count_dir / name).read_text().strip()) for name in sorted(p.name for p in count_dir.iterdir())))
            curl_calls = (workspace / "curl.calls").read_text().splitlines()
            self.assertEqual(expected_attempts, len([call for call in curl_calls if "/health" in call]))
            self.assertEqual(expected_attempts, len([call for call in curl_calls if "/v1/capabilities" in call]))
            evidence_dir = workspace / "artifacts/journey-evidence"
            self.assertIn("Element not found: Pin Session", (evidence_dir / "session-lifecycle-maestro-attempt1.log").read_text())
            self.assertIn("COMPLETED", (evidence_dir / "session-lifecycle-maestro.log").read_text())
            self.assertTrue((evidence_dir / "session-lifecycle-maestro-tests-attempt1").is_dir())
            telemetry = (evidence_dir / "session-lifecycle-telemetry-attempt1.json").read_text().strip()
            self.assertTrue(telemetry.isdigit(), f"attempt 1 telemetry must contain the gateway pid: {telemetry!r}")
            self.assertTrue((evidence_dir / "session-lifecycle-gateway-attempt1.log").is_file())

    def test_journey_runner_fails_the_suite_after_a_second_failed_attempt(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        retried_index = journeys.index(JOURNEY_RETRY_TARGET)
        expected_gateway_runs = sum(journey_attempts(journey) for journey in journeys[: retried_index + 1])
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, JOURNEY_RETRY_TARGET, 99)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh")],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertNotEqual(0, result.returncode)
            self.assertIn(f"Maestro journey failed on attempt 1: {JOURNEY_RETRY_TARGET}", result.stdout)
            self.assertIn(f"Maestro journey failed on both attempts: {JOURNEY_RETRY_TARGET}", result.stdout)
            self.assertNotIn("All deterministic journeys passed.", result.stdout)
            self.assertEqual(str(journey_attempts(JOURNEY_RETRY_TARGET)), (count_dir / JOURNEY_RETRY_TARGET).read_text().strip())
            self.assertFalse((count_dir / journeys[retried_index + 1]).exists())
            curl_calls = (workspace / "curl.calls").read_text().splitlines()
            self.assertEqual(expected_gateway_runs, len([call for call in curl_calls if "/health" in call]))
            self.assertEqual(expected_gateway_runs, len([call for call in curl_calls if "/v1/capabilities" in call]))
            evidence_dir = workspace / "artifacts/journey-evidence"
            self.assertIn("Element not found: Pin Session", (evidence_dir / "session-lifecycle-maestro-attempt1.log").read_text())
            self.assertIn("Element not found: Pin Session", (evidence_dir / "session-lifecycle-maestro.log").read_text())

    def test_journey_runner_does_not_retry_journeys_beyond_the_measured_flow(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, "empty-sessions", 1)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh")],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertNotEqual(0, result.returncode)
            self.assertIn("Maestro journey failed: empty-sessions", result.stdout)
            self.assertNotIn("Maestro journey failed on attempt 1:", result.stdout)
            self.assertNotIn("Maestro journey failed on both attempts:", result.stdout)
            self.assertEqual("1", (count_dir / "empty-sessions").read_text().strip())
            self.assertFalse((count_dir / "session-lifecycle").exists())
            evidence_dir = workspace / "artifacts/journey-evidence"
            self.assertFalse((evidence_dir / "empty-sessions-maestro-attempt1.log").exists())

    def test_journey_runner_shard_selection_partitions_the_pinned_journeys(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        observed = {}
        for shard in range(1, MAESTRO_SHARD_TOTAL + 1):
            with tempfile.TemporaryDirectory() as directory:
                workspace = Path(directory)
                environment, count_dir = self._prepare_journey_runner_fixture(workspace, "none", 0)
                result = subprocess.run(
                    ["bash", str(ROOT / ".github/scripts/journey-run.sh"), str(shard), str(MAESTRO_SHARD_TOTAL)],
                    cwd=workspace,
                    env=environment,
                    capture_output=True,
                    text=True,
                    timeout=120,
                )
                self.assertEqual(0, result.returncode, result.stdout + result.stderr)
                self.assertIn(f"Running deterministic journey shard {shard} of {MAESTRO_SHARD_TOTAL}.", result.stdout)
                self.assertIn("All deterministic journeys passed.", result.stdout)
                observed[shard] = [line.split("Journey: ", 1)[1] for line in result.stdout.splitlines() if line.startswith("Journey: ")]
                self.assertEqual(
                    sorted(set(observed[shard])),
                    sorted(path.name for path in count_dir.iterdir()),
                    "every assigned journey must run exactly once in its shard",
                )
                self.assertTrue(all((count_dir / path.name).read_text().strip() == "1" for path in count_dir.iterdir()))
        expected = {shard: shard_journeys(journeys, shard) for shard in observed}
        for shard in sorted(observed):
            self.assertEqual(expected[shard], observed[shard], f"shard {shard} must run exactly its assigned journeys")
        self.assertEqual(set(journeys), {journey for subset in observed.values() for journey in subset})
        for shard in sorted(observed):
            for other in sorted(observed):
                if shard < other:
                    self.assertFalse(set(observed[shard]) & set(observed[other]), f"shards {shard} and {other} overlap")

    def test_journey_runner_keeps_a_failed_shard_inside_its_own_journeys(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        shard = next(
            candidate
            for candidate in range(1, MAESTRO_SHARD_TOTAL + 1)
            if JOURNEY_RETRY_TARGET in shard_journeys(journeys, candidate)
        )
        assigned = shard_journeys(journeys, shard)
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, JOURNEY_RETRY_TARGET, 99)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh"), str(shard), str(MAESTRO_SHARD_TOTAL)],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertNotEqual(0, result.returncode)
            self.assertIn(f"Running deterministic journey shard {shard} of {MAESTRO_SHARD_TOTAL}.", result.stdout)
            self.assertIn(f"Maestro journey failed on both attempts: {JOURNEY_RETRY_TARGET}", result.stdout)
            self.assertNotIn("All deterministic journeys passed.", result.stdout)
            self.assertEqual(str(JOURNEY_MAX_ATTEMPTS), (count_dir / JOURNEY_RETRY_TARGET).read_text().strip())
            reached = assigned[: assigned.index(JOURNEY_RETRY_TARGET) + 1]
            self.assertEqual(
                sorted(reached),
                sorted(path.name for path in count_dir.iterdir()),
                "a failed shard must stop at its failing journey and never reach a journey outside its assignment",
            )
            evidence_dir = workspace / "artifacts/journey-evidence"
            self.assertIn(
                "Element not found: Pin Session",
                (evidence_dir / f"{JOURNEY_RETRY_TARGET}-maestro-attempt1.log").read_text(),
            )
            self.assertIn(
                "Element not found: Pin Session",
                (evidence_dir / f"{JOURNEY_RETRY_TARGET}-maestro.log").read_text(),
            )
            self.assertTrue((evidence_dir / f"{JOURNEY_RETRY_TARGET}-maestro-tests").is_dir())
            for outside in sorted(set(journeys) - set(assigned)):
                self.assertFalse(
                    any(path.name.startswith(f"{outside}-") for path in evidence_dir.iterdir()),
                    f"shard {shard} must upload no evidence for the unassigned journey {outside}",
                )

    def test_journey_runner_rejects_invalid_shard_selections(self):
        for arguments in (("0", "3"), ("4", "3"), ("x", "3"), ("2",), ("2", "0"), ("", "3")):
            with self.subTest(arguments=arguments):
                with tempfile.TemporaryDirectory() as directory:
                    workspace = Path(directory)
                    environment, _ = self._prepare_journey_runner_fixture(workspace, "none", 0)
                    result = subprocess.run(
                        ["bash", str(ROOT / ".github/scripts/journey-run.sh"), *arguments],
                        cwd=workspace,
                        env=environment,
                        capture_output=True,
                        text=True,
                        timeout=30,
                    )
                    self.assertNotEqual(0, result.returncode)
                    self.assertIn("Invalid shard selection", result.stdout)
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, _ = self._prepare_journey_runner_fixture(workspace, "none", 0)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh"), "2", "99"],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=30,
            )
            self.assertNotEqual(0, result.returncode)
            self.assertIn("Invalid shard selection", result.stdout)
            pinned = len(parse_journeys((ROOT / ".github/scripts/journey-run.sh").read_text()))
            self.assertIn(f"{pinned} pinned journeys", result.stdout)
            self.assertNotIn("Journey:", result.stdout)

    def test_journey_runner_runs_one_selected_flow_against_a_supplied_apk(self):
        selected = "session-list-first"
        self.assertIn(selected, parse_journeys(JOURNEY_RUNNER.read_text()))
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, "none", 0)
            supplied_apk = workspace / "artifacts/signed/app-release.apk"
            supplied_apk.parent.mkdir(parents=True)
            supplied_apk.write_text("fixture-signed-apk")
            result = subprocess.run(
                [
                    "bash",
                    str(ROOT / ".github/scripts/journey-run.sh"),
                    "--flow",
                    selected,
                    "--apk",
                    str(supplied_apk),
                ],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertIn(f"Running the single journey {selected} against {supplied_apk}.", result.stdout)
            self.assertEqual(
                [f"Journey: {selected}"],
                [line for line in result.stdout.splitlines() if line.startswith("Journey: ")],
            )
            self.assertEqual([selected], sorted(path.name for path in count_dir.iterdir()))
            installed = installed_apk_paths(workspace)
            self.assertIn(str(supplied_apk), installed)
            self.assertNotIn(str(workspace / "app/build/outputs/apk/debug/app-debug.apk"), installed)
            curl_calls = (workspace / "curl.calls").read_text().splitlines()
            self.assertEqual(1, len([call for call in curl_calls if "/health" in call]))
            self.assertEqual(1, len([call for call in curl_calls if "/v1/capabilities" in call]))
            evidence_dir = workspace / "artifacts/journey-evidence"
            self.assertTrue((evidence_dir / f"{selected}-maestro.log").is_file())
            self.assertTrue((evidence_dir / f"{selected}-gateway.log").is_file())
            self.assertIn(f"Single journey passed: {selected}.", result.stdout)
            self.assertNotIn("All deterministic journeys passed.", result.stdout)

    def test_journey_runner_keeps_the_full_lane_on_the_default_debug_apk(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, "none", 0)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh")],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertEqual(
                [f"Journey: {journey}" for journey in journeys],
                [line for line in result.stdout.splitlines() if line.startswith("Journey: ")],
            )
            adb_calls = installed_apk_paths(workspace)
            self.assertIn(str(workspace / "app/build/outputs/apk/debug/app-debug.apk"), adb_calls)
            self.assertEqual(sorted(journeys), sorted(path.name for path in count_dir.iterdir()))

    def test_journey_runner_rejects_an_unknown_flow_before_device_work(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, "none", 0)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh"), "--flow", "not-a-journey"],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=30,
            )
            self.assertNotEqual(0, result.returncode)
            self.assertIn("Unknown journey flow: not-a-journey.", result.stdout)
            self.assertIn("Choose one pinned journey", result.stdout)
            self.assertNotIn("Installing the journey test CA", result.stdout)
            self.assertFalse((workspace / "adb.calls").exists())
            self.assertEqual([], sorted(path.name for path in count_dir.iterdir()))

    def test_journey_runner_rejects_a_missing_apk_before_device_work(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, _ = self._prepare_journey_runner_fixture(workspace, "none", 0)
            missing_apk = workspace / "missing/app-release.apk"
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh"), "--apk", str(missing_apk)],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=30,
            )
            self.assertNotEqual(0, result.returncode)
            self.assertIn(f"The APK to install is missing: {missing_apk}.", result.stdout)
            self.assertNotIn("Installing the journey test CA", result.stdout)
            self.assertFalse((workspace / "adb.calls").exists())

    def test_journey_runner_runs_one_named_flow_on_the_default_debug_apk(self):
        selected = "session-list-first"
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, "none", 0)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh"), "--flow", selected],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertEqual([selected], sorted(path.name for path in count_dir.iterdir()))
            self.assertIn(str(workspace / "app/build/outputs/apk/debug/app-debug.apk"), installed_apk_paths(workspace))
            self.assertIn(f"Single journey passed: {selected}.", result.stdout)

    def test_journey_runner_accepts_a_supplied_apk_for_the_full_lane(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, count_dir = self._prepare_journey_runner_fixture(workspace, "none", 0)
            supplied_apk = workspace / "artifacts/signed/app-release.apk"
            supplied_apk.parent.mkdir(parents=True)
            supplied_apk.write_text("fixture-signed-apk")
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh"), "--apk", str(supplied_apk)],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=120,
            )
            self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            self.assertEqual(
                [f"Journey: {journey}" for journey in journeys],
                [line for line in result.stdout.splitlines() if line.startswith("Journey: ")],
            )
            self.assertIn(str(supplied_apk), installed_apk_paths(workspace))
            self.assertEqual(sorted(journeys), sorted(path.name for path in count_dir.iterdir()))
            self.assertIn("All deterministic journeys passed.", result.stdout)

    def test_journey_runner_rejects_empty_option_values_before_device_work(self):
        cases = (
            (("--flow", ""), "--flow requires a non-empty journey name."),
            (("--apk", ""), "--apk requires a non-empty APK path."),
        )
        for arguments, message in cases:
            with self.subTest(arguments=arguments):
                with tempfile.TemporaryDirectory() as directory:
                    workspace = Path(directory)
                    environment, count_dir = self._prepare_journey_runner_fixture(workspace, "none", 0)
                    result = subprocess.run(
                        ["bash", str(ROOT / ".github/scripts/journey-run.sh"), *arguments],
                        cwd=workspace,
                        env=environment,
                        capture_output=True,
                        text=True,
                        timeout=30,
                    )
                    self.assertNotEqual(0, result.returncode)
                    self.assertIn(message, result.stdout)
                    self.assertNotIn("Installing the journey test CA", result.stdout)
                    self.assertFalse((workspace / "adb.calls").exists())
                    self.assertEqual([], sorted(path.name for path in count_dir.iterdir()))

    def test_journey_runner_rejects_a_flow_selection_combined_with_a_shard(self):
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            environment, _ = self._prepare_journey_runner_fixture(workspace, "none", 0)
            result = subprocess.run(
                ["bash", str(ROOT / ".github/scripts/journey-run.sh"), "--flow", "connection", "1", "3"],
                cwd=workspace,
                env=environment,
                capture_output=True,
                text=True,
                timeout=30,
            )
            self.assertNotEqual(0, result.returncode)
            self.assertIn("A single flow selection cannot be combined with a shard selection.", result.stdout)
            self.assertFalse((workspace / "adb.calls").exists())

    def test_journey_retry_evidence_uploads_for_recovered_runs(self):
        workflow = WORKFLOW.read_text()
        for shard in range(1, MAESTRO_SHARD_TOTAL + 1):
            job = maestro_shard_block(workflow, shard)
            redaction = job.split("      - name: Redact retried journey evidence\n", 1)[1].split("\n      - name:", 1)[0]
            self.assertIn("        id: redact_retried_journey_evidence", redaction)
            self.assertIn(
                "if: ${{ always() && steps.journeys.outcome == 'success' && hashFiles('artifacts/journey-evidence/*-attempt1*') != '' }}",
                redaction,
            )
            self.assertIn("redact-test-reports.py", redaction)
            upload = job.split("      - name: Upload retried journey evidence\n", 1)[1].split("\n      - name:", 1)[0]
            self.assertIn("if: ${{ always() && steps.redact_retried_journey_evidence.outcome == 'success' }}", upload)
            self.assertIn("uses: actions/upload-artifact@v4", upload)
            self.assertIn(f"name: journey-retry-evidence-shard-{shard}-" + "${{ github.run_id }}-${{ github.run_attempt }}", upload)
            self.assertLess(job.index("Redact retried journey evidence"), job.index("Upload retried journey evidence"))

    def test_journey_runner_bounds_the_platform_flake_retry_to_one_extra_attempt(self):
        runner = (ROOT / ".github/scripts/journey-run.sh").read_text()
        self.assertIn("Maestro journey failed on attempt 1:", runner)
        self.assertIn("Maestro journey failed on both attempts:", runner)
        self.assertIn("-maestro-attempt1.log", runner)
        self.assertIn("journey_attempt", runner)
        self.assertIn('"$journey" = "session-lifecycle"', runner)
        self.assertEqual(1, runner.count('test --no-reinstall-driver "$flow_dir/$journey.yaml"'))

    def test_journey_attempt_rule_bounds_the_retried_journey_to_two_attempts(self):
        self.assertEqual(2, journey_attempts(JOURNEY_RETRY_TARGET))
        self.assertEqual(1, journey_attempts(JOURNEY_RETRY_TARGET, max_attempts=1))

    def test_journey_attempt_rule_leaves_every_other_journey_at_one_attempt(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        others = [journey for journey in journeys if journey != JOURNEY_RETRY_TARGET]
        self.assertTrue(others)
        self.assertEqual([1] * len(others), [journey_attempts(journey) for journey in others])

    def test_parse_journeys_extracts_the_runner_array_without_duplicates(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        self.assertEqual(44, len(journeys))
        self.assertEqual(len(journeys), len(set(journeys)))
        self.assertEqual(1, journeys.count(JOURNEY_RETRY_TARGET))

    def test_journey_runner_pins_the_multi_profile_switch_journey(self):
        journeys = parse_journeys(JOURNEY_RUNNER.read_text())
        self.assertIn("multi-profile-switch", journeys)
        scenario = json.loads((ROOT / "fixtures/mercurio/journey/scenarios/multi-profile-switch.json").read_text())
        self.assertEqual("synthetic-token-default", scenario["require_bearer_credential"])
        self.assertEqual(["beta"], [profile["name"] for profile in scenario["profiles"]])
        self.assertEqual("synthetic-token-beta", scenario["profiles"][0]["bearer_credential"])
        self.assertTrue((ROOT / "fixtures/mercurio/journey/flows/multi-profile-switch.yaml").is_file())

    def test_shared_report_redaction_preserves_errors_and_rejects_binary_input(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            report = root / "test.xml"
            report.write_text('<failure>Expected 1 but was 2. token=fixture-sensitive-value https://fixture.invalid/path</failure>')
            maestro_log = root / "maestro.log"
            maestro_log.write_text("Input text: hidden-value-to-redact ... COMPLETED\n")
            commands = root / "commands.json"
            commands.write_text(json.dumps([{"command": {"inputTextCommand": {"text": "hidden-value-to-redact"}}}]))
            command = ["python3", str(ROOT / ".github/scripts/redact-test-reports.py"), directory, "*.xml", "*.log", "*.json"]
            result = subprocess.run(command, capture_output=True, timeout=10)
            self.assertEqual(0, result.returncode, result.stderr)
            content = report.read_text()
            self.assertIn("Expected 1 but was 2", content)
            self.assertNotIn("fixture-sensitive-value", content)
            self.assertNotIn("fixture.invalid", content)
            self.assertIn("Input text: [REDACTED]", maestro_log.read_text())
            self.assertFalse("hidden-value-to-redact" in maestro_log.read_text(), "Maestro input remains in the log.")
            self.assertFalse("hidden-value-to-redact" in commands.read_text(), "Maestro input remains in commands.json.")
            report.write_bytes(b"unsafe\x00report")
            result = subprocess.run(command, capture_output=True, timeout=10)
            self.assertNotEqual(0, result.returncode)

    def test_nightly_jvm_failure_publishes_without_android_failure_or_artifacts(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            fake_gh = root / "gh"
            fake_gh.write_text('''#!/usr/bin/env python3
import json, sys, os
from pathlib import Path
args = sys.argv[1:]
state = Path("issue.json")
if "--method" in args:
    payload = json.loads(Path(args[args.index("--input") + 1]).read_text())
    issue = {**payload, "number": 60, "html_url": "https://github.com/example/client/issues/60",
             "state": "open", "labels": [{"name": n} for n in payload["labels"]]}
    state.write_text(json.dumps(issue))
    with Path("writes").open("a") as output:
        output.write(args[args.index("--method") + 1] + "\\n")
    print(json.dumps(issue))
elif any("/artifacts?" in arg for arg in args):
    print(os.environ.get("FIXTURE_ARTIFACTS", '[{"artifacts": []}]'))
elif any("/issues?" in arg for arg in args):
    print(json.dumps([[json.loads(state.read_text())] if state.exists() else []]))
elif args[-1].endswith("/issues/60"):
    print(state.read_text())
else:
    raise SystemExit("Unexpected fixture API request: " + repr(args))
''')
            fake_gh.chmod(0o755)
            env = {**os.environ, "PATH": directory + os.pathsep + os.environ["PATH"],
                   "GH_TOKEN": "fixture-not-a-credential", "GITHUB_REPOSITORY": "example/client",
                   "GITHUB_SERVER_URL": "https://github.com", "GITHUB_RUN_ID": "123",
                   "GITHUB_RUN_ATTEMPT": "1", "GITHUB_SHA": "a" * 40,
                   "TEST_JOB_RESULTS": json.dumps({"unit_tests": "failure", "compose_test": "success",
                                                   "coverage_mutation": "success",
                                                   "api24_instrumentation": "success",
                                                   "maestro_journeys": "success"})}
            command = ["bash", str(ROOT / ".github/scripts/create-nightly-failure-issue.sh")]
            for attempt in ("1", "2"):
                env["GITHUB_RUN_ATTEMPT"] = attempt
                result = subprocess.run(command, cwd=root, env=env, capture_output=True, text=True, timeout=30)
                self.assertEqual(0, result.returncode, result.stdout + result.stderr)
                issue = json.loads((root / "issue.json").read_text())
                self.assertIn("unit-tests", issue["body"])
                self.assertIn("Not uploaded", issue["body"])
                self.assertIn(f"Attempt: `{attempt}`", issue["body"])
            self.assertEqual(["POST", "PATCH"], (root / "writes").read_text().splitlines())
            env["TEST_JOB_RESULTS"] = json.dumps(dict.fromkeys(
                ("unit_tests", "compose_test", "api24_instrumentation", "maestro_journeys",
                 "coverage_mutation"), "success"))
            result = subprocess.run(command, cwd=root, env=env, capture_output=True, timeout=30)
            self.assertNotEqual(0, result.returncode)
            self.assertEqual(["POST", "PATCH"], (root / "writes").read_text().splitlines())
            for failed_job in ("unit_tests", "compose_test", "api24_instrumentation", "maestro_journeys",
                               "coverage_mutation"):
                for outcome in ("failure", "cancelled", "skipped"):
                    with self.subTest(job=failed_job, outcome=outcome):
                        results = dict.fromkeys(("unit_tests", "compose_test", "api24_instrumentation",
                                                 "maestro_journeys", "coverage_mutation"), "success")
                        results[failed_job] = outcome
                        env["TEST_JOB_RESULTS"] = json.dumps(results)
                        env["FIXTURE_ARTIFACTS"] = json.dumps([{"artifacts": [
                            {"name": "jvm-test-reports-123-2", "expired": False, "id": 99},
                            {"name": "jvm-test-reports-123-1", "expired": False, "id": 98},
                            {"name": "compose-test-reports-123-2", "expired": True, "id": 97},
                            {"name": "untrusted-title", "expired": False, "id": 96},
                        ]}])
                        result = subprocess.run(command, cwd=root, env=env, capture_output=True, text=True, timeout=30)
                        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
                        issue = json.loads((root / "issue.json").read_text())
                        self.assertIn("/actions/runs/123/artifacts/99", issue["body"])
                        for excluded_id in (98, 97, 96):
                            self.assertNotIn(f"/artifacts/{excluded_id}", issue["body"])

    def test_android_redaction_uses_remaining_budget_and_preserves_timeout(self):
        prefix = (ROOT / ".github/scripts/android-test-evidence.sh").read_text().split("redact_evidence() {", 1)[0]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            script = root / "redaction-timeout.sh"
            script.write_text(prefix + '''
# Record timeout allocation without delaying this contract test.
timeout() { printf '%s\\n' "$3" >> timeouts; return "${FIXTURE_STATUS:-0}"; }
redact_file "$runner_output"
cleanup_deadline_seconds=$((SECONDS + 11))
redact_file "$runner_output"
run_cleanup_command true
[[ "$cleanup_timeout_seconds" == 5 ]]
FIXTURE_STATUS=124
status=0
redact_file "$runner_output" || status=$?
[[ "$status" == 124 ]]
SECONDS=100
cleanup_deadline_seconds=99
status=0
redact_file "$runner_output" || status=$?
[[ "$status" == 124 ]]
''')
            result = subprocess.run(["bash", str(script)], cwd=root,
                                    env={**os.environ, "GITHUB_WORKSPACE": directory},
                                    capture_output=True, text=True, timeout=10)
            self.assertEqual(0, result.returncode, result.stderr)
            limits = (root / "timeouts").read_text().splitlines()
            self.assertEqual(4, len(limits), "Expired deadline must not start redaction")
            self.assertEqual("60s", limits[0])
            for limit in (limits[1], limits[3]):
                self.assertGreater(int(limit[:-1]), 5)
                self.assertLessEqual(int(limit[:-1]), 11)
            self.assertEqual("5s", limits[2])

    def test_android_wrapper_runs_only_instrumentation_and_preserves_failure(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "gradlew").write_text('#!/bin/bash\nprintf "%s\\n" "$*" >> commands\nexit 17\n')
            (root / "adb").write_text('#!/bin/bash\nexit 0\n')
            for command in ("gradlew", "adb"):
                (root / command).chmod(0o755)
            env = {**os.environ, "GITHUB_WORKSPACE": directory,
                   "PATH": directory + os.pathsep + os.environ["PATH"]}
            result = subprocess.run(["bash", str(ROOT / ".github/scripts/android-test-evidence.sh")],
                                    cwd=root, env=env, capture_output=True, timeout=90)
            self.assertEqual(17, result.returncode)
            self.assertEqual([":app:verifyConnectedAndroidTests --no-daemon --console=plain --info"],
                             (root / "commands").read_text().splitlines())

    def test_aggregate_rejects_every_unsuccessful_required_job(self):
        block = WORKFLOW.read_text().split(
            "      - name: Verify declared checks and results", 1
        )[1].split("        run: |\n", 1)[1]
        script = textwrap.dedent(block)
        required = [
            "FORMATTING", "STATIC_ANALYSIS", "DETEKT", "UNIT_TESTS",
            "FIXTURE_DESCRIPTOR",
            "FIXTURE_LIFECYCLE", "FIXTURE_CONTRACT", "ANDROID_BUILD",
            "ARCHITECTURE_CHECK", "COVERAGE_MUTATION", "COMPOSE_TEST",
            "BUILDSRC_CONTRACTS", "CONFORMANCE", "COMMIT_MESSAGE", "DRAFT_VALIDATION",
            "FORK_GUARD", "API24_INSTRUMENTATION", "MAESTRO_JOURNEYS", "UI_PATHS",
        ]
        for event in ("pull_request", "push", "schedule", "workflow_dispatch"):
            expected = {job: "success" for job in required}
            if event == "pull_request":
                expected["API24_INSTRUMENTATION"] = "skipped"
                expected["MAESTRO_JOURNEYS"] = "skipped"
                expected["BUILDSRC_CONTRACTS"] = "skipped"
                expected["COVERAGE_MUTATION"] = "skipped"
            else:
                for job in ("COMMIT_MESSAGE", "DRAFT_VALIDATION", "FORK_GUARD"):
                    expected[job] = "skipped"
                if event == "push":
                    expected["API24_INSTRUMENTATION"] = "skipped"
                    expected["MAESTRO_JOURNEYS"] = "skipped"
                    expected["BUILDSRC_CONTRACTS"] = "skipped"
                else:
                    expected["UI_PATHS"] = "skipped"
            env = {**os.environ, **{f"{job}_RESULT": outcome for job, outcome in expected.items()}}
            env["EVENT_NAME"] = event
            if event == "pull_request":
                env["EVENT_BASE_REF"] = "main"
                env["EVENT_FORK"] = "false"
                env["EVENT_DRAFT"] = "false"
                env["EVENT_LABELS"] = "[]"
            if event in ("pull_request", "push"):
                env["UI_PATHS_CHANGED"] = "false"
                env["DOCS_ONLY_CHANGED"] = "false"
                env["DEPENDENCY_ONLY_CHANGED"] = "false"
                env["CI_FILES_CHANGED"] = "false"
                env["BUILD_LOGIC_CHANGED"] = "false"
            result = subprocess.run(["bash", "-c", script], cwd=ROOT, env=env,
                                    capture_output=True, text=True, timeout=10)
            self.assertEqual(0, result.returncode, result.stderr)
            for job in required:
                for outcome in ("success", "failure", "cancelled", "skipped", ""):
                    if outcome == expected[job]:
                        continue
                    with self.subTest(event=event, job=job, outcome=outcome):
                        failed_env = {**env, f"{job}_RESULT": outcome}
                        result = subprocess.run(["bash", "-c", script], cwd=ROOT,
                                                env=failed_env, capture_output=True, timeout=10)
                        self.assertNotEqual(0, result.returncode)

    def test_aggregate_routes_dependency_buildsrc_and_ci_pull_requests(self):
        block = WORKFLOW.read_text().split(
            "      - name: Verify declared checks and results", 1
        )[1].split("        run: |\n", 1)[1]
        script = textwrap.dedent(block)
        core = [
            "FORMATTING", "STATIC_ANALYSIS", "DETEKT", "UNIT_TESTS", "FIXTURE_DESCRIPTOR",
            "FIXTURE_LIFECYCLE", "FIXTURE_CONTRACT", "ANDROID_BUILD",
            "ARCHITECTURE_CHECK", "COMPOSE_TEST",
        ]
        base = {
            **os.environ,
            **{f"{job}_RESULT": "success" for job in core},
            "EVENT_NAME": "pull_request",
            "EVENT_BASE_REF": "main",
            "EVENT_FORK": "false",
            "EVENT_DRAFT": "false",
            "EVENT_LABELS": "[]",
            "FORK_GUARD_RESULT": "success",
            "DRAFT_VALIDATION_RESULT": "success",
            "COMMIT_MESSAGE_RESULT": "success",
            "UI_PATHS_RESULT": "success",
            "UI_PATHS_CHANGED": "false",
            "DOCS_ONLY_CHANGED": "false",
            "DEPENDENCY_ONLY_CHANGED": "false",
            "CI_FILES_CHANGED": "false",
            "BUILD_LOGIC_CHANGED": "false",
            "COVERAGE_MUTATION_RESULT": "skipped",
            "BUILDSRC_CONTRACTS_RESULT": "skipped",
            "API24_INSTRUMENTATION_RESULT": "skipped",
            "MAESTRO_JOURNEYS_RESULT": "skipped",
            "CONFORMANCE_RESULT": "success",
        }

        def run(env):
            return subprocess.run(["bash", "-c", script], cwd=ROOT, env=env,
                                  capture_output=True, text=True, timeout=10)

        dependency_only = {**base, "DEPENDENCY_ONLY_CHANGED": "true", "COVERAGE_MUTATION_RESULT": "skipped"}
        self.assertEqual(0, run(dependency_only).returncode,
                         "a dependency-only head must skip the coverage and contracts lanes while the remaining lanes run")
        for job, drifted in (
            ("COVERAGE_MUTATION_RESULT", "success"),
            ("BUILDSRC_CONTRACTS_RESULT", "success"),
            ("FORMATTING_RESULT", "skipped"),
            ("UNIT_TESTS_RESULT", "failure"),
        ):
            with self.subTest(routing="dependency-only drift", job=job, outcome=drifted):
                self.assertNotEqual(0, run({**dependency_only, job: drifted}).returncode)
        build_src = {**base, "BUILD_LOGIC_CHANGED": "true", "BUILDSRC_CONTRACTS_RESULT": "success"}
        self.assertEqual(0, run(build_src).returncode,
                         "a buildSrc head must run the self-test contracts job")
        with self.subTest(routing="buildSrc drift", outcome="contracts skipped"):
            self.assertNotEqual(0, run({**build_src, "BUILDSRC_CONTRACTS_RESULT": "skipped"}).returncode)
        with self.subTest(routing="buildSrc drift", outcome="coverage ran on a pull request"):
            self.assertNotEqual(0, run({**build_src, "COVERAGE_MUTATION_RESULT": "success"}).returncode)
        ci_files = {**base, "CI_FILES_CHANGED": "true", "BUILDSRC_CONTRACTS_RESULT": "success"}
        self.assertEqual(0, run(ci_files).returncode,
                         "a .github head must run the full gate including the contracts job")
        with self.subTest(routing=".github drift", outcome="contracts skipped"):
            self.assertNotEqual(0, run({**ci_files, "BUILDSRC_CONTRACTS_RESULT": "skipped"}).returncode)
        labeled_dependency_only = {
            **dependency_only,
            "EVENT_LABELS": '["run-maestro"]',
            "API24_INSTRUMENTATION_RESULT": "success",
            "MAESTRO_JOURNEYS_RESULT": "success",
            "COVERAGE_MUTATION_RESULT": "skipped",
        }
        self.assertEqual(0, run(labeled_dependency_only).returncode,
                         "the run-maestro label must keep the emulator lanes over a dependency-only head, and never revive coverage on a pull request")
        with self.subTest(routing="run-maestro drift", outcome="contracts success on a dependency-only head"):
            self.assertNotEqual(0, run({**labeled_dependency_only, "BUILDSRC_CONTRACTS_RESULT": "success"}).returncode)
        for decision, value in (
            ("DEPENDENCY_ONLY_CHANGED", ""),
            ("DEPENDENCY_ONLY_CHANGED", "TRUE"),
            ("CI_FILES_CHANGED", "yes"),
            ("BUILD_LOGIC_CHANGED", "1"),
        ):
            with self.subTest(routing="unreadable decision", decision=decision, value=value):
                self.assertNotEqual(0, run({**base, decision: value}).returncode)

    def test_aggregate_routes_app_only_and_control_plane_main_pushes(self):
        block = WORKFLOW.read_text().split(
            "      - name: Verify declared checks and results", 1
        )[1].split("        run: |\n", 1)[1]
        script = textwrap.dedent(block)
        core = [
            "FORMATTING", "STATIC_ANALYSIS", "DETEKT", "UNIT_TESTS", "FIXTURE_DESCRIPTOR",
            "FIXTURE_LIFECYCLE", "FIXTURE_CONTRACT", "ANDROID_BUILD",
            "ARCHITECTURE_CHECK", "COMPOSE_TEST", "CONFORMANCE",
        ]
        base = {
            **os.environ,
            **{f"{job}_RESULT": "success" for job in core},
            "EVENT_NAME": "push",
            "COMMIT_MESSAGE_RESULT": "skipped",
            "DRAFT_VALIDATION_RESULT": "skipped",
            "FORK_GUARD_RESULT": "skipped",
            "UI_PATHS_RESULT": "success",
            "UI_PATHS_CHANGED": "false",
            "DOCS_ONLY_CHANGED": "false",
            "DEPENDENCY_ONLY_CHANGED": "false",
            "COVERAGE_MUTATION_RESULT": "success",
            "API24_INSTRUMENTATION_RESULT": "skipped",
            "MAESTRO_JOURNEYS_RESULT": "skipped",
        }
        app_only = {
            **base,
            "CI_FILES_CHANGED": "false",
            "BUILD_LOGIC_CHANGED": "false",
            "BUILDSRC_CONTRACTS_RESULT": "skipped",
        }
        control_plane = {
            **base,
            "CI_FILES_CHANGED": "true",
            "BUILD_LOGIC_CHANGED": "false",
            "BUILDSRC_CONTRACTS_RESULT": "success",
        }
        build_logic = {
            **base,
            "CI_FILES_CHANGED": "false",
            "BUILD_LOGIC_CHANGED": "true",
            "BUILDSRC_CONTRACTS_RESULT": "success",
        }

        def run(env):
            return subprocess.run(["bash", "-c", script], cwd=ROOT, env=env,
                                  capture_output=True, text=True, timeout=10)

        for name, env in (("app-only", app_only), ("control-plane", control_plane), ("build-logic", build_logic)):
            with self.subTest(push=name):
                result = run(env)
                self.assertEqual(0, result.returncode, result.stderr)
        for name, env, drift in (
            ("app-only", app_only, {"BUILDSRC_CONTRACTS_RESULT": "success"}),
            ("app-only", app_only, {"CI_FILES_CHANGED": "true"}),
            ("control-plane", control_plane, {"BUILDSRC_CONTRACTS_RESULT": "skipped"}),
            ("build-logic", build_logic, {"BUILDSRC_CONTRACTS_RESULT": "skipped"}),
            ("control-plane", control_plane, {"CI_FILES_CHANGED": "yes"}),
            ("build-logic", build_logic, {"BUILD_LOGIC_CHANGED": ""}),
            ("app-only", app_only, {"UI_PATHS_RESULT": "skipped"}),
            ("app-only", app_only, {"API24_INSTRUMENTATION_RESULT": "success"}),
        ):
            with self.subTest(push=name, drift=drift):
                self.assertNotEqual(0, run({**env, **drift}).returncode)

    def test_aggregate_routes_draft_ready_and_external_fork_pull_requests(self):
        block = WORKFLOW.read_text().split(
            "      - name: Verify declared checks and results", 1
        )[1].split("        run: |\n", 1)[1]
        script = textwrap.dedent(block)
        required = [
            "FORMATTING", "STATIC_ANALYSIS", "DETEKT", "UNIT_TESTS", "FIXTURE_DESCRIPTOR",
            "FIXTURE_LIFECYCLE", "FIXTURE_CONTRACT", "ANDROID_BUILD",
            "ARCHITECTURE_CHECK", "COMPOSE_TEST", "CONFORMANCE",
        ]
        heavy = {f"{job}_RESULT": "success" for job in required}
        base = {
            **os.environ,
            **heavy,
            "EVENT_NAME": "pull_request",
            "EVENT_BASE_REF": "main",
            "FORK_GUARD_RESULT": "success",
            "UI_PATHS_RESULT": "success",
            "UI_PATHS_CHANGED": "false",
            "DOCS_ONLY_CHANGED": "false",
            "DEPENDENCY_ONLY_CHANGED": "false",
            "CI_FILES_CHANGED": "false",
            "BUILD_LOGIC_CHANGED": "false",
            "BUILDSRC_CONTRACTS_RESULT": "skipped",
            "COVERAGE_MUTATION_RESULT": "skipped",
            "API24_INSTRUMENTATION_RESULT": "skipped",
            "MAESTRO_JOURNEYS_RESULT": "skipped",
        }
        draft = {**base, "EVENT_DRAFT": "true", "EVENT_FORK": "false",
                 "DRAFT_VALIDATION_RESULT": "success", "COMMIT_MESSAGE_RESULT": "skipped",
                 **{f"{job}_RESULT": "skipped" for job in required}}
        fork = {**base, "EVENT_DRAFT": "false", "EVENT_FORK": "true",
                "DRAFT_VALIDATION_RESULT": "skipped", "COMMIT_MESSAGE_RESULT": "skipped",
                **{f"{job}_RESULT": "skipped" for job in required}}
        ready = {**base, "EVENT_DRAFT": "false", "EVENT_FORK": "false",
                 "DRAFT_VALIDATION_RESULT": "success", "COMMIT_MESSAGE_RESULT": "success"}
        scenarios = {
            "draft": draft,
            "external fork": fork,
            "ready": ready,
        }
        for name, env in scenarios.items():
            with self.subTest(mode=name):
                result = subprocess.run(["bash", "-c", script], cwd=ROOT, env=env,
                                        capture_output=True, text=True, timeout=10)
                if name == "external fork":
                    self.assertNotEqual(0, result.returncode)
                    self.assertIn("the complete gate did not run", result.stderr)
                else:
                    self.assertEqual(0, result.returncode, result.stderr)
        for name, env in scenarios.items():
            with self.subTest(mode=name, drifted="heavy job ran"):
                drifted = {**env, "FORMATTING_RESULT": "success"}
                result = subprocess.run(["bash", "-c", script], cwd=ROOT, env=drifted,
                                        capture_output=True, timeout=10)
                if name == "ready":
                    self.assertEqual(0, result.returncode)
                else:
                    self.assertNotEqual(0, result.returncode)
        with self.subTest(drifted="lightweight validation ran on a ready pull request"):
            result = subprocess.run(["bash", "-c", script], cwd=ROOT,
                                    env={**ready, "DRAFT_VALIDATION_RESULT": "skipped"},
                                    capture_output=True, timeout=10)
            self.assertNotEqual(0, result.returncode)
        with self.subTest(drifted="pull request targets another branch"):
            result = subprocess.run(["bash", "-c", script], cwd=ROOT,
                                    env={**ready, "EVENT_BASE_REF": "release"},
                                    capture_output=True, timeout=10)
            self.assertNotEqual(0, result.returncode)
        with self.subTest(drifted="fork guard did not run"):
            result = subprocess.run(["bash", "-c", script], cwd=ROOT,
                                    env={**ready, "FORK_GUARD_RESULT": "skipped"},
                                    capture_output=True, timeout=10)
            self.assertNotEqual(0, result.returncode)

    def test_aggregate_routes_a_docs_only_pull_request(self):
        block = WORKFLOW.read_text().split(
            "      - name: Verify declared checks and results", 1
        )[1].split("        run: |\n", 1)[1]
        script = textwrap.dedent(block)
        core = [
            "FORMATTING", "STATIC_ANALYSIS", "DETEKT", "UNIT_TESTS", "FIXTURE_DESCRIPTOR",
            "FIXTURE_LIFECYCLE", "FIXTURE_CONTRACT", "ANDROID_BUILD",
            "ARCHITECTURE_CHECK", "COMPOSE_TEST", "CONFORMANCE",
        ]
        ready = {
            **os.environ,
            "EVENT_NAME": "pull_request",
            "EVENT_BASE_REF": "main",
            "EVENT_FORK": "false",
            "EVENT_DRAFT": "false",
            "EVENT_LABELS": "[]",
            "FORK_GUARD_RESULT": "success",
            "UI_PATHS_RESULT": "success",
            "UI_PATHS_CHANGED": "false",
            "DOCS_ONLY_CHANGED": "false",
            "DEPENDENCY_ONLY_CHANGED": "false",
            "CI_FILES_CHANGED": "false",
            "BUILD_LOGIC_CHANGED": "false",
            "DRAFT_VALIDATION_RESULT": "success",
            "COMMIT_MESSAGE_RESULT": "success",
            "BUILDSRC_CONTRACTS_RESULT": "skipped",
            "COVERAGE_MUTATION_RESULT": "skipped",
            "API24_INSTRUMENTATION_RESULT": "skipped",
            "MAESTRO_JOURNEYS_RESULT": "skipped",
            **{f"{job}_RESULT": "success" for job in core},
        }
        docs_only = {
            **ready,
            "DOCS_ONLY_CHANGED": "true",
            **{f"{job}_RESULT": "skipped" for job in core if job != "CONFORMANCE"},
            "CONFORMANCE_RESULT": "success",
        }
        scenarios = {
            "documentation head": (docs_only, 0),
            "code head": ({**ready, "DOCS_ONLY_CHANGED": "false"}, 0),
            "unreadable decision": ({**ready, "DOCS_ONLY_CHANGED": "TRUE"}, 1),
            "missing decision": ({**ready, "DOCS_ONLY_CHANGED": ""}, 1),
            "drifted heavy lane ran": ({**docs_only, "FORMATTING_RESULT": "success"}, 1),
            "drifted heavy lane failed": ({**docs_only, "DETEKT_RESULT": "failure"}, 1),
            "drifted emulator lane ran": ({**docs_only, "API24_INSTRUMENTATION_RESULT": "success"}, 1),
        }
        for name, (env, expected) in scenarios.items():
            with self.subTest(mode=name):
                result = subprocess.run(["bash", "-c", script], cwd=ROOT, env=env,
                                        capture_output=True, text=True, timeout=10)
                self.assertEqual(expected, result.returncode, result.stderr)
        for name, env in (("code head", {**ready, "DOCS_ONLY_CHANGED": "false"}),):
            with self.subTest(mode=name, drifted="heavy lane skipped"):
                result = subprocess.run(["bash", "-c", script], cwd=ROOT,
                                        env={**env, "FORMATTING_RESULT": "skipped"},
                                        capture_output=True, timeout=10)
                self.assertNotEqual(0, result.returncode)

    def test_aggregate_keeps_the_run_maestro_label_over_a_docs_only_head(self):
        block = WORKFLOW.read_text().split(
            "      - name: Verify declared checks and results", 1
        )[1].split("        run: |\n", 1)[1]
        script = textwrap.dedent(block)
        core = [
            "FORMATTING", "STATIC_ANALYSIS", "DETEKT", "UNIT_TESTS", "FIXTURE_DESCRIPTOR",
            "FIXTURE_LIFECYCLE", "FIXTURE_CONTRACT", "ANDROID_BUILD",
            "ARCHITECTURE_CHECK", "COMPOSE_TEST", "CONFORMANCE",
        ]
        labeled_docs_only = {
            **os.environ,
            "EVENT_NAME": "pull_request",
            "EVENT_BASE_REF": "main",
            "EVENT_FORK": "false",
            "EVENT_DRAFT": "false",
            "EVENT_LABELS": '["ready-for-agent", "run-maestro"]',
            "DOCS_ONLY_CHANGED": "true",
            "DEPENDENCY_ONLY_CHANGED": "false",
            "CI_FILES_CHANGED": "false",
            "BUILD_LOGIC_CHANGED": "false",
            "FORK_GUARD_RESULT": "success",
            "UI_PATHS_RESULT": "success",
            "UI_PATHS_CHANGED": "false",
            "DRAFT_VALIDATION_RESULT": "success",
            "COMMIT_MESSAGE_RESULT": "success",
            "BUILDSRC_CONTRACTS_RESULT": "skipped",
            "COVERAGE_MUTATION_RESULT": "skipped",
            "API24_INSTRUMENTATION_RESULT": "success",
            "MAESTRO_JOURNEYS_RESULT": "success",
            **{f"{job}_RESULT": "success" for job in core},
        }

        def run(env):
            return subprocess.run(["bash", "-c", script], cwd=ROOT, env=env,
                                  capture_output=True, text=True, timeout=10)

        self.assertEqual(0, run(labeled_docs_only).returncode,
                         "the run-maestro label must keep the heavy and emulator lanes over a docs-only head")
        for job in (*("API24_INSTRUMENTATION_RESULT", "MAESTRO_JOURNEYS_RESULT", "FORMATTING_RESULT"),):
            for outcome in ("skipped", "failure", "cancelled", ""):
                with self.subTest(job=job, outcome=outcome):
                    self.assertNotEqual(0, run({**labeled_docs_only, job: outcome}).returncode)
        with self.subTest(labels="lookalike label"):
            lookalike = {
                **labeled_docs_only,
                "EVENT_LABELS": '["run-maestro-extra"]',
                **{f"{job}_RESULT": "skipped" for job in core if job != "CONFORMANCE"},
                "CONFORMANCE_RESULT": "success",
                "API24_INSTRUMENTATION_RESULT": "skipped",
                "MAESTRO_JOURNEYS_RESULT": "skipped",
            }
            self.assertEqual(0, run(lookalike).returncode)

    def test_aggregate_gates_the_emulator_suites_on_the_run_maestro_label(self):
        block = WORKFLOW.read_text().split(
            "      - name: Verify declared checks and results", 1
        )[1].split("        run: |\n", 1)[1]
        script = textwrap.dedent(block)
        core = [
            "FORMATTING", "STATIC_ANALYSIS", "DETEKT", "UNIT_TESTS", "FIXTURE_DESCRIPTOR",
            "FIXTURE_LIFECYCLE", "FIXTURE_CONTRACT", "ANDROID_BUILD",
            "ARCHITECTURE_CHECK", "COMPOSE_TEST", "CONFORMANCE",
        ]
        base = {
            **os.environ,
            **{f"{job}_RESULT": "success" for job in core},
            "EVENT_NAME": "pull_request",
            "EVENT_BASE_REF": "main",
            "EVENT_FORK": "false",
            "EVENT_DRAFT": "false",
            "FORK_GUARD_RESULT": "success",
            "DRAFT_VALIDATION_RESULT": "success",
            "COMMIT_MESSAGE_RESULT": "success",
            "UI_PATHS_RESULT": "success",
            "UI_PATHS_CHANGED": "false",
            "DOCS_ONLY_CHANGED": "false",
            "DEPENDENCY_ONLY_CHANGED": "false",
            "CI_FILES_CHANGED": "false",
            "BUILD_LOGIC_CHANGED": "false",
            "BUILDSRC_CONTRACTS_RESULT": "skipped",
            "COVERAGE_MUTATION_RESULT": "skipped",
            "API24_INSTRUMENTATION_RESULT": "success",
            "MAESTRO_JOURNEYS_RESULT": "success",
        }

        def run(env):
            return subprocess.run(["bash", "-c", script], cwd=ROOT, env=env,
                                  capture_output=True, text=True, timeout=10)

        for labels in ('["run-maestro"]', '["ready-for-agent","run-maestro"]'):
            with self.subTest(labels=labels):
                labeled = {**base, "EVENT_LABELS": labels}
                self.assertEqual(0, run(labeled).returncode)
                for job in ("API24_INSTRUMENTATION_RESULT", "MAESTRO_JOURNEYS_RESULT"):
                    for outcome in ("skipped", "failure", "cancelled", ""):
                        with self.subTest(labels=labels, job=job, outcome=outcome):
                            self.assertNotEqual(0, run({**labeled, job: outcome}).returncode)
        draft = {**base, "EVENT_LABELS": '["run-maestro"]', "EVENT_DRAFT": "true",
                 "COMMIT_MESSAGE_RESULT": "skipped",
                 "API24_INSTRUMENTATION_RESULT": "skipped", "MAESTRO_JOURNEYS_RESULT": "skipped",
                 **{f"{job}_RESULT": "skipped" for job in core}}
        self.assertEqual(0, run(draft).returncode)
        lookalike = {**base, "EVENT_LABELS": '["run-maestro-extra"]',
                     "API24_INSTRUMENTATION_RESULT": "skipped", "MAESTRO_JOURNEYS_RESULT": "skipped"}
        self.assertEqual(0, run(lookalike).returncode)
        unlabeled = {**base, "EVENT_LABELS": "[]",
                     "API24_INSTRUMENTATION_RESULT": "skipped", "MAESTRO_JOURNEYS_RESULT": "skipped"}
        self.assertEqual(0, run(unlabeled).returncode)
        docs_only_unlabeled = {
            **unlabeled,
            "DOCS_ONLY_CHANGED": "true",
            **{f"{job}_RESULT": "skipped" for job in core if job != "CONFORMANCE"},
            "CONFORMANCE_RESULT": "success",
        }
        self.assertEqual(0, run(docs_only_unlabeled).returncode,
                         "an unlabeled docs-only head must keep both emulator suites skipped")
        ui_changed = {**unlabeled, "UI_PATHS_CHANGED": "true", "API24_INSTRUMENTATION_RESULT": "success"}
        self.assertEqual(0, run(ui_changed).returncode,
                         "a changed UI path must start the API 24 suite and leave the journey lane skipped")
        with self.subTest(routing="changed ui paths started the journey lane"):
            self.assertNotEqual(0, run({**ui_changed, "MAESTRO_JOURNEYS_RESULT": "success"}).returncode)
        for outcome in ("skipped", "failure", "cancelled", ""):
            with self.subTest(routing="changed ui paths", job="API24_INSTRUMENTATION_RESULT", outcome=outcome):
                self.assertNotEqual(0, run({**ui_changed, "API24_INSTRUMENTATION_RESULT": outcome}).returncode)
        with self.subTest(routing="changed ui paths on a draft"):
            self.assertEqual(0, run({**ui_changed, "EVENT_DRAFT": "true",
                                     "COMMIT_MESSAGE_RESULT": "skipped",
                                     "API24_INSTRUMENTATION_RESULT": "skipped",
                                     "MAESTRO_JOURNEYS_RESULT": "skipped",
                                     **{f"{job}_RESULT": "skipped" for job in core}}).returncode)
        for decision in ("TRUE", "1", "yes", "", "unknown"):
            with self.subTest(routing="unreadable ui path decision", decision=decision):
                self.assertNotEqual(0, run({**unlabeled, "UI_PATHS_CHANGED": decision}).returncode)
        with self.subTest(routing="failed ui path detection"):
            self.assertNotEqual(0, run({**unlabeled, "UI_PATHS_RESULT": "failure"}).returncode)
        with self.subTest(routing="skipped ui path detection on a pull request"):
            self.assertNotEqual(0, run({**unlabeled, "UI_PATHS_RESULT": "skipped"}).returncode)

    def test_maestro_journeys_run_only_on_the_nightly_schedule_or_the_run_maestro_label(self):
        workflow = WORKFLOW.read_text()
        blocks = [("umbrella", maestro_umbrella_block(workflow))]
        blocks.extend((f"shard {shard}", maestro_shard_block(workflow, shard))
                      for shard in range(1, MAESTRO_SHARD_TOTAL + 1))
        for name, block in blocks:
            with self.subTest(job=name):
                if name == "umbrella":
                    self.assertIn("needs.api24_instrumentation.result == 'success'", block,
                                  "the journey aggregate must stay behind a passing API 24 suite")
                else:
                    self.assertNotIn("needs.api24_instrumentation.result == 'success'", block,
                                     "a journey shard must start in parallel with the device check")
                self.assertIn("github.event_name == 'schedule'", block)
                self.assertIn("github.event_name == 'workflow_dispatch'", block)
                self.assertIn("contains(github.event.pull_request.labels.*.name, 'run-maestro')", block,
                              "a pull-request run must need the explicit run-maestro label")
                self.assertNotIn("needs.ui_paths.outputs.ui_paths_changed", block,
                                 "a changed UI path must never start the journey lane")

    def test_the_pull_request_trigger_starts_only_on_head_informative_events(self):
        triggers = WORKFLOW.read_text().split("\non:\n", 1)[1].split("\npermissions:\n", 1)[0]
        pull_request = triggers.split("  pull_request:\n", 1)[1].split("\n  push:", 1)[0]
        self.assertEqual(
            ["opened", "synchronize", "reopened", "ready_for_review", "labeled"],
            re.findall(r"^      - (\S+)$", pull_request, re.MULTILINE),
            "only head-informative activities may start a pull-request run",
        )
        for inactive in ("edited", "converted_to_draft", "unlabeled"):
            self.assertNotIn(
                f"      - {inactive}\n",
                triggers,
                f"{inactive} cannot change the head SHA and must not start a run",
            )
        self.assertIn("  push:\n    branches:\n      - main\n", triggers)
        self.assertIn("  schedule:\n    - cron: '0 2 * * *'\n", triggers)
        self.assertIn("  workflow_dispatch:\n", triggers)


class IssueAdapterContractTest(unittest.TestCase):
    def test_issue_stores_are_isolated_and_keep_stable_identities(self):
        from fixtures.issue_store import IssueStore

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            first = IssueStore(root / "first.json", "example/client", 17)
            second = IssueStore(root / "second.json", "example/client", 17)
            created = first.create({"title": "First", "labels": ["ready-for-agent"]})
            self.assertEqual("open", created["state"])
            self.assertEqual([], second.list())
            second.create({"title": "Second", "state": "closed"})
            first.patch({"number": 99, "html_url": "https://example.invalid", "labels": []})
            reloaded = IssueStore(root / "first.json", "example/client", 17).get()
            self.assertEqual(17, reloaded["number"])
            self.assertEqual("https://github.com/example/client/issues/17", reloaded["html_url"])
            self.assertEqual([], reloaded["labels"])
            self.assertEqual("Second", second.get()["title"])
            self.assertEqual("closed", second.get()["state"])
            with self.assertRaises(AssertionError):
                first.create({"title": "Duplicate"})
            self.assertEqual(reloaded, first.get())

    def test_copied_adapters_preserve_fields_and_state_until_explicitly_reopened(self):
        fixtures = ROOT / ".github/scripts/tests/fixtures"
        for adapter, number in (("nightly-report", 17), ("validation-issue", 60)):
            with self.subTest(adapter=adapter), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                binary = root / "bin"
                binary.mkdir()
                executable = binary / "gh"
                executable.write_bytes((fixtures / f"fake-gh-{adapter}.py").read_bytes())
                executable.chmod(0o755)
                store_module = fixtures / "issue_store.py"
                (binary / store_module.name).write_bytes(store_module.read_bytes())
                environment = {**os.environ, "HOME": directory,
                               "PATH": str(binary) + os.pathsep + os.environ["PATH"]}
                environment.pop("PYTHONPATH", None)
                endpoint = "repos/Gvetri/Mercurio/issues"

                def invoke(arguments, payload=None):
                    command = ["gh", "api", *arguments]
                    text = None
                    if payload is not None:
                        text = json.dumps(payload)
                        if adapter == "validation-issue":
                            input_path = root / "payload.json"
                            input_path.write_text(text)
                            command.extend(["--input", str(input_path)])
                            text = None
                    result = subprocess.run(command, cwd=root, env=environment, input=text,
                                            capture_output=True, text=True, timeout=10)
                    self.assertEqual(0, result.returncode, result.stderr)
                    return json.loads(result.stdout)

                self.assertEqual([[]], invoke(["--paginate", "--slurp", endpoint + "?state=all&per_page=100"]))
                created = invoke(["--method", "POST", endpoint], {
                    "title": "Original", "body": "run marker", "labels": ["ready-for-agent"],
                    "state": "closed", "extra": {"retained": True},
                })
                self.assertEqual("closed", created["state"])
                self.assertEqual(number, created["number"])
                updated = invoke(["--method", "PATCH", f"{endpoint}/{number}"], {"title": "Updated"})
                self.assertEqual({**created, "title": "Updated"}, updated)
                self.assertEqual(updated, invoke([f"{endpoint}/{number}"]))
                reopened = invoke(["--method", "PATCH", f"{endpoint}/{number}"], {"state": "open"})
                self.assertEqual({**updated, "state": "open"}, reopened)
                self.assertEqual([[reopened]], invoke(["--paginate", "--slurp", endpoint + "?state=all&per_page=100"]))


class NightlyFailureReporterGuardTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        fake_gh = self.root / "gh"
        shutil.copyfile(ROOT / ".github/scripts/tests/fixtures/fake-gh-nightly-reporter.py", fake_gh)
        fake_gh.chmod(0o755)

    def run_reporter(self, attempt="1", overrides=None):
        environment = {**os.environ, "PATH": str(self.root) + os.pathsep + os.environ["PATH"],
                       "GH_TOKEN": "fixture-not-a-credential", "GITHUB_REPOSITORY": "example/client",
                       "GITHUB_SERVER_URL": "https://github.com", "GITHUB_RUN_ID": "123",
                       "GITHUB_RUN_ATTEMPT": attempt, "GITHUB_SHA": "a" * 40,
                       "TEST_JOB_RESULTS": json.dumps({"unit_tests": "failure", "compose_test": "success",
                                                       "coverage_mutation": "success",
                                                       "api24_instrumentation": "success",
                                                       "maestro_journeys": "success"})}
        if overrides:
            environment.update(overrides)
        return subprocess.run(["bash", str(ROOT / ".github/scripts/create-nightly-failure-issue.sh")],
                              cwd=self.root, env=environment, capture_output=True, text=True, timeout=30)

    def assert_single_line_refusal(self, result):
        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertEqual(1, len(result.stderr.splitlines()), result.stderr)
        self.assertLess(len(result.stderr), 180)
        self.assertNotIn("Traceback", result.stderr)

    def assert_refusal_without_writes(self, overrides):
        self.clear_reporter_state()
        result = self.run_reporter(overrides=overrides)
        self.assert_single_line_refusal(result)
        self.assertFalse((self.root / "writes").exists())
        self.assertFalse((self.root / "issue.json").exists())
        return result

    def clear_reporter_state(self, *, keep_issue=False):
        for name in (("writes", "submitted-payload.json") if keep_issue
                     else ("issue.json", "writes", "submitted-payload.json")):
            (self.root / name).unlink(missing_ok=True)

    def test_nightly_reporter_refuses_malformed_artifact_pages_with_one_stderr_line(self):
        for value in ("not json", "", "null", '["page"]', "[{}]", '[{"artifacts": "x"}]',
                      '[{"artifacts": [[{"nested": 1}]]}]', '[{"artifacts": [null]}]',
                      '[{"artifacts": [{"name": ["jvm-test-reports-123-1"], "expired": false, "id": 99}]}]',
                      '[{"artifacts": [{"name": 7, "expired": false, "id": 99}]}]'):
            with self.subTest(value=value):
                self.assert_refusal_without_writes({"FIXTURE_ARTIFACTS": value})
                self.assertFalse((self.root / "submitted-payload.json").exists())

    def test_nightly_reporter_refuses_malformed_issue_pages_with_one_stderr_line(self):
        for value in ("not json", "", '{"a": 1}', "[null]", '[{"a": 1}]', '[["entry"]]',
                      '[[[7]]]', '[[{"pull_request": null, "body": 7}]]',
                      '[[{"pull_request": null, "body": {"nightly": "123"}}]]',
                      '[[{"pull_request": null, "body": ["<!-- nightly-run:123 -->"]}]]'):
            with self.subTest(value=value):
                self.assert_refusal_without_writes({"FIXTURE_ISSUES": value})

    def test_nightly_reporter_refuses_malformed_github_server_urls_with_one_stderr_line(self):
        for value in ("https://[::1", "https://github.com]x[", "https://[::1]x"):
            with self.subTest(value=value):
                self.assert_refusal_without_writes({"GITHUB_SERVER_URL": value})

    def test_nightly_reporter_publishes_byte_identical_payloads_for_well_formed_input(self):
        fixtures = ROOT / ".github/scripts/tests/fixtures"
        for attempt, expected in (("1", (fixtures / "nightly-test-failure-payload.json").read_bytes()),
                                 ("2", (fixtures / "nightly-test-failure-payload-update.json").read_bytes())):
            with self.subTest(attempt=attempt):
                result = self.run_reporter(attempt=attempt)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertEqual("Verified nightly failure issue #60: https://github.com/example/client/issues/60\n",
                                 result.stdout)
                self.assertEqual(expected, (self.root / "submitted-payload.json").read_bytes())
        self.assertEqual(["POST", "PATCH"], (self.root / "writes").read_text().splitlines())

    def test_nightly_reporter_reports_may_have_been_filed_for_post_write_failures(self):
        for overrides, phrase, identity in (
            ({"FIXTURE_WRITE_RESPONSE": "not json"}, "response is unreadable", "run 123"),
            ({"FIXTURE_WRITE_RESPONSE": "{}"}, "response is unreadable", "run 123"),
            ({"FIXTURE_WRITE_RESPONSE": "null"}, "response is unreadable", "run 123"),
            ({"FIXTURE_WRITE_RESPONSE": "[60]"}, "response is unreadable", "run 123"),
            ({"FIXTURE_WRITE_RESPONSE": '{"number": "60"}'}, "no numeric identifier", "run 123"),
            ({"FIXTURE_WRITE_RESPONSE": '{"number": 60.5}'}, "no numeric identifier", "run 123"),
            ({"FIXTURE_READ_FAIL": "1"}, "read-back failed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": "not json"}, "read-back is unreadable", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": "{"}, "read-back is unreadable", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": "null"}, "read-back is malformed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": '[{"number": 60}]'}, "read-back is malformed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": json.dumps({"state": "open", "html_url": "u", "labels": []})},
             "read-back is malformed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": json.dumps({"number": "60", "state": "open", "html_url": "u", "labels": []})},
             "read-back is malformed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": json.dumps({"number": 60, "state": "open", "labels": []})},
             "read-back is malformed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": json.dumps({"number": 60, "state": "open", "html_url": 7, "labels": []})},
             "read-back is malformed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": json.dumps({"number": 60, "state": "open", "html_url": "u",
                                                   "labels": ["ready-for-agent"]})},
             "read-back is malformed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": json.dumps({"number": 60, "state": "open", "html_url": "u",
                                                   "labels": None})},
             "read-back is malformed", "issue 60"),
            ({"FIXTURE_READ_RESPONSE": json.dumps({"number": 60, "state": "open", "html_url": "u"})},
             "read-back is malformed", "issue 60"),
        ):
            with self.subTest(overrides=overrides):
                self.clear_reporter_state()
                result = self.run_reporter(overrides=overrides)
                self.assert_single_line_refusal(result)
                self.assertIn("may have been filed", result.stderr)
                self.assertIn("run 123", result.stderr)
                self.assertIn(phrase, result.stderr)
                self.assertIn(identity, result.stderr)
                self.assertEqual(["POST"], (self.root / "writes").read_text().splitlines())
        result = self.assert_refusal_without_writes({"FIXTURE_WRITE_FAIL": "1"})
        self.assertIn("creation failed; an issue may have been filed for run 123", result.stderr)

    def test_nightly_reporter_mismatch_refusals_say_the_issue_may_have_been_filed(self):
        self.assertEqual(0, self.run_reporter().returncode)
        issue = json.loads((self.root / "issue.json").read_text())
        for tamper, phrase in (
            ({"title": "Nightly test failure: unit-tests (run 999)"}, "does not match"),
            ({"body": issue["body"] + "tampered"}, "does not match"),
            ({"state": "closed"}, "does not match"),
            ({"labels": [{"name": "other"}]}, "missing the ready-for-agent label"),
            ({"labels": [{"name": {}}]}, "missing the ready-for-agent label"),
        ):
            with self.subTest(phrase=phrase, tamper=sorted(tamper)):
                self.clear_reporter_state(keep_issue=True)
                result = self.run_reporter(attempt="1",
                                           overrides={"FIXTURE_READ_RESPONSE": json.dumps({**issue, **tamper})})
                self.assert_single_line_refusal(result)
                self.assertIn(phrase, result.stderr)
                self.assertIn("may have been filed", result.stderr)
                self.assertIn("run 123", result.stderr)
                self.assertIn("issue 60", result.stderr)
                self.assertEqual(["PATCH"], (self.root / "writes").read_text().splitlines())

    def test_nightly_reporter_reports_the_issue_number_when_an_update_or_read_back_fails(self):
        self.assertEqual(0, self.run_reporter().returncode)
        self.clear_reporter_state(keep_issue=True)
        result = self.run_reporter(attempt="2", overrides={"FIXTURE_WRITE_FAIL": "1"})
        self.assert_single_line_refusal(result)
        self.assertIn("update failed; an issue may have been filed", result.stderr)
        self.assertIn("run 123", result.stderr)
        self.assertIn("issue 60", result.stderr)
        self.clear_reporter_state(keep_issue=True)
        result = self.run_reporter(attempt="2", overrides={"FIXTURE_READ_FAIL": "1"})
        self.assert_single_line_refusal(result)
        self.assertIn("read-back failed; an issue may have been filed", result.stderr)
        self.assertIn("run 123", result.stderr)
        self.assertIn("issue 60", result.stderr)
        self.assertEqual(["PATCH"], (self.root / "writes").read_text().splitlines())


def prefetch_script():
    return textwrap.dedent(PREFETCH_ACTION.read_text().split("      run: |\n", 1)[1])


def prefetch_versions():
    match = re.search(r'^\s*versions="([^"]+)"$', PREFETCH_ACTION.read_text(), re.MULTILINE)
    if match is None:
        raise AssertionError("the prefetch action declares no versions")
    return match.group(1).split()


def pinned_robolectric_version():
    catalog = (ROOT / "gradle/libs.versions.toml").read_text()
    match = re.search(r'^robolectric = "([^"]+)"$', catalog, re.MULTILINE)
    if match is None:
        raise AssertionError("the version catalog pins no Robolectric version")
    return match.group(1)


def configured_robolectric_sdk_levels():
    levels = set()
    for source in ROOT.glob("**/src/test/**/*.kt"):
        if "build" in source.parts:
            continue
        for match in re.finditer(r"@Config\(sdk = \[([0-9, ]*)\]", source.read_text()):
            levels.update(int(level) for level in match.group(1).split(",") if level.strip())
    return levels


def robolectric_test_declarations_without_sdk():
    missing = []
    for source in ROOT.glob("**/src/test/**/*.kt"):
        if "build" in source.parts:
            continue
        lines = source.read_text().splitlines()
        for index, line in enumerate(lines):
            if "@RunWith(RobolectricTestRunner::class)" not in line:
                continue
            annotations = []
            for following in lines[index + 1 :]:
                stripped = following.strip()
                if stripped.startswith("class "):
                    break
                annotations.append(stripped)
            if not any(annotation.startswith("@Config(sdk = [") for annotation in annotations):
                missing.append(str(source.relative_to(ROOT)))
    return missing


ROBOLECTRIC_RUNTIME_JARS = {
    "4.17": {28: "9-robolectric-4913185-2-i7", 35: "15-robolectric-13954326-i7"},
}


class PrefetchRobolectricRuntimeVersionsTest(unittest.TestCase):
    def test_prefetch_versions_are_the_runtime_jars_the_pinned_robolectric_resolves(self):
        version = pinned_robolectric_version()
        if version not in ROBOLECTRIC_RUNTIME_JARS:
            self.fail(
                f"Robolectric {version} has no recorded runtime jars. Read its "
                "DefaultSdkProvider constant pool, then update ROBOLECTRIC_RUNTIME_JARS "
                "and the prefetch action together."
            )
        expected = ROBOLECTRIC_RUNTIME_JARS[version]
        self.assertEqual(
            sorted(expected),
            sorted(configured_robolectric_sdk_levels()),
            "a test configures an SDK level the prefetch action does not cover",
        )
        self.assertEqual(
            sorted(expected.values()),
            sorted(prefetch_versions()),
            "the prefetch action does not download the runtime jar the pinned Robolectric resolves",
        )

    def test_every_robolectric_test_declares_the_sdk_level_the_prefetch_covers(self):
        self.assertEqual(
            [],
            robolectric_test_declarations_without_sdk(),
            "a Robolectric test relies on the default SDK level instead of a prefetched one",
        )


class PrefetchRobolectricRuntimeTest(unittest.TestCase):
    def run_prefetch(self, statuses):
        jar_body = b"robolectric-runtime-jar-fixture\n"
        requests = []

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                requests.append(self.path)
                status = statuses.pop(0) if statuses else 429
                if status == 429:
                    self.send_response(429)
                    self.send_header("Retry-After", "600")
                    self.end_headers()
                    return
                self.send_response(200)
                self.send_header("Content-Length", str(len(jar_body)))
                self.end_headers()
                self.wfile.write(jar_body)

            def log_message(self, format, *args):
                pass

        server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            with tempfile.TemporaryDirectory() as home:
                bin_dir = Path(home) / "bin"
                bin_dir.mkdir()
                curl = bin_dir / "curl"
                curl.write_text(
                    "#!/usr/bin/env python3\n"
                    "import os, sys\n"
                    "base = os.environ['PREFETCH_TEST_BASE_URL']\n"
                    "args = [arg.replace('https://repo1.maven.org/maven2', base).replace('https://maven-central.storage-download.googleapis.com/maven2', base) for arg in sys.argv[1:]]\n"
                    "if not any(arg.startswith(base) for arg in args):\n"
                    "    raise SystemExit('unexpected download URL: %r' % (args,))\n"
                    "os.execv(os.environ['PREFETCH_TEST_CURL'], ['curl', *args])\n"
                )
                curl.chmod(0o755)
                env = {
                    **os.environ,
                    "HOME": home,
                    "PATH": str(bin_dir) + os.pathsep + os.environ["PATH"],
                    "PREFETCH_TEST_BASE_URL": f"http://127.0.0.1:{server.server_port}",
                    "PREFETCH_TEST_CURL": shutil.which("curl") or "curl",
                }
                try:
                    result = subprocess.run(
                        ["bash", "-c", prefetch_script()],
                        env=env,
                        capture_output=True,
                        text=True,
                        timeout=30,
                    )
                except subprocess.TimeoutExpired:
                    self.fail("the prefetch waited on the server's Retry-After instead of its own bound")
                jars = [(jar.name, jar.read_bytes()) for jar in sorted(Path(home).rglob("*.jar"))]
                return result, jars, requests, jar_body
        finally:
            server.shutdown()
            server.server_close()

    def test_prefetch_retries_a_rate_limited_download_instead_of_waiting_on_retry_after(self):
        result, jars, requests, jar_body = self.run_prefetch([429, 200, 429, 200])
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(4, len(requests), requests)
        self.assertEqual(2, len(jars), jars)
        for _, body in jars:
            self.assertEqual(jar_body, body)

    def test_prefetch_fails_after_bounded_attempts_on_a_persistent_rate_limit(self):
        result, jars, requests, _ = self.run_prefetch([])
        self.assertNotEqual(0, result.returncode)
        self.assertEqual(PREFETCH_ATTEMPTS * PREFETCH_HOSTS, len(requests), requests)
        self.assertEqual([], jars)
        self.assertIn("could not be downloaded", result.stderr)


if __name__ == "__main__":
    unittest.main()
