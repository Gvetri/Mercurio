# Handoff — droidsim parity campaign (issue #693)

Everything is stopped: no emulator, no gateway, no sweep. Start fresh from this file.

## The job

Two goals from the operator, in this order of priority:

1. **Benchmark both engines on the same 42 journeys** — Sensei/droidsim vs Maestro/emulator,
   pass rate and wall time per journey. A green suite is NOT a prerequisite.
2. **Make all 26 non-capability failures pass** on droidsim, without weakening assertions.
   `error-reporting` stays failing: `openLink` needs an intent resolver droidsim lacks.

A pass means **flow AND JourneyVerifier** pass. Nothing weaker counts.

## State

- Repos: `Gvetri/Mercurio` (branch `test/693-droidsim-parity`, cut from
  `test/693-sensei-journey-lane`; merges back into the lane branch so #693 keeps one PR),
  `Gvetri/Sensei` (public, MIT, `main`).
- Engine binary used by the harness: build from
  `/home/stella/repos/github/Gvetri/Sensei` (or the scratch copy at
  `~/.hermes/cache/scratch/sensei/src/main_new.rs`, built with
  `~/.cargo/bin/rustc -O -o sensei_new src/main_new.rs`).
- Measured: **10/42** with the current APK on a full sweep; **15/42** on an earlier sweep.
  The difference is one harness race (fixed) plus the composer group. Unique tests observed
  green at least once: 17. Do not quote 15 or 17 as current — re-measure.
- Maestro side: **never run to completion**. Emulator `Maestro_ANDROID_medium_phone_android-35`
  boots in ~20 s; harness takes `--engine maestro --device emulator-5554` and the emulator
  reaches the host at `10.0.2.2:18443`.

## Do this first

```bash
cd /home/stella/repos/mercurio
git checkout test/693-droidsim-parity
./gradlew :app:assembleDebug :fixtures:mercurio:runner:journeyGatewayClasspath
export JAVA_HOME="$HOME/.sdkman/candidates/java/current" ANDROID_CLI_APKSIM=1
for p in $(ps -eo pid,args | grep "[J]ourneyGatewayMainKt" | awk '{print $1}'); do kill -9 $p; done
# Sensei
python3 fixtures/mercurio/journey/sensei/run_journeys.py --engine sensei --repo "$PWD" \
  --flows fixtures/mercurio/journey/flows --scenarios fixtures/mercurio/journey/scenarios \
  --apk app/build/outputs/apk/debug/app-debug.apk \
  --keystore fixtures/mercurio/journey-tls/journey-gateway.p12 \
  --classpath-file fixtures/mercurio/runner/build/journey-classpath.txt \
  --sensei <sensei> --gateway https://127.0.0.1:18443 --gateway-host 127.0.0.1:18443 \
  --timeout 12000 --evidence artifacts/sensei-journeys/sensei --json artifacts/sensei-journeys/sensei.json
# Maestro (boot the AVD first)
python3 fixtures/mercurio/journey/sensei/run_journeys.py --engine maestro ... \
  --device emulator-5554 --gateway https://10.0.2.2:18443 --gateway-host 10.0.2.2:18443 \
  --timeout 45000 --evidence artifacts/maestro-journeys/evidence --json artifacts/maestro-journeys/maestro.json
```

Then publish the table: journey | sensei ok/ms | maestro ok/ms.

## Engine fixes already landed in Sensei (generic, no app knowledge)

1. text matching includes accessibility `desc`
2. YAML single-quoted scalars stay literal (`'\[ send \]'` must not be unescaped)
3. a label tap retargets to its editable field only when the label is not clickable
4. `inputText` waits up to 2 s for a focused editable field
5. `tapOn` waits up to 500 ms for the control to report `enabled` (Compose enables one frame
   after the state change, measured +17.91 ms)

## Open work, in order

1. **Fixed: the benchmark** (both engines measured, table in `CAMPAIGN.md`).
2. **`composer-stop`:** the stop tap never reaches the app (`stop_requests: 0`); Sensei tapped
   `(923,1997)` while the control sits at `y 1840..1966`. Retarget the tap point into the label's own
   bounds, not the clickable ancestor's centre. Evidence in `CAMPAIGN.md`.
3. **Eleven parity gaps on Sensei**, largest first: `settings` (below-fold rows), `sse-idle-gap-streaming`
   (116 s), `model-picker-refusal`, `pagination-search`, `session-lifecycle`, `settings-cache-clear`,
   `text-settings`, `cache-clear-repopulates`, `diagnostics-recording`, `composer-stop`,
   `error-reporting` (capability: `openLink`).
4. Leaf-semantics fixes for `Add gateway` (`entry_action_add_connection`, `EntryStateToUiState.kt:24`)
   and `Show credential` (`connection_credential_show`, `GatewayConnectionFields.kt:191`) — the same
   pattern that fixed `Settings`.
5. Full sweep after each cluster, videos per journey, PR on Mercurio for #693.

## Traps

- A stale `JourneyGatewayMainKt` owns port 18443 and answers with another scenario's data.
  Kill it before every call. `confirmed-send` failed once for exactly this.
- `artifacts/` is gitignored; durable docs must live under
  `fixtures/mercurio/journey/sensei/`.
- Flow runs drop screenshots named `*-form-filled.png` into the repo root; they were swept out
  of git once already, and `.gitignore` now covers them.
- Sensei must stay app-agnostic. Never put Mercurio names, paths or assumptions in it.
- The Neon verdict (`google/gemini-4-neon`, Nous Portal) was the most useful input of the
  session: a blind brief, evidence only, no hypothesis. Repeat that pattern for hard cases.

## Buckets (original 27 failures, all classified)

19 behavioural · 1 capabilities (`error-reporting`) · 7 ID-not-found (all green now, five fail
later on below-fold content) · 0 unknown. Detail in `BUCKETS.md`, per test in `DIAGNOSIS.md`,
running state in `CAMPAIGN.md`.

## Maestro leg: solved — the APK was never installed

The earlier guess (the harness dropped `${GATEWAY}`) was wrong: `run_maestro()` passes
`-e GATEWAY=… -e GATEWAY_HOST=…`. Every journey had failed in ~5 s with
`Unable to launch app org.mercurio.client` because **no APK was installed** on `emulator-5554`.

The harness now does what `.github/scripts/journey-run.sh` does: `prepare_device()` installs the APK
with `adb install --no-streaming -r` and installs the pinned Maestro driver APKs from
`maestro-client.jar` when the device lacks them. It also runs each Maestro flow in a per-journey
directory under `artifacts/`, because `takeScreenshot` was dropping PNGs into the repo root.

Measured (Maestro 2.10.0, API 35 AVD): **36/42, 2097.9 s**. All six failures are environment
artifacts — five flows call `hideKeyboard` after a relaunch and BACK exits the app on API 35 (all
green on the CI-matching API 24 image); `run-control` failed only on an intermediate fixture build.
Against Sensei: **26/42, 530.5 s**. Table and analysis in `CAMPAIGN.md`.

## AVD hygiene

`Maestro_ANDROID_medium_phone_android-35` carries two stale third-party apps from September
(`com.vrecords.apps.ledger.app`, `com.vrecords.apps.distributor.app`). After a BACK that exits
Mercurio, Android resumes that app instead of the launcher, which is what made
`cache-run-isolation` look broken. They are force-stopped, not uninstalled.

