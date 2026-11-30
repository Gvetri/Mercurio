"""Exercise the entry async determinism detector and its repeated-run loop."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]
SCRIPT = ROOT / ".github/scripts/entry-async-determinism.py"

PRESENTATION_TEST = "feature/entry/presentation/src/test/kotlin/org/mercurio/client/feature/entry/presentation/RunReconciliationObservationTest.kt"
PRESENTATION_CLASS = "org.mercurio.client.feature.entry.presentation.RunReconciliationObservationTest"
PRESENTATION_TASK = ":feature:entry:presentation:testDebugUnitTest"


def plan(changed_files):
    return subprocess.run(
        [sys.executable, str(SCRIPT), "plan", "--changed-files", json.dumps(changed_files)],
        cwd=ROOT, capture_output=True, text=True, check=False,
    )


def plan_output(changed_files):
    result = plan(changed_files)
    if result.returncode != 0:
        raise AssertionError(result.stderr)
    return dict(line.split("=", 1) for line in result.stdout.splitlines())


class DetectorTest(unittest.TestCase):
    def test_a_changed_entry_test_class_selects_its_module_task_and_class(self):
        self.assertEqual(
            {
                "entry_async_tests_changed": "true",
                "entry_async_test_targets": json.dumps(
                    [{"module": "presentation", "task": PRESENTATION_TASK, "test_class": PRESENTATION_CLASS}],
                    separators=(",", ":"),
                ),
            },
            plan_output([PRESENTATION_TEST]),
        )

    def test_every_entry_module_maps_to_its_declared_test_task(self):
        tasks = {
            "application": ":feature:entry:application:test",
            "data": ":feature:entry:data:test",
            "domain": ":feature:entry:domain:test",
            "presentation": ":feature:entry:presentation:testDebugUnitTest",
            "wiring": ":feature:entry:wiring:testDebugUnitTest",
        }
        for module, task in tasks.items():
            with self.subTest(module=module):
                targets = json.loads(dict(plan_output([
                    f"feature/entry/{module}/src/test/kotlin/org/mercurio/client/feature/entry/{module}/SampleTest.kt",
                ]))["entry_async_test_targets"])
                self.assertEqual(
                    [{"module": module, "task": task, "test_class": f"org.mercurio.client.feature.entry.{module}.SampleTest"}],
                    targets,
                )

    def test_an_unchanged_head_selects_nothing(self):
        for changed in (
            [],
            ["app/src/main/kotlin/org/mercurio/client/app/MainActivity.kt"],
            ["feature/entry/presentation/src/main/kotlin/org/mercurio/client/feature/entry/presentation/EntryStateHolder.kt"],
            ["docs/quality-gates.md"],
            [".github/workflows/quality-gate.yml"],
            ["feature/entry/presentation/src/test/kotlin/org/mercurio/client/feature/entry/presentation/EntryStateHolderTestSupport.kt"],
            ["feature/entry/presentation/src/test/resources/fixture.json"],
        ):
            with self.subTest(changed=changed):
                self.assertEqual(
                    {"entry_async_tests_changed": "false", "entry_async_test_targets": "[]"},
                    plan_output(changed),
                )

    def test_an_entry_test_class_outside_the_declared_modules_fails_closed(self):
        result = plan(["feature/entry/unknown/src/test/kotlin/org/mercurio/client/feature/entry/unknown/FooTest.kt"])
        self.assertNotEqual(0, result.returncode)
        self.assertIn("unknown", result.stderr)

    def test_an_unreadable_changed_file_answer_fails_closed(self):
        for answer in ("", "not json", "{}", "[1]", '["a", 2]'):
            with self.subTest(answer=answer):
                result = subprocess.run(
                    [sys.executable, str(SCRIPT), "plan", "--changed-files", answer],
                    cwd=ROOT, capture_output=True, text=True, check=False,
                )
                self.assertNotEqual(0, result.returncode, answer)


class RepetitionTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)

    def stub(self, body):
        path = Path(self.directory.name) / "gradlew"
        path.write_text("#!/usr/bin/env bash\nset -euo pipefail\n" + body)
        path.chmod(0o755)
        return path

    def targets(self):
        return dict(plan_output([PRESENTATION_TEST]))["entry_async_test_targets"]

    def run_script(self, stub=None):
        command = [sys.executable, str(SCRIPT), "run", "--targets", self.targets()]
        if stub is not None:
            command += ["--gradlew", str(stub)]
        return subprocess.run(command, cwd=ROOT, capture_output=True, text=True, check=False)

    def test_ten_repetitions_run_at_each_of_two_cpu_counts(self):
        log = Path(self.directory.name) / "invocations"
        stub = self.stub(f'printf "%s\\n" "$*" >> "{log}"\n')
        result = self.run_script(stub)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        invocations = log.read_text().splitlines()
        self.assertEqual(20, len(invocations))
        for invocation in invocations:
            self.assertIn(f"{PRESENTATION_TASK} --tests {PRESENTATION_CLASS} --rerun", invocation)
        summary = [line for line in result.stdout.splitlines() if "attempt=" in line]
        self.assertEqual(20, len(summary))
        self.assertEqual(
            list(range(1, 11)),
            [int(line.split("repetition=")[1].split("/")[0]) for line in summary if "cpu=1 " in line],
        )
        self.assertEqual(
            list(range(1, 11)),
            [int(line.split("repetition=")[1].split("/")[0]) for line in summary if "cpu=default " in line],
        )
        self.assertEqual(
            ["default"] * 10 + ["1"] * 10,
            [line.split("cpu=")[1].split()[0] for line in summary],
        )

    def test_any_failing_attempt_fails_the_step_and_names_the_attempt(self):
        counter = Path(self.directory.name) / "count"
        stub = self.stub(
            f'count=$(cat "{counter}" 2>/dev/null || printf 0)\ncount=$((count + 1))\nprintf "%s" "$count" > "{counter}"\n'
            'if [ "$count" -eq 13 ]; then\n  printf "deliberate failure\\n" >&2\n  exit 1\nfi\n',
        )
        result = self.run_script(stub)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("cpu=1", result.stdout + result.stderr)
        self.assertIn("repetition=3/10", result.stdout + result.stderr)
        self.assertIn("deliberate failure", result.stdout + result.stderr)
        self.assertEqual("13", counter.read_text())

    def test_a_missing_gradle_wrapper_fails_closed(self):
        self.assertNotEqual(0, self.run_script(Path(self.directory.name) / "absent").returncode)

    def test_an_empty_target_list_fails_closed(self):
        result = subprocess.run(
            [sys.executable, str(SCRIPT), "run", "--targets", "[]"],
            cwd=ROOT, capture_output=True, text=True, check=False,
        )
        self.assertNotEqual(0, result.returncode)


if __name__ == "__main__":
    unittest.main()
