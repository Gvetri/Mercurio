# Sensei journey lane

Runs the repository's deterministic journeys on **droidsim** with
[Sensei](https://github.com/Gvetri/Sensei) instead of an emulator + Maestro.

This lane changes no product code. It adds a debug-only TLS allowance for host loopback,
parameterises the gateway host in the existing flows, and provides a runner that reuses the
repository's Journey Gateway and Journey Verifier exactly as the CI lane does.

## What changed

| Path | Change |
| --- | --- |
| `app/src/debug/res/xml/journey_network_security_config.xml` | also trust the journey CA for `127.0.0.1` and `localhost` (the certificate already carries both SANs); debug source set only |
| `fixtures/mercurio/journey/flows/*.yaml` | the gateway address is `${GATEWAY}` (and `connection.yaml` asserts `${GATEWAY_HOST}`) so one file runs on both engines |
| `fixtures/mercurio/journey/sensei/run_journeys.py` | per-journey orchestrator: scenario gateway, health probe, flow run, verifier, teardown |

No release behaviour changes: the network config lives in `src/debug`.

## Run

```bash
# one journey on droidsim
python3 fixtures/mercurio/journey/sensei/run_journeys.py \
  --engine sensei --repo "$PWD" \
  --flows fixtures/mercurio/journey/flows \
  --scenarios fixtures/mercurio/journey/scenarios \
  --apk app/build/outputs/apk/debug/app-debug.apk \
  --keystore fixtures/mercurio/journey-tls/journey-gateway.p12 \
  --classpath-file fixtures/mercurio/runner/build/journey-classpath.txt \
  --sensei "$(command -v sensei)" \
  --gateway https://127.0.0.1:18443 --gateway-host 127.0.0.1:18443 \
  --only session-list-first

# the same journeys on the emulator with Maestro
python3 fixtures/mercurio/journey/sensei/run_journeys.py \
  --engine maestro ... \
  --gateway https://10.0.2.2:18443 --gateway-host 10.0.2.2:18443
```

Prerequisites:

- `./gradlew :fixtures:mercurio:runner:journeyGatewayClasspath` (the runner writes the classpath file)
- `ANDROID_CLI_APKSIM=1` and the `android` CLI for the Sensei engine
- a booted emulator plus the journey CA in its system trust store for the Maestro engine

## Evidence

Each run writes `*-gateway.log`, `*-sensei.log` (or `*-maestro.log`) and `*-verify.log` per
journey, plus a JSON summary (`--json`). `--record DIR` additionally captures a frame after
every step for video evidence.

## Known gate: the onboarding form

`droidsim`'s accessibility tree flattens the "Add gateway" screen into a single merged
`EditText` whose children are the labels of *both* fields. A tap aimed at the credential label
therefore cannot focus the credential input, and typed text lands in the address field. The
journey fails at login on droidsim only; on the emulator the two fields are separate nodes and
the same flow passes.

Until droidsim exposes separate field nodes (or the app adds stable `testTag`s to the two inputs),
journeys that need the onboarding form stay on Maestro. This is the concrete case for the hybrid
model: identical YAML, engine chosen per journey.

## Measured pilot result (2026-12-13, engine 0.2)

Final score after the engine fixes below: **15 of 42 journeys pass**, in 591 s of flow time
(the first pass scored 5/42 at 917 s). Passing: `active-run-isolation`,
`capabilities-additive`, `capabilities-missing-required`, `confirmed-send`, `markdown-blocks`,
`markdown-links`, `message-fold`, `model-catalog-row-mismatch`, `model-picker-absent`,
`offline-session-list`, `pending-creation`, `session-list-first`, `stale-recoverable`,
`streaming`, `terminal-failure`.

Remaining failures cluster as:

- **7x a `Settings` entry that droidsim does not expose at all** (the session list shows only
  `mercurio`, `::`, `/`, `search sessions`, the rows, `+`, and the status line). All seven have
  a passing verifier, so this is purely a missing accessibility node.
- 4x behaviour: the verifier rejects the run (message-send journeys; the composer never takes
  focus on droidsim, so the typed text does not land).
- 2x `Add gateway`, 2x `.*· streaming`, 2x `.*· failed`, 1x `gateway :: offline`,
  1x `Show credential`, 1x `DeepSeek V4 Flash`, 1x `Server default` — locator gaps of the same
  kind.
- 1x `openLink`: droidsim cannot start an external intent.

Engine fixes that produced the 5 -> 15 jump, all in Sensei 0.2:

1. `tapOn` aimed at a label now retargets to the editable field that contains it, unless the
   label is clickable.
2. `assertVisible`/`tapOn` match the accessibility description (`desc`), not only `text`.
3. YAML single-quoted scalars stay literal, so `'\[ send \]'` is a regex with escaped
   brackets instead of a character class.
4. `tapOn` failures print every visible label and description, which is what made the
   remaining gaps diagnosable.

### Earlier note (superseded)

The first seven journeys all failed at the onboarding form (`accessibility-controls`, `active-run-isolation`,
`cache-clear-repopulates`, `cache-run-isolation`, `capabilities-additive`,
`capabilities-missing-required`, `composer-stop`). The Journey Verifier then failed because
no application request was recorded — the app never connected.

Evidence: `artifacts/sensei-journeys/evidence/onboarding-dump.json` and
`onboarding.png`. The dump has two `EditText` nodes:

- address field `[43,409 .. 1037,629]`, text `127.0.0.1:18443synthetic-token`
- credential field `[43,671 .. 1037,891]`, text empty

The tap aimed at the "Gateway credential" label lands inside the address field's area in
this hierarchy, so focus never moves and both strings are typed into the address.

Conclusion: the suite cannot run on droidsim until the credential input is addressable.
Two options, both small:

1. app-side (preferred): add `Modifier.testTag("gateway-credential")` (and
   `gateway-address`) plus `semantics { testTagsAsResourceId = true }` in the debug source
   set, then switch the two login taps in the flows to `id:` selectors — those work in
   Maestro and Sensei alike, so the flows stay shared;
2. engine-side: teach Sensei to prefer an `EditText` whose bounds contain the tapped label.

## Failure buckets (baseline 15/42)

Journeys are bucketed by cause, and a journey counts as passing only if both the flow and
the JourneyVerifier pass:

1. **Behavioural (19)** — the flow ran, the app/gateway did not do what the journey expects.
   Most are send journeys where droidsim never gives the composer focus.
2. **Capabilities (1)** — `openLink` needs an external intent that droidsim cannot resolve.
3. **ID cannot be found (7)** — the node exists in the app but not in droidsim's tree. Fixed
   by moving the settings control's `contentDescription` from its clickable `Box` to the
   child `Text`, which is the node droidsim exposes. `accessibility-controls` and
   `empty-sessions` then pass unchanged; the rest now fail later, on rows below the fold.
4. **Unknown (0)** — nothing failed for an unclassified reason.

Evidence videos: `artifacts/sensei-journeys/accessibility-controls.{mp4,webp}` and
`settings-screen.{mp4,webp}`, rebuilt from Sensei's per-step frames at real pacing.
