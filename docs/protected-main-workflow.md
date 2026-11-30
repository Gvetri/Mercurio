# The protected main branch and the pull-request workflow

`main` is protected by the repository ruleset `Main`. Every change lands through an issue-scoped
branch and a pull request, and the protected branch accepts a merge only when the current head of
that pull request passed both required contexts: the aggregate `quality-gate` status and the
`pr-template` body check. [What a pull request must satisfy](agents/pull-request-checks.md) names
what each verifies.

## Rules enforced on `main`

| Rule | Value |
| --- | --- |
| Pull request before merging | Required; direct pushes are refused for every account, administrators included |
| Merge strategy | Squash only. Merge commits and rebase merges are disabled on the repository as well |
| Required statuses | Two: `quality-gate`, the aggregate check of the workflow below, and `pr-template`, the body check |
| Required approvals | Zero, because one operator maintains the repository |
| Stale reviews | Dismissed when a new commit arrives |
| Up-to-date branch | Required, so the status describes the head that is merged and not an older result |
| Branch deletion and force push | Prohibited |
| Bypass actors | None, so no account or role can skip a rule |

A merged pull request deletes its branch. Auto-merge may be enabled on a ready pull request, and the
merge then happens only once both required statuses are green for the exact current head. GitHub
refuses to merge a draft pull request at all.

## Branch names

Use one issue-scoped branch per change, in the form `<type>/<issue>-<short-description>`, for example
`feat/25-protected-main-workflow`. The type is the Conventional Commit type of the change.

## Review routing

The pull-request review routes on the owner list in `CODEOWNERS`: a pull request authored by a
listed owner is reviewed automatically, and a pull request authored by anyone else needs a listed
owner to request the review.

## What the workflow runs

`.github/workflows/quality-gate.yml` runs on a pull request, a push to `main`, a nightly schedule at
02:00 UTC, and a manual dispatch. A pull request triggers on `opened`, `synchronize`, `reopened`,
`ready_for_review`, and `labeled`: each listed activity except a non-`run-maestro` label starts a run
that re-evaluates the head as it is at that moment, so a result from an earlier state of a pull
request never stands for the current one, and adding the `run-maestro` label starts the labeled
emulator suites on an open pull request. A title edit and converting a pull request to a draft change
no code, so they start no `quality-gate` run; the body check has its own `edited` trigger, so an edit
of the title or the body re-runs `pr-template` alone. Adding any other label starts only a no-op run
whose validation jobs report `skipped` while its aggregate re-reports the decision of the newest
completed `quality-gate` check run on that same head, so the last completed gate stays authoritative
and a label can neither clear a failed gate nor block a green one.

With `cancel-in-progress: true`, pull-request runs group per pull-request number and push runs group
per ref: a newer run supersedes the obsolete run of the same pull request or ref. Scheduled runs
keep sharing the per-ref group. A hand-started run instead groups on its own run id, so a push cannot
cancel a validation the Nightly started, and separate hand starts cannot cancel one another; a
`labeled` run without the `run-maestro` label groups on its own run id too, so its no-op result never
cancels an in-flight gate.
Results are published per check, and `quality-gate` is a required status. On a run that validates the
head, the aggregate fails unless every check declared in `.github/quality-gate/required-checks.txt`
reports the outcome the event expects; on a non-maestro label run it instead fails unless the newest
completed `quality-gate` check run on the same head carries a pass conclusion, so a no-op result is
never more permissive than the gate it mirrors. A run that a newer run supersedes publishes its
aggregate as `cancelled`, not as `failure`: the aggregate job runs only while the workflow is not
cancelled, so the superseding run owns the required check for that head. A cancelled run never
satisfies the mirror, because `cancelled` is not a pass conclusion.

