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
