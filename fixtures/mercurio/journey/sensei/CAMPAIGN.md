# Droidsim parity campaign (branch `test/693-droidsim-parity`)

Goal: make the 26 non-capability failures pass on droidsim. `error-reporting` stays failing
(capability: `openLink` needs an external intent resolver droidsim does not have).

Rule: a test passes only when **flow + JourneyVerifier both pass** on the same YAML Maestro
runs. No weakened assertions, no skips, no inflated timeouts. The 15 currently passing must
stay passing.

## What the evidence already proves

- **All 26 failures are addressability/interaction gaps, not app-logic bugs.** The first error
  in every failing log is a node the engine cannot address. Only one failure is a capability.
- 13 distinct labels cover all 26 tests, so there are 13 fixes, not 26.

| label (distinct) | tests | finding |
| --- | --- | --- |
| `Settings` | 7 | FIXED: the control is a clickable `Box`; droidsim exposes only its child `Text` (`::`). Description moved to the leaf `Text` in `SessionListPaneHeader.kt`. `accessibility-controls` and `empty-sessions` now PASS. |
| `.*· streaming`, `.*· failed` | 4 | After the send tap the composer is empty but no run starts. Verifier: `Stopped Run was observed 0 times`. Interaction gap, see composer probe below. |
| `Add gateway` | 2 | Entry point for a second gateway not addressable; same class as `Settings` (label on a container, not on the exposed node). |
| `gateway :: offline` | 1 | Status text rendered only in the offline state the flow cannot reach. |
| `Show credential` | 1 | Toggle label; likely on a container node. |
| `DeepSeek V4 Flash`, `Server default` | 2 | Model picker rows; the picker screen is reached, rows are not addressable. |
| `Clear search` | 1 | Search affordance not exposed while the field is empty. |
| `APPROVAL NEEDED`, `Session title`, `First reply lands`, `Stable result` | 4 | Result/state labels that only exist after a run completes; blocked by the send gap. |

## Composer probe (done live on `journey-composer-stop`)

Dump of the composer screen:

- `EditText` `[99,2246 .. 820,2372]`, `clickable=true`, `text=""` — the input itself
- `TextView` "write a message" `[99,2281 .. 404,2336]` — placeholder, inside the EditText
- `View` desc **"Send message"** `[846,2221 .. 1022,2347]`, `clickable=false` — the send control
- `TextView` "[ send ]" `[846,2260 .. 1022,2308]` — the visible mark

Driving it by hand works:

```
ctl input tap 459 2309  -> handled=19/19
ctl input text probe123 -> commitText ok
dump                    -> EditText text='probe123' focused=True
```

So focus and text input are fine. The gap is that the flow's send tap does not produce a run:
after the send the composer is clear and the verifier observes zero runs. Next to check: whether
the `[ send ]` tap lands on the send `View` (which droidsim reports as not clickable) and whether
the composed send is gated on `composer.sendEnabled` — a disabled send would swallow the tap and
leave the screen exactly as observed.

## Next actions, in order

1. Composer: confirm the send control's enabled state at tap time; if disabled, find why the text
   was not committed to the composer state (text present in the EditText but not in state).
1b. RULED OUT: the send control is `enabled=true` in both the empty and the typed dump, so the
   tap is not being swallowed by a disabled button. The send `View` reports `clickable=false`,
   yet a manual tap on the *text field* focuses and commits text fine. Next: tap the send
   `View` by point in the same live session and check whether a message POST reaches the
   gateway; if the point tap works and the label tap does not, the label's own node is
   intercepting the touch.

1b. RULED OUT: the send control is `enabled=true` in both the empty and the typed dump, so the
   tap is not being swallowed by a disabled button. The send `View` reports `clickable=false`.
   Next: tap the send `View` by point in the same live session and check whether a message POST
   reaches the gateway; if the point tap works and the label tap does not, the label's own node
   is intercepting the touch.

2. Apply the same leaf-semantics fix as `Settings` to `Add gateway`, `Show credential` and the
   model-picker rows.
3. Settings rows below the fold: swipe before the assertion (flow change valid in Maestro too).
4. Re-run the full 42 after each cluster and record videos for the previously missing tests.

## Composer: focus is lost when send is touched