| Run | Checks that execute | Checks that stay skipped |
| --- | --- | --- |
| Ready in-repository pull request | The complete gate: `formatting`, `static-analysis`, `detekt`, `unit-tests`, `entry-async-determinism`, `fixture-descriptor`, `fixture-lifecycle`, `fixture-contract`, `android-build`, `architecture-check`, `compose-jvm-tests`, `conformance`, `commit-message`, `draft-validation`, `fork-guard`, `ui-paths` | `api24-instrumentation` unless the pull request carries the `run-maestro` label or modifies a declared UI path, `maestro-journeys` unless it carries the label (next row), `entry-async-determinism` unless the head adds or changes an entry async test class, and `coverage-mutation` on every pull request; `buildsrc-contracts` unless the head changes `.github/**` or `buildSrc/**` files |
| Ready in-repository pull request labeled `run-maestro`, or modifying a declared UI path | The complete gate plus `api24-instrumentation`; `maestro-journeys` only when the label is present, with its three shards starting in parallel with `api24-instrumentation` while its aggregate still requires the device check to pass; `buildsrc-contracts` when the head changes `.github/**` or `buildSrc/**` files | `buildsrc-contracts` otherwise, `maestro-journeys` on a head that modifies a declared UI path without the label, `entry-async-determinism` unless the head adds or changes an entry async test class, and `coverage-mutation` on every pull request |
| Ready in-repository pull request whose every changed file is documentation | `draft-validation`, `conformance`, `commit-message`, `fork-guard`, `ui-paths` | Every heavy check, `entry-async-determinism`, both emulator suites, and `buildsrc-contracts` (a documentation head changes no CI or build-logic file), unless the pull request carries the `run-maestro` label, which starts the heavy checks and the emulator suites but not `buildsrc-contracts` |
| Ready in-repository pull request whose every changed file is a build or dependency file (`gradle/**`, any `*.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`) | `formatting`, `static-analysis`, `detekt`, `unit-tests`, `fixture-descriptor`, `fixture-lifecycle`, `fixture-contract`, `android-build`, `architecture-check`, `compose-jvm-tests`, `conformance`, `commit-message`, `draft-validation`, `fork-guard`, `ui-paths` | `coverage-mutation`, `entry-async-determinism`, `buildsrc-contracts`, and both emulator suites, unless the pull request carries the `run-maestro` label, which starts the emulator suites but never `coverage-mutation` or `buildsrc-contracts` on a dependency-only head |
| Draft in-repository pull request | `draft-validation` (`formatCheck` and `:app:lintDebug` only), `fork-guard`, `ui-paths` | Every other check |
| External-fork pull request | `fork-guard`, `ui-paths` | Every other check |
| Push to `main` | JVM, static detekt, fixture, architecture, coverage/mutation and conformance validation; `ui-paths` classifies the pushed range; `buildsrc-contracts` aggregates three parallel buildSrc self-test shards when the pushed range changes a `.github/**` or `buildSrc/**` file, and an app-only push skips it; `android-build` compiles debug/release Kotlin without packaging the application | `api24-instrumentation`, `maestro-journeys`, `entry-async-determinism`, `draft-validation`, `commit-message`, `fork-guard` |
| Nightly validation, manual validation | The complete gate plus `api24-instrumentation`, which runs in parallel with the `maestro-journeys` shards; the journey aggregate requires the device check to pass | `entry-async-determinism`, `draft-validation`, `commit-message`, `fork-guard` |

