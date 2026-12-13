# Journey buckets (droidsim + Sensei 0.2, baseline 15/42)

Rule used: a journey passes only if BOTH the flow and the JourneyVerifier pass.
27 failures, each placed in exactly one bucket.

## 1. Behavioural (19)

The flow ran and the app/gateway visibly did not do what the journey expects; the
JourneyVerifier rejects the run. Most of these are message-send journeys: droidsim never
gives the composer focus, so typed text does not land and no request reaches the gateway.

`cache-clear-repopulates`, `cache-run-isolation`, `composer-stop`, `connection`,
`error-reporting`, `explicit-retry`, `failed-offline-send`, `interrupted-sse-refetch`,
`live-streaming`, `model-picker-advertised`, `model-picker-refusal`, `offline-cache-read`,
`run-control`, `session-lifecycle`, `sse-idle-gap-streaming`, `steer-mid-run`,
`terminal-success`, `unknown-run-closed`, `unknown-run-resolution`

## 2. Capabilities (1)

droidsim cannot perform the action at all.

- `error-reporting` — `openLink` needs an external intent; droidsim has no intent resolver.

## 3. ID cannot be found (7)

The journey names a node that droidsim does not expose. All seven had a PASSING verifier,
so the app was correct — only the accessibility tree was missing the node.

`accessibility-controls`, `diagnostics-recording`, `empty-sessions`, `pagination-search`,
`settings`, `settings-cache-clear`, `text-settings`

Cause found: the settings control is a clickable `Box` whose `contentDescription` sat on the
Box, while droidsim exposes only its child `Text` (the `::` mark). Moving the description to
the leaf `Text` fixed the lookup without touching the flow:

`feature/entry/.../SessionListPaneHeader.kt` — `modifier = Modifier.semantics { contentDescription = settingsDescription }`
on the Text inside the control.

After that change, with recording enabled: `accessibility-controls` PASS, `empty-sessions` PASS.
The other five now reach the Settings screen and fail later, on content that is below the
fold in droidsim (`Diagnostics stay on this device.*`, `Clear cached conversations?`,
`Clear search`, `140 %`) — a new, different gap, not the ID.

## 4. Unknown (0)

Every failure was classifiable from the flow log and the verifier output.

## Next blocker after the ID fix

Settings-screen rows that the journeys assert are not composed in droidsim's viewport; they
need either a scroll step before the assertion (a flow change that also keeps Maestro working)
or the same leaf-semantics treatment on those rows.