Live evidence from `journey-composer-stop`:

- tap the field, then type -> `commitText ... AndroidComposeView (inputType=0x228001) ok`,
  dump shows `EditText text='probe123' focused=True`. Works.
- tap the send control, then type -> `commitText ... DecorView (BaseInputConnection,
  no editor: text becomes key events)`. The field is no longer focused.

So the composer only accepts text while it holds focus, and the send control takes focus away.
A flow that taps send before the text is committed, or that taps around the composer, will
silently type into nothing and send an empty composer. `[ send ]` is also a child node of the
send control, and the control is reported `clickable=false` while `enabled=true`.

Next experiment, in one session: type first (field focused), then a single point tap at the
send control centre (934, 2284), then read the gateway log for a message POST. That
distinguishes "send never pressed" from "pressed but nothing composed".

## Result of the focus wait (negative)

Sensei now waits up to 2 s for a focused `EditText` before typing. `composer-stop` still fails
the same way: the composer is empty at the `.*· streaming` wait and the verifier reports
`Stopped Run was observed 0 times`. So the text is not the blocker.

Remaining candidate, untested: the send control. It is `enabled=true`, `clickable=false`, with
`[ send ]` as a child. Either the tap is absorbed by the child node, or the app's
`composer.sendEnabled` is true only after the field reports a non-empty value that the
droidsim input path does not deliver to Compose state (the EditText text updates, the
`ChatComposerState` may not). Discriminating test: with text present and the field focused,
point-tap (934, 2284) and watch the gateway log for a message POST.


## Correction: the composer works; the run states do not

`confirmed-send` was measured three times back to back after the gateway-log race was fixed:
PASS 2272 ms, PASS 2259 ms, PASS 2387 ms, verifier green each time. So typing and sending are
sound on droidsim.

The six journeys that swing are the ones that wait for a running state after a send
(`.*· streaming`, `.*· failed`, `Active partial`, `Stable composer result`, `Additive result`).
They are not flaky because of the composer; they fail because the run state does not appear.
Investigate the streaming path (SSE handling in the app on droidsim), not the input path.

Harness fix: the gateway readiness check now polls up to 6 s for `journey-gateway-endpoint=`
instead of reading the log once, which was the cause of a spurious "gateway did not announce
the scenario" failure.


## Neon verdict (independent, blind brief) — confirmed

Root cause of the send failure: Sensei ignored the `enabled` attribute and tapped 2-3 ms after
`inputText`, while Compose enables `[ send ]` only on the next frame (measured +17.91 ms).
Timing proof: commitText at 01:28:04.629, tap at 01:28:04.632.

Engine fix landed in Sensei (generic, no app knowledge): nodes carry `enabled`, a disabled
container disables its descendants, and a tap waits up to 500 ms for the control to enable.
Measured after the fix: `live-streaming` FAIL -> PASS (2.2 s), `accessibility-controls` PASS
(3.6 s), `composer-stop` advances past the send and stops at the secondary race below.

## Secondary race, still open (harness-side, not the app)

`composer-stop.json` uses `hold_open=true` + `finalize_on_disconnect=true`. After `[ stop ]`,
`JourneyGatewaySse.writeKeepAliveEvents()` sleeps `HOLD_OPEN_KEEPALIVE_MILLIS = 500L` per
keepalive write, so the disconnect is only detected at ~+1067 ms. The app shows
`[ refresh history ]` at +162 ms, and tapping it before +1067 ms opens a second SSE stream
(opened=2) and the journey stays in `run stop · streaming` forever. Tapping after the close is
detected reaches `idle` and the verifier passes.

Fix belongs in the Mercurio journey fixture gateway (detect socket EOF instead of waiting for
the next keepalive write, or shorten the disconnect detection) — not in the app, and not in
the shared YAML.

## Maestro leg: real cause was a missing install (corrects the earlier guess)

The handoff guessed the harness dropped `${GATEWAY}`. It does not: `run_maestro()` passes
`-e GATEWAY=... -e GATEWAY_HOST=...`. The uniform 5.2-5.9 s `verify=FAIL` was
`Unable to launch app org.mercurio.client` — the APK had **never been installed** on
`emulator-5554`.