The emulator suites are opt-in on pull requests, and the journey suite is opt-in by label alone. A
ready in-repository pull request runs `api24-instrumentation` when the `run-maestro` label is present
or when the `ui-paths` detector reports that the head modifies a declared UI path
(`app/src/main/**`, `feature/entry/presentation/**`, `feature/entry/wiring/src/main/res/**`,
`fixtures/mercurio/journey/**`). `maestro-journeys` starts only when the label is present; its three
shards start in parallel with `api24-instrumentation` and do not wait for it, while the journey
aggregate still requires the device check to pass, so a build or device-suite failure still fails the
gate. A pull request without the label reports `maestro-journeys` as `skipped` even when it modifies a
declared UI path, and the aggregate requires exactly that routing; the label on a draft or an
external-fork pull request starts no validation, and its aggregate still reports the decision that
exact head holds. [The journey suite](deterministic-emulator-journeys.md#requesting-the-journey-lane)
lists the key areas that need the label.

`coverage-mutation` is a main-line and nightly signal: it runs on every `push` to `main`, on the
nightly schedule, and on manual dispatch, and it reports `skipped` on every pull request, whatever
the head contains and whether or not it carries a label. The aggregate requires exactly that. A
covered production change must therefore regenerate and verify its coverage and mutation evidence
locally before review; [the local quality-gate recipe](agents/local-quality-gate.md#the-staleness-convergence-recipe)
has the commands.

A documentation-only pull request takes a fast path from the opened event. When the `ui-paths` job's
changed-file answer shows that every changed file of the head is a Markdown file outside `.github/`
or a file under `docs/**`, the heavy lanes report `skipped` and the aggregate requires exactly that
routing; the `run-maestro` label keeps precedence and starts the heavy and emulator lanes on a
documentation-only head too. `coverage-mutation` reports `skipped` on every pull request regardless. The classification is deliberately conservative — code, resources,
build files, and especially `.github/**` route the full gate. A push consults the decision only for
the `buildsrc-contracts` lane: a push that changes a `.github/**` or `buildSrc/**` file runs the
buildSrc self-test, and an app-only push skips it. A nightly schedule and a
manual dispatch never consult the decision, so the Nightly signing chain always validates the exact
`main` tip with the complete gate. An unreadable changed-file answer fails closed: on a pull request
the detector job fails, the heavy lanes run, and the aggregate reports the failure; on a push,
an unreadable changed-file answer runs it, so the self-test still observes the pushed range.

On the nightly schedule, when `unit-tests`, `compose-jvm-tests`, `api24-instrumentation`,
`maestro-journeys`, or `coverage-mutation` does not succeed, the `create-nightly-failure-issue` job
creates or updates one issue from run metadata only: it never downloads or copies test logs into
public issue content, and it reads the exact issue back after the write. The issue carries the
`ready-for-agent` label and the `<!-- nightly-run:<id> -->` marker, so the scheduled fixer takes it
like any other nightly report. The lane is deliberately not a check. It is the only
job that requests a write scope, and it runs on the schedule alone, so no write token ever reaches
pull-request code.

Failure evidence uploaded by the test and device lanes is redacted by
`.github/scripts/redact-test-reports.py` before upload; the image artifacts uploaded alongside it,
such as the Compose lane's Roborazzi PNG comparison files and the journey screenshots, do not pass
through that script. The Android instrumentation lane publishes its failure artifact only after
its sanitization step completes, and uploaded evidence is retained for 14 days.

A merge does not package or publish an application APK or generate a product version.
Signing-policy tests may create minimal disposable APK fixtures; those are not application
builds or distribution artifacts. [The separate Nightly workflow](nightly-releases.md)
captures the current `main` tip, skips an already published source, and dispatches full
validation on `main`. Only that exact successful validation permits signing and publication.

`draft-validation` runs for every in-repository pull request: on a draft it is the whole validation,
and on a ready pull request it adds a fast formatting and lint result beside the complete gate. The
aggregate also requires that a pull request targets `main`, so a pull request against another branch
fails even when its checks pass. For an external-fork pull request the aggregate fails closed: the
head never ran the complete gate, so it must never hold a passing `quality-gate` status.

## Merging

A pull request may be merged or auto-merged only when all of the following hold:

- it is ready for review, not a draft;
- it targets `main`;
- its exact current head passed both required statuses, and the branch is up to date
  with `main`;
- it comes from the repository itself, because an external-fork head never holds a passing
  `quality-gate` status;
- it is merged with a squash merge, which is the only enabled strategy.

The squash merge writes the pull-request title onto `main`, so the title and every commit the pull
request carries must be a Conventional Commit. `.github/scripts/verify-conventional-commits.py`
checks both and accepts the declared types `build`, `chore`, `ci`, `docs`, `feat`, `fix`, `perf`,
`refactor`, `revert`, and `test`, with an optional lower-case scope, an optional `!`, a non-empty
description, no trailing period, and a subject within 100 characters. Merge, revert, `fixup!`, and
`squash!` subjects are exempt.

## External forks

An external-fork pull request is untrusted input, so it never runs the complete gate:

- its run is read-only and secret-free, and the workflow declares no secret for any event;
- the repository requires maintainer approval before a run from an external contributor starts, so no
  external change consumes runner time on its own;
- only `fork-guard` executes, and it reports which handling applies;
- the aggregate fails closed, so an external head never holds a passing `quality-gate` status, and
  neither an automatic nor a manual merge of the fork head is possible;
- external-fork artifacts are not release or compatibility inputs;
- a maintainer validates the change by carrying it onto an in-repository branch, where the complete
  gate runs against a commit-verified head, and merges that pull request explicitly. That explicit
  merge is the only merge an external change can lead to.

## Verifying the configuration

The rules above are configuration rather than code, so `.github/scripts/verify-repository-conformance.py`
reads the enforced rules, the active rulesets and their bypass actors, and the workflow declaration
back from the GitHub API, and fails when a rule is missing, weakened, or replaced by a bypass. The
`conformance` check runs it on every push, ready pull request, nightly run, and manual run.

The same check also runs `.github/scripts/release-signing.py environment` and
`nightly-environment` with read-only `actions` access. It verifies the `release`
environment's required human reviewer and the absence of approval/wait gates in
`nightly`. Both require disabled administrator bypass, a main-only branch policy,
and protected `main`. Missing, changed, or unreadable settings fail the check; no signing
secret is exposed to validation.
See [Protected Android release signing](release-signing.md) for the separate signing workflow.

The repository Actions settings need the Administration permission, which a workflow token cannot
hold, so the owner verifies them explicitly:

```text
GITHUB_REPOSITORY=Gvetri/Mercurio GITHUB_TOKEN="$(gh auth token)" \
  python3 .github/scripts/verify-repository-conformance.py --owner
```

Without `--owner` the check verifies everything a read-only credential can read: the enforced rules
and the rulesets' bypass actors, the required statuses, the required-check declaration, the declared
read-only token scope, and the absence of secrets.

## The contracts are themselves tested

`buildSrc/src/test/kotlin/org/mercurio/client/buildlogic/QualityGateConfigurationTest.kt` pins
the workflow contracts, and `.github/scripts/tests/test_protected_main.py` and
`.github/scripts/tests/test_test_jobs.py` pin the routing, the aggregate gate, the commit-message
check, and the conformance check. The workflow-contract suite runs as three parallel shards
behind the `buildsrc-contracts` umbrella job, so a change to the workflow that contradicts a
documented rule fails the gate; the umbrella fails when any shard fails, and the critical-path
target is 12 minutes or less. See [Quality gates](quality-gates.md) for the declared checks and
thresholds.
