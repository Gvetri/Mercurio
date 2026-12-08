# What a pull request must satisfy

Two required contexts stand between a pull request and `main`, and both must pass on the exact head
that is merged:

| Required context | What it verifies |
| --- | --- |
| `quality-gate` | The aggregate gate: every check declared in `.github/quality-gate/required-checks.txt` reports the outcome its event expects, so one failing, missing, or misrouted check fails it. [Quality gates](../quality-gates.md) lists the checks and the routing. |
| `pr-template` | The body carries the four template headings, each as a line of its own, verbatim; a pull request authored by `dependabot[bot]` is exempt, because Dependabot writes its own body. |

`.github/scripts/verify-repository-conformance.py` reads the ruleset back and fails when either
context stops being required, and it runs the body check for a Dependabot author, another bot, and a
human, so an edit that widens or drops the exemption fails the gate.

## The body check

`pr-template` runs on `opened`, `edited`, `reopened`, `ready_for_review`, and `synchronize`. An edit
re-runs it alone: `quality-gate` has no `edited` trigger, so editing the body never re-runs the
aggregate and never replaces its verdict on the head. The body check declares no concurrency block, so
a re-run never cancels the earlier one: every run ends with a verdict for the body it read.

The four headings, verbatim:

- `## Summary`
- `## Testing`
- `## Risk`
- `## How to revert`

The check reads those four headings and nothing else in the body, so content under a heading is the
reviewer's and a heading written verbatim passes before its section is filled in.

A Dependabot pull request is exempt: Dependabot writes its own release-note body and cannot author
the headings, so the required context would keep a green dependency update blocked. The exemption is
the exact `dependabot[bot]` identity and nothing else, so a body authored by anyone else, or an
author the event does not name, must still carry every heading. The job always runs, because a
skipped job does not satisfy a required check.

## Closing keywords and issue hygiene

The tracker reads the body as well as the reviewer does. When the body contains a closing keyword
directly followed by an issue number, GitHub closes that issue the moment the pull request merges.
The keywords are `close`, `closes`, `closed`, `fix`, `fixes`, `fixed`, `resolve`, `resolves`, and
`resolved`, case-insensitive. Give each issue its own keyword, separated by commas or spaces
(`Closes #399, fixes #401`).

The match is literal and scans the whole body: it fires from ordinary prose and from a table cell,
but not from inside a code span: `` `close #399` `` in backticks does not close #399 in the body, so
quoting the phrase that way does protect the issue. Write a keyword beside a number in plain prose
only when the merge should close the issue; a keyword in prose stays live even when negated or
placed in a heading — the match does not read intent. The commit that lands on `main` is scanned as
raw text, backticks and all, and this repository merges by squash with the pull-request title as the
commit subject, so a keyword and a number in the title close the issue just the same.

When the merge leaves one manual step behind, do not point a closing keyword at that issue. Name the
step with a word that is not a keyword, such as `Refs #399`, and spell the step out in the issue
itself, so the issue stays open until the step is done. If an issue has already closed too early,
reopen it with `gh issue reopen <number>`, then comment the merge commit SHA and the step that
remains, so the record shows why it reopened.

## The design section is reviewer material

The template's `## Design evidence` section is not one of the four required headings, and no check
reads it, so its presence never changes the `pr-template` verdict. It is requested only for a diff
that touches a designed surface — a screen or component a user can see — and a diff that touches
none writes `Not a design change` in its place. [Design delivery](../design-delivery.md) defines a
designed surface and states what the section carries.

## The review record

A change is reviewed on two axes before it is offered for merge: **Standards** (does it follow the
repository's documented standards?) and **Spec** (does it do what the issue asked?). The verdicts
reach the pull request itself, as one comment, so a later reviewer continues from the record instead
of re-deriving the review, and the merge stays auditable after the session that ran it is gone.

The record is required on every merged pull request. One author is exempt: `dependabot[bot]`, whose
pull requests carry a generated body and no reviewed diff of our own. Every other author, including
the operator and any agent, leaves the record before the merge; a merge without one is a delivery
defect, not a shortcut.

The record is one comment that carries, in order:

1. **Verdicts.** `Standards: PASS` or `Standards: CHANGES REQUESTED`, and the same for `Spec`, each
   pinned to the exact head SHA the review read. A review binds to that head: when the head moves,
   the record is stale, and the re-review posts a fresh record for the new head. The two lines are
   literal: the words `Standards:` and `Spec:` each start their own line, so a reader — and the
   retro that samples merged pull requests — can find them without interpreting prose.
2. **Applied findings.** Each finding the review raised that was then fixed, with what changed.
3. **Rejected findings.** Each finding that was not applied, with the evidence that refutes it, so a
   reader can re-check the rejection instead of trusting it.

The comment stands on its own: no session transcript, no thread elsewhere, nothing outside the pull
request needed to read the verdicts. A compliant record reads like this:

```
Review record — head `a31904a3`.

Standards: PASS
Spec: PASS

Applied findings:
- the loader retried on a cancelled job — it now discards the in-flight entry under NonCancellable.

Rejected findings:
- none.
```

The head, the two literal lines, the applied findings, and the rejected findings are all present; a
record that says `both axes pass` in prose fails this contract even when the review really did pass. It is a plain comment, never an approving GitHub review — the
protected branch requires zero approvals, and the deliverer's own approval would dress self-review up
as independent review. The required-approval count stays at zero.

## Blocked, behind, and mergeable

A pull request that reads green but cannot merge is in one of these `mergeStateStatus` states. Each
has one first fix:

| State | What it means | First fix |
| --- | --- | --- |
| Blocked (`BLOCKED`) | A required context has not passed on this head | Open that context's own log; a body failure is fixed by editing the body, and the edit re-runs `pr-template` alone |
| Behind (`BEHIND`) | The head is not up to date with `main`, which the ruleset requires | Update the branch from `main`, push, then wait for the gate to re-run on the new head |
| Dirty (`DIRTY`) | The head conflicts with `main` | Resolve the conflict, push, then wait for the gate to re-run |
| Mergeable (`CLEAN`) | Both contexts passed on this head and it is up to date | Squash-merge, and let the merged branch be deleted |

The `mergeable` field answers a narrower question: `true` means no conflict, and `null` means GitHub
is still computing the merge state, so read it again rather than treating it as a failure. A failing
check the ruleset does not require does not block the merge; only the two contexts above do.