Fixed in the harness: `prepare_device()` installs the APK with
`adb install --no-streaming -r` and, when the device lacks them, installs the pinned Maestro
driver APKs extracted from `maestro-client.jar` — exactly what
`.github/scripts/journey-run.sh` does. Smoke result: `session-list-first` flow=ok 32.6 s,
verify=ok.

Second harness defect: Maestro writes `takeScreenshot` files into its process CWD, so every
run dropped PNGs into the repo root (361 PNGs are already tracked there).
`run_maestro()` now runs in a per-journey directory under `artifacts/`.

AVD hygiene: `Maestro_ANDROID_medium_phone_android-35` carries stale apps from other projects
(`com.vrecords.apps.ledger.app`, `com.vrecords.apps.distributor.app`). When a flow sends BACK
with no IME up, Android resumes the previous task, so `cache-run-isolation` failed with the
ledger screen in the foreground. Re-run it on a clean stack before quoting a Maestro result.

## composer-stop: the stop tap never reaches the app (corrects the SSE theory)

The earlier theory (client disconnect race in the fixture SSE) is wrong. Measured on droidsim with the
gateway telemetry captured directly after the flow:

- `stop_requests: 0` — the app **never sent** `POST /v1/runs/{id}/stop`. With no stop, the fixture keeps
  the observation stream open by design, so the run stays `streaming` and the `[ refresh history ]` tap
  opens a second stream. The SSE timing is a consequence, not the cause.
- Sensei's tap for `[ stop ]` was `(923, 1997)`. The stop label sits at `y 1879..1927` and its clickable
  container at `y 1840..1966`; `1997` is below both, in the gap before the stale hint at `y 1980..2063`.
  So the tap hit nothing.
- A direct tap at the container centre `(923, 1903)` over the droidsim control socket also produced no
  stop request, at a moment when the same run line offered `[ refresh history ]` at `x 593..1011`,
  `y 1879..1927` — a tap there did produce requests. Taps reach the app; this specific target does not.

Working hypothesis for the engine defect: the label `[ stop ]` retargets to the nearest clickable
ancestor, and that ancestor also contains the hint row below it, so the ancestor's centre falls between
the two children. The gap y=1997 is exactly the centre of `1840..2155`.

Fix direction: when retargeting a label to a clickable ancestor, keep the tap point inside the label's own
bounds (or its row) instead of using the ancestor's centre. Generic, no app knowledge. Not implemented yet.

## Benchmark: both engines on the same 42 journeys (2026-12-13)

Sensei on droidsim, `--timeout 12000`. Maestro 2.10.0 (the version the repo pins) on the
`Maestro_ANDROID_medium_phone_android-35` AVD (API 35 google_apis), `--timeout 45000`.

| engine | pass (flow + verify) | flow time |
| --- | --- | --- |
| Sensei / droidsim (now) | **34/42** | **425.3 s** |
| Sensei / droidsim (after the first fixes) | 29/42 | 430.9 s |
| Sensei / droidsim (first measurement) | 26/42 | 530.5 s |
| Maestro / emulator API 35 | 36/42 | 2097.9 s |

Engine work that moved the number, all in Gvetri/Sensei:

- `97efd44` — settle after every scroll (text, id and bounds must agree twice), so a tap never
  uses bounds from a frame that has already moved.
- `b1e237e` — `launchApp` is real: quit the socket, wait for the instance to exit, spawn again on
  the same data directory and reconnect. Five journeys relaunch to test state restoration.
- `cc885f7` — `openLink` uses the socket's own `am` (the CLI form was a usage error); `eraseText`
  uses the host IME's deleteSurroundingText (KEYCODE_DEL is ignored by a Compose field); a
  selector's relative `point: "90%,50%"` is applied to the node's bounds.
- `dbed686` — `scrollUntilVisible` requires the target fully on screen; a half-visible row has its
  centre outside the viewport, so the next tap hit the clipped edge.
- `026c04c` — `clearState: true` wipes `data/data/<pkg>` and `data/user_de/0/<pkg>` before the
  restart, so a journey no longer inherits the previous one's state.

Fixed journeys: `composer-stop`, `pagination-search`, `settings-cache-clear`, `diagnostics-recording`,
`connection`, `cache-run-isolation`, `failed-offline-send`, `offline-cache-read`, `settings`
(alone), `explicit-retry`.

