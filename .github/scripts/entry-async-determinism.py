#!/usr/bin/env python3
"""Select the entry async test classes a head changed and repeat them until they are stable."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys

TEST_SOURCE_SETS = ("kotlin", "java")
ENTRY_PATH_PREFIX = "feature/entry/"
TEST_CLASS_SUFFIX = "Test.kt"
TEST_TASKS = {
    "application": ":feature:entry:application:test",
    "data": ":feature:entry:data:test",
    "domain": ":feature:entry:domain:test",
    "presentation": ":feature:entry:presentation:testDebugUnitTest",
    "wiring": ":feature:entry:wiring:testDebugUnitTest",
}
CPU_COUNTS = (None, 1)
REPETITIONS = 10
GRADLE_FLAGS = ("--rerun", "--no-daemon", "--console=plain")
FAILURE_TAIL_LINES = 40


class UnresolvableTestSource(Exception):
    """Raised when a changed entry test class cannot be mapped to a declared test task."""


def target_of(path):
    if not path.startswith(ENTRY_PATH_PREFIX):
        return None
    parts = path.split("/")
    if len(parts) < 7:
        return None
    if parts[3] != "src" or parts[4] != "test" or parts[5] not in TEST_SOURCE_SETS:
        return None
    if not parts[-1].endswith(TEST_CLASS_SUFFIX):
        return None
    module = parts[2]
    if module not in TEST_TASKS:
        raise UnresolvableTestSource(
            "The changed entry test %s names the module %r, which declares no test task." % (path, module)
        )
    package = parts[6:-1]
    if not package:
        raise UnresolvableTestSource("The changed entry test %s declares no package." % path)
    return {
        "module": module,
        "task": TEST_TASKS[module],
        "test_class": ".".join(package + [parts[-1][: -len(".kt")]]),
    }


def resolve_targets(changed_files):
    targets = []
    for path in sorted(changed_files):
        target = target_of(path)
        if target is not None and target not in targets:
            targets.append(target)
    return targets


def load_changed_files(answer):
    try:
        changed_files = json.loads(answer)
    except (TypeError, ValueError) as error:
        raise SystemExit("The changed-file answer is unreadable (%s)." % error)
    if not isinstance(changed_files, list) or not all(isinstance(path, str) for path in changed_files):
        raise SystemExit("The changed-file answer is not a list of file paths.")
    return changed_files


class Attempt:
    def __init__(self, cpu_count, repetition, repetitions, target):
        self.cpu_count = cpu_count
        self.repetition = repetition
        self.repetitions = repetitions
        self.target = target

    @property
    def label(self):
        cpu = "default" if self.cpu_count is None else str(self.cpu_count)
        return "cpu=%s repetition=%s/%s task=%s class=%s" % (
            cpu,
            self.repetition,
            self.repetitions,
            self.target["task"],
            self.target["test_class"],
        )

    def command(self, gradlew):
        invocation = [gradlew, self.target["task"], "--tests", self.target["test_class"], *GRADLE_FLAGS]
        if self.cpu_count is None:
            return invocation
        return ["taskset", "-c", str(first_allowed_cpu()), *invocation]


def first_allowed_cpu():
    if not hasattr(os, "sched_getaffinity"):
        return 0
    return min(os.sched_getaffinity(0))


def attempt_plan(targets, repetitions, cpu_counts):
    return [
        Attempt(cpu_count, repetition, repetitions, target)
        for cpu_count in cpu_counts
        for target in targets
        for repetition in range(1, repetitions + 1)
    ]


def run_attempt(attempt, gradlew):
    command = attempt.command(gradlew)
    try:
        completed = subprocess.run(command, capture_output=True, text=True, check=False)
    except OSError as error:
        print("entry-async-determinism: cannot run %s: %s" % (command[0], error), file=sys.stderr)
        return 2
    if completed.returncode == 0:
        print("entry-async-determinism: attempt=ok %s" % attempt.label, flush=True)
        return 0
    print("entry-async-determinism: attempt=failed %s exit=%s" % (attempt.label, completed.returncode), flush=True)
    output = (completed.stdout or "") + (completed.stderr or "")
    for line in output.splitlines()[-FAILURE_TAIL_LINES:]:
        print("  %s" % line, flush=True)
    return 1


def run(targets, repetitions, gradlew):
    if not targets:
        print("entry-async-determinism: the selected target list is empty.", file=sys.stderr)
        return 2
    if not os.access(gradlew, os.X_OK):
        print("entry-async-determinism: %s is not an executable Gradle wrapper." % gradlew, file=sys.stderr)
        return 2
    plan = attempt_plan(targets, repetitions, CPU_COUNTS)
    print(
        "entry-async-determinism: %d attempt(s) across %d target(s), %d repetition(s) at CPU counts %s."
        % (len(plan), len(targets), repetitions, [count if count is not None else "default" for count in CPU_COUNTS]),
        flush=True,
    )
    for attempt in plan:
        status = run_attempt(attempt, gradlew)
        if status != 0:
            return status
    print("entry-async-determinism: every attempt passed.", flush=True)
    return 0


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    subcommands = parser.add_subparsers(dest="command", required=True)
    plan_parser = subcommands.add_parser("plan")
    plan_parser.add_argument("--changed-files", required=True)
    run_parser = subcommands.add_parser("run")
    run_parser.add_argument("--targets", required=True)
    run_parser.add_argument("--repetitions", type=int, default=REPETITIONS)
    run_parser.add_argument("--gradlew", default=str(Path.cwd() / "gradlew"))
    arguments = parser.parse_args(argv)
    if arguments.command == "plan":
        try:
            targets = resolve_targets(load_changed_files(arguments.changed_files))
        except UnresolvableTestSource as error:
            print("entry-async-determinism: %s" % error, file=sys.stderr)
            return 1
        print("entry_async_tests_changed=%s" % ("true" if targets else "false").lower())
        print("entry_async_test_targets=%s" % json.dumps(targets, separators=(",", ":")))
        return 0
    try:
        targets = json.loads(arguments.targets)
    except (TypeError, ValueError) as error:
        print("entry-async-determinism: the target list is unreadable (%s)." % error, file=sys.stderr)
        return 2
    if not isinstance(targets, list) or not all(
        isinstance(target, dict) and isinstance(target.get("task"), str) and isinstance(target.get("test_class"), str)
        for target in targets
    ):
        print("entry-async-determinism: the target list is not a list of test targets.", file=sys.stderr)
        return 2
    return run(targets, arguments.repetitions, arguments.gradlew)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