Still failing (7 + 1):

`cache-clear-repopulates`, `error-reporting`, `model-picker-advertised`, `model-picker-refusal`,
`session-lifecycle`, `settings` (in-suite only), `sse-idle-gap-streaming`, `text-settings`.

- `error-reporting`: `openLink` now reaches the app, which shows "Error report capture failed" — the
  report path itself fails on droidsim. No longer a runner capability gap.
- `model-picker-advertised`, `text-settings`: the app's drop-down/sheet closes between the open and
  the option tap inside a full suite.
- `session-lifecycle`: droidsim cancels a held touch (`input down` … `up`), so `longPressOn` is
  intermittent; the rename steps themselves now pass.
- `cache-clear-repopulates`, `model-picker-refusal`: the app stays `gateway :: connected` where the
  journey expects the offline state.
- `sse-idle-gap-streaming`: the app reaches `idle` without ever showing `· stale` during a 12 s
  silent gap.


Fixed and verified on Sensei after the first table:

- **`composer-stop`** — the fixture's hold-open keep-alive slept 500 ms between writes, so the
  client's own `[ refresh history ]` (≈400 ms after the stop) read the status before the disconnect
  was detected and stayed in its stale state. The keep-alive is now 25 ms. Journey passes in 2.4 s.
- **`pagination-search`, `settings-cache-clear`** — `scrollUntilVisible` returned while the list was
  still flinging, so the following tap used bounds from a frame that had already moved. Sensei now
  waits for two identical frames (text, id, bounds) after each scroll.
- **`diagnostics-recording`** — same scroll fix; passes alone, still fails inside the full suite
  (state left by the preceding journey), so treat it as open.
- **`Clear search`, `Show credential`** — description moved from the clickable container to the leaf
  `Text`, the pattern that fixed `Settings`.
- **`connection` / `session-lifecycle`** — the credential toggle and the rename field now carry
  stable tags, addressed with `id:`.

Still failing (12 fixable + 1 capability):

`cache-clear-repopulates`, `cache-run-isolation`, `connection`, `diagnostics-recording`,
`failed-offline-send`, `model-picker-advertised`, `model-picker-refusal`, `offline-cache-read`,
`session-lifecycle`, `settings`, `sse-idle-gap-streaming`, `text-settings` + `error-reporting`
(capability: `openLink`).

### The next engine gap: `launchApp` is a no-op

Five of the open journeys (`connection`, `cache-run-isolation`, `failed-offline-send`,
`offline-cache-read`, `model-picker-advertised`) relaunch the app mid-flow to test state
restoration. Sensei's `launchApp` does nothing, and `am force-stop` over the control socket tears the
whole instance down (`Connection reset by peer`). A real implementation must stop the instance, spawn
a new one on the same data directory and reconnect — that is the next unit of engine work.


Six Maestro failures, none of them the app:

- `cache-run-isolation`, `connection`, `failed-offline-send`, `model-picker-advertised`,
  `offline-cache-read` — these flows relaunch the app and then call `hideKeyboard`. On API 35 the IME is
  not up, so BACK exits the app and the launcher (or a stale third-party app) becomes foreground. The
  failed-step hierarchy proves it. All five pass on the CI-matching API 24 AOSP image.
- `run-control` — failed only on an intermediate fixture build (it broke the `Stopping…` transient);
  green on the CI-matching image with the final build.

So on the reference device Maestro is 42/42 for this flow set; the honest comparison of engine
capability is 26/42 (Sensei) against a green Maestro baseline, and 530 s against 2098 s of flow time.

Eleven journeys pass on Maestro but not on Sensei: `cache-clear-repopulates`, `composer-stop`,
`diagnostics-recording`, `error-reporting` (capability: `openLink`), `model-picker-refusal`,
`pagination-search`, `session-lifecycle`, `settings`, `settings-cache-clear`, `sse-idle-gap-streaming`,
`text-settings`.

Evidence: `artifacts/maestro-journeys/maestro-2.10.0.json`, `artifacts/maestro-journeys/api24-*.json`,
`artifacts/sensei-journeys/sensei.json` (all under the repository's gitignored `artifacts/`).


