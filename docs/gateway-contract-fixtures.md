# Gateway contract fixtures

The files under [`fixtures/mercurio/contracts`](../fixtures/mercurio/contracts) are
small, repository-owned evidence for the supported Public Beta Gateway boundary.
They are not generated from a running Gateway and they do not require a public
network, a provider, or a credential.

## Provenance

Each accepted JSON or SSE fixture contains exactly one `hermes_revision` field.
Its value must match the immutable provenance in
[`fixtures/mercurio/pinned-fixture.properties`](../fixtures/mercurio/pinned-fixture.properties).
The validator rejects a missing field, duplicate provenance metadata, an
`image_digest` field when `hermes_revision` is selected, or a value that does
not match the descriptor.

The provenance field is fixture metadata. It is outside the request or response
body that a future adapter sends to or reads from the Gateway.

## Supported boundary

The catalog defines the complete boundary for this issue. Future client
adapters must use these shapes and must not infer additional routes or fields.

| Area | Supported shape |
| --- | --- |
| Capabilities | `GET /v1/capabilities` with the `endpoints` table below |
| Connection authentication | Authenticated success and HTTP 401 authentication failure outcomes |
| Session list | `GET /api/sessions` with server `limit` and `offset`; the response is `{"object": "list", "data": [...], "limit", "offset", "has_more"}` |
| Session search | No general search parameter: the client filters the already-loaded rows locally by title and preview. The `title` query is an exact-title lookup, not a search surface. |
| Session last active | The list projection's `last_active` epoch-seconds value feeds the row's relative time label; a missing value renders the placeholder. |
| Session pagination | `offset` advances the window; `has_more` decides whether another page exists |
| Session create | `POST /api/sessions` with an optional title and an authoritative returned Session ID |
| Session open | The authoritative Session resource by Session ID (`GET /api/sessions/{session_id}`) |
| Session history | The authoritative history resource (`GET /api/sessions/{session_id}/messages`); the empty fixture contains no fabricated messages |
| Session rename | `PATCH /api/sessions/{session_id}` with a confirmed `title` |
| Session pin | `PATCH /api/sessions/{session_id}` with `pinned: true` |
| Session unpin | `PATCH /api/sessions/{session_id}` with `pinned: false` |
| Session delete | `DELETE /api/sessions/{session_id}` returning the `hermes.session.deleted` object |
| Run create | `POST /v1/runs` with `session_id` and `input`, plus the optional `model` and `effort` keys that are omitted when unset; the response carries the authoritative Run ID and status. An additive-optional `Idempotency-Key` header replays the first admission while the `runs_idempotency` feature row is present |
| Run status | `GET /v1/runs/{run_id}`; the response also carries `pending_controls[]` while a prompt waits, and `admission_id` and `execution_generation` at the top level |
| Run unknown resolution | `POST /v1/runs/{run_id}/resolve-unknown`, additive-optional `run_unknown_resolution` row |
| Run stop | `POST /v1/runs/{run_id}/stop`, additive-optional `run_stop` row, no request body |
| Run approval | `POST /v1/runs/{run_id}/approval`, additive-optional `run_approval` row |
| Run clarification | `POST /v1/runs/{run_id}/clarify`, additive-optional `run_clarify` row; no deployed Gateway advertises it |
| Run observation | `GET /v1/runs/{run_id}/events` as Server-Sent Events |
| Model catalog | `GET /api/models` (pinned) or `GET /api/model/options` (deployed), additive-optional, never a client-required endpoint; the supported response shapes are defined in [Run model catalog](#run-model-catalog) |
| Profile prefix | A named profile adds `/p/<profile>` to the instance API origin: `/p/<profile>/v1/...` and `/p/<profile>/api/...`; the `default` profile uses the bare route (`/v1/...`, `/api/...`); profile names are validated before any request |
| Profile authentication | Each named profile authorizes only against its own profile-scoped API key: a missing, weak, or wrong key is HTTP 401 (`AUTHENTICATION_FAILED`), and an unknown, unserved, or no-endpoint profile is HTTP 404 (`PROFILE_NOT_SERVED`) |
| Public dashboard status | `GET /api/status` with no credential: `install_id` (optional), `version`, `release_date`, `gateway_running`, `gateway_state`, `gateway_mode`, `profiles` (names), `auth_required`, and `auth_flows` |
| Dashboard profile metadata | `GET /api/profiles` with a dashboard session and never an API key: the 14 documented profile fields and the per-profile `gateway_running` display flag |

Session row responses (create, get, and patch) can omit the list-only `preview`
field. Missing preview remains unavailable; it is not fabricated from history.
The real pinned database emits integer message IDs and numeric Unix-second
timestamps. The client preserves those values as text in its domain model; it
also accepts string IDs and timestamps. Malformed scalar types still fail.

A Session history response contains `session_id`, an ordered `data` array, and a
`pagination` object. Each message must provide its Gateway `id`. The pinned
`_message_response` whitelist is `id`, `session_id`, `role`, `content`,
`tool_call_id`, `tool_calls`, `tool_name`, `timestamp`, `token_count`,
`finish_reason`, `reasoning`, `reasoning_content`, and `display_kind`. Pinned
messages carry no Run linkage (`run_id`, `run_status`, `run_result`); the client
preserves those fields if a future server returns them, but it never derives
IDs, results, statuses, or timestamps from other fields.

Because the pinned history carries no Run linkage, the client only reconciles
Runs whose IDs it already knows — from a `POST /v1/runs` response or the
persisted recovery registry — through `GET /v1/runs/{run_id}`. It cannot
discover, reconcile, or offer a retry for Runs that exist only in history. This
known-run-ID limitation is the supported boundary, not a gap to work around
with derived data.

The 2026-12-13 live capture is the evidence for that whitelist: one 500-message
session in which 472 messages carry tool fields and 242 carry reasoning fields,
and a scan of 80 sessions that found 16 distinct called function names. The
captured messages also carry `finish_reason`, `session_id`, and `token_count`;
the client reads none of them, and a history row derives only from the fields
above.

The required capability endpoints are the pinned `endpoints` table entries the
client calls:

| Endpoint name | Method | Path |
| --- | --- | --- |
| `sessions` | `GET` | `/api/sessions` |
| `session_create` | `POST` | `/api/sessions` |
| `session` | `GET` | `/api/sessions/{session_id}` |
| `session_messages` | `GET` | `/api/sessions/{session_id}/messages` |
| `session_update` | `PATCH` | `/api/sessions/{session_id}` |
| `session_delete` | `DELETE` | `/api/sessions/{session_id}` |
| `runs` | `POST` | `/v1/runs` |
| `run_status` | `GET` | `/v1/runs/{run_id}` |
| `run_events` | `GET` | `/v1/runs/{run_id}/events` |

Capability detection is fail-closed: every required endpoint must be advertised
with the exact pinned method and path, and a missing or mismatched endpoint
fails connection verification with `REQUIRED_FEATURE_UNAVAILABLE`. Unknown
additive endpoints and unknown additive JSON fields are allowed when every
required endpoint is present. The pinned SSE stream uses `data:` records with
an `event` discriminator inside JSON, not named SSE `event:` or `id:` lines.
The client consumes `message.delta`, `run.completed`, `run.failed`,
`run.cancelled`, `run.stopping`, and `run.steered`. A `run.steered` record means
the Gateway queued a note, not that the agent read it: the next `tool.started`
record on the same Run is the delivery boundary the client reads. A terminal
`run.completed`, `run.failed`, or `run.cancelled` record may carry
`pending_steer`, a note that never reached the agent; the client replays it as
the next user turn rather than dropping it. Tool, approval, reasoning, and
subagent events indicate an active Run; the four transcript kinds of
[Run transcript events](#run-transcript-events) additionally carry the payload a
row draws, and no event exposes tool or provider administration. Other event
types are ignored. The current adapter has no
server event cursor or event-ID deduplication claim; it prevents duplicate
observers locally. Unknown fields and events must not invent client behavior.

### Run transcript events

Four event kinds carry the transcript payload. They are the whole shape: a
record carries the keys below, every other key is ignored, and no event carries
a diff, a changed-file list, an image reference, or a process handle.

| Event | Payload | Meaning |
| --- | --- | --- |
| `tool.started` | `{tool, preview, tool_call_id?}` | Opens one tool row; `preview` is the call's short argument text |
| `tool.completed` | `{tool, duration, error?, tool_call_id?, preview}` | Settles the same row; `preview` is a redacted result summary capped at 500 characters |
| `reasoning.available` | `{text}` | One bounded reasoning preview, never the full reasoning body |
| `subagent.start`, `subagent.complete` | a bounded preview and an agent label when present | Opens and settles one delegation row |

`tool_call_id` is optional on both tool kinds: an older payload omits it, and the
client then keys the row on a per-Run sequence. `duration` is the tool's wire
duration in seconds, rounded to three decimals. `error` carries the outcome in one
of two shapes: the deployed stream writes the boolean failure flag, `false` on a
successful call and `true` on a failed one, while the pinned baseline writes the
failure message as a string. The client reads either shape: a `true` fails the row
with no message, a non-blank string fails it with that message, and an absent,
`null`, empty, or `false` value is no error. A row that failed without a server
message draws the client's own failure label; no failure prose is derived from the
wire. The Gateway redacts the `tool.completed` preview before it truncates, so a
cut never leaves a secret's prefix on the wire, and the field may be empty when
the result has no summary.

`reasoning.available` carries one preview per record; the Gateway caps it at 500
characters. Repeated records belong to the same assistant turn, so the client
appends them to the one reasoning block instead of opening a second one.

`subagent.start` and `subagent.complete` carry the preview under `preview`; the
in-process relay spells the same field `text`, so the client reads `preview` first
and falls back to a non-blank `text`. They carry the agent label under `model` when
present, the child's identity under `subagent_id` when present, the child's
duration in seconds under `duration_seconds` on complete, and the child's own
outcome under `status` when present. `status` belongs to the child, not to the Run:
the client leaves the event's status slot unset for these two kinds, so a child
that reports `completed` never moves `Run.status`.

The delegation tool name is `delegate_task`. That name is recorded evidence, not
an advertised vocabulary: it is the called function name observed in live session
history on 2026-12-13 — 16 distinct function names across 80 sessions, with
`delegate_task` among them. A history row uses it as a rendering hint, and a
differently spelled name draws a tool row instead.

Both rows of this surface are additive-optional feature rows on
`GET /v1/capabilities`. `tool_progress_events` gates the tool and subagent rows,
and `reasoning_streaming` gates the reasoning block. Neither is a requirement: an
absent row, a row that reports no support, a row of an unexpected shape, and an
endpoints-table entry of the same name with a different method or path all leave
connection verification unchanged and disable only the rows that need them.

#### Observed against the deployed Gateway

The deployed stream writes `seq` and `timestamp` on every record; the client
ignores both. A live `tool.completed` records `error` as a boolean, an empty
`preview` for a tool whose result has no summary, and `duration` as `0` when the
tool reported no duration. A live `subagent.complete` carries the child's
`status`, for example `completed`, beside `duration_seconds` and `model`. The
`tool_call_id` key and the settled preview are additive over the pinned
`hermes_revision`: the pinned baseline writes `{tool, preview}` and
`{tool, duration, error}` without them.

Two readings the shipped payload reader now takes are recorded here as the
contract, and the fixtures drive them:

- `error` is read in both shapes, so the boolean flag fails its row without a
  server message and the string form keeps that message on the row;
- a subagent preview is read from `preview` first with a non-blank `text` as the
  fallback, so the deployed stream and the in-process relay settle the same row.

Pinned fixtures:

| Shape | Fixture |
| --- | --- |
| The four transcript kinds in one stream, with and without `tool_call_id`, a boolean `error` flag, a string `error` message, repeated reasoning, a delegation pair, and a preview at the 500-character cap | [`runs/observation-transcript.sse`](../fixtures/mercurio/contracts/runs/observation-transcript.sse) |
| A terminal Run that ends under a tool row and a subagent row still open | [`runs/observation-terminal-open-row.sse`](../fixtures/mercurio/contracts/runs/observation-terminal-open-row.sse) |
| A `subagent.complete` carrying the child's `status` | [`runs/observation-subagent-child-status.sse`](../fixtures/mercurio/contracts/runs/observation-subagent-child-status.sse) |

### Run control and pending prompts

Run control uses three additive-optional endpoint rows. None is a requirement:
a missing or mismatched row never fails connection verification, and it
disables only the control that needs it.

| Endpoint name | Method | Path | Enables |
| --- | --- | --- | --- |
| `run_stop` | `POST` | `/v1/runs/{run_id}/stop` | The Gateway Stop request |
| `run_approval` | `POST` | `/v1/runs/{run_id}/approval` | Approval cards |
| `run_clarify` | `POST` | `/v1/runs/{run_id}/clarify` | Clarification cards |
| `run_steer` | `POST` | `/v1/runs/{run_id}/steer` | Sending a note into a live Run |
| `run_unknown_resolution` | `POST` | `/v1/runs/{run_id}/resolve-unknown` | Closing an `unknown` Run with its exact admission identity |

Without `run_stop`, Stop keeps its local-only behaviour: it closes the local
observation and reconciles like any interrupted stream. Without
`run_approval` no approval card appears, and without `run_clarify` no
clarification card appears. No deployed Gateway advertises `run_clarify`
today.

`POST /v1/runs/{run_id}/stop` takes no request body. `200` returns
`{run_id, status: "stopping"}`, and the terminal state emits `run.cancelled`.
`409 run_not_active` means the Run settled before the stop, and the client
reconciles through the Run resource. `404` means the Gateway does not know the
Run; the client settles the stop locally, with no status read and no error
banner. If no terminal event arrives
within 15 seconds after an accepted stop, the client polls the Run status once.

`POST /v1/runs/{run_id}/approval` takes exactly
`{request_id, execution_generation, choice}`. `choice` is one of the advertised
`once`, `session`, `always`, and `deny` values. `200` returns
`{object, run_id, choice, request_id?, resolved}`. `409 approval_not_active` and
`409 approval_not_pending` mean the card is stale; the client keeps the card
with the stale label and offers no choice.

`POST /v1/runs/{run_id}/clarify` takes exactly
`{request_id, execution_generation, answer}`. `200` returns
`{run_id, status: "resolved", prompt_id?}`, the authority answer shape;
`409` means the prompt is stale. The Gateway reads the answer as
text: an empty answer is its documented Skip, and a multi-select answer lists
the chosen labels separated by `, `. The client calls this route only when a
Gateway advertises `run_clarify`.

`GET /v1/runs/{run_id}` carries `pending_controls[]` while a prompt waits. Each
entry has `kind` (`approval` or `clarify`), `prompt_id`,
`execution_generation`, `choices`, and, by kind, either `command`/`description`
or `question`/`choices`/`multi_select`; `timeout_s` is optional. The client
keeps the Gateway's words, never client copy, and shows the timeout label only
when `timeout_s` is present. Several pending controls stack in arrival order,
and one action resolves exactly one prompt. A reconnect recovers the cards from
this array; the pinned stream has no cursor or Last-Event-ID replay. The
`approval.request` and `clarify.request` stream events tell a streaming client
to read the Run status, which is where the recoverable prompt shape lives.

Pinned fixtures:

| Shape | Fixture |
| --- | --- |
| Run status with a pending approval | [`runs/status-pending-approval.json`](../fixtures/mercurio/contracts/runs/status-pending-approval.json) |
| Run status with a pending clarification and its optional timeout | [`runs/status-pending-clarification.json`](../fixtures/mercurio/contracts/runs/status-pending-clarification.json) |
| Run status with stacked approval and clarification prompts | [`runs/status-pending-multiple.json`](../fixtures/mercurio/contracts/runs/status-pending-multiple.json) |
| Stop request | [`runs/stop-request.json`](../fixtures/mercurio/contracts/runs/stop-request.json) |
| Accepted stop response | [`runs/stop-response.json`](../fixtures/mercurio/contracts/runs/stop-response.json) |
| Already-settled stop response | [`runs/stop-settled-response.json`](../fixtures/mercurio/contracts/runs/stop-settled-response.json) |
| Approval request | [`runs/approval-request.json`](../fixtures/mercurio/contracts/runs/approval-request.json) |
| Resolved approval response | [`runs/approval-response.json`](../fixtures/mercurio/contracts/runs/approval-response.json) |
| Stale approval response | [`runs/approval-stale-response.json`](../fixtures/mercurio/contracts/runs/approval-stale-response.json) |
| Clarification request | [`runs/clarify-request.json`](../fixtures/mercurio/contracts/runs/clarify-request.json) |
| Resolved clarification response | [`runs/clarify-response.json`](../fixtures/mercurio/contracts/runs/clarify-response.json) |
| Steer request | [`runs/steer-request.json`](../fixtures/mercurio/contracts/runs/steer-request.json) |
| Queued steer response | [`runs/steer-response.json`](../fixtures/mercurio/contracts/runs/steer-response.json) |
| Not-accepting steer response | [`runs/steer-not-accepting-response.json`](../fixtures/mercurio/contracts/runs/steer-not-accepting-response.json) |
| Steer queued then delivered, with an undelivered note on the terminal record | [`runs/observation-steered.sse`](../fixtures/mercurio/contracts/runs/observation-steered.sse) |

### Reliable sends and unknown resolution

Two additive-optional capability rows gate this surface. Neither is a requirement:
a missing or mismatched row never fails connection verification, and it disables
only the behaviour that needs it.

| Row | Kind | Shape |
| --- | --- | --- |
| `runs_idempotency` | feature | Boolean `true`, or an object whose `supported` flag is true. The deployed row is `{"supported": true, "durable": true, "retention_seconds": 86400}` |
| `run_unknown_resolution` | endpoint | `POST /v1/runs/{run_id}/resolve-unknown` |

`POST /v1/runs` accepts a per-request `Idempotency-Key` header. The value is 1 to 255
visible ASCII characters: every character code is in 33 to 126. The client omits the
header when it holds no identity, and the Gateway treats an empty header as no key.
The client sends the saved submission identity as that key only while the
`runs_idempotency` row is present; without the row the request is the unchanged Run
creation body.

The same key with the same request payload replays the first admission. The replay
returns HTTP 202 with the exact body `{run_id, status, replayed: true}` and the
`Idempotency-Replayed: true` response header. The Run ID is the first Run, so no
second Run is created. The same key with a different payload is HTTP 409 with the
error code `idempotency_key_conflict`, and the client reports a conflict instead of
retrying. A malformed key is HTTP 400 with `invalid_idempotency_key`. The deployed
store is durable with an 86400-second retention.

`GET /v1/runs/{run_id}` returns `admission_id` and `execution_generation` at the top
level of the Run projection. Both fields are nullable: an older projection keeps
them absent, and the client reads them only when present.

`POST /v1/runs/{run_id}/resolve-unknown` takes exactly:

```json
{"admission_id": "<admission_id>", "execution_generation": 7}
```

No other field is accepted or sent. The call settles one lost owner epoch and never
sends the text again. `unknown` is not a terminal Run status.

A successful call returns HTTP 200 with the admission receipt. The fields the client
reads are `run_id`, `admission_id`, `status`, `outcome`, and `execution_generation`;
`status` is `terminal` on a settled receipt. The outcome decides the client result:

| Receipt outcome | Client result |
| --- | --- |
| `completed` | The recovered answer is applied as the terminal result and shown normally |
| `interrupted` | The Run is closed with no answer; the failure notice appears and the text is restored |
| `failed` | The Run is closed with a failed answer; the same failure surface appears |

A receipt whose `status` is not `terminal` does not settle the Run, and the client
treats it as a refusal. A refusal never claims a close. Authentication failures keep
their own connection category and are not resolution refusals.

| Status | Error code | Meaning |
| --- | --- | --- |
| 400 | `invalid_params` | The body is not exactly the two ids |
| 404 | `run_not_found` | The Gateway does not know or does not own the Run |
| 409 | `not_found` | The Run is owned, but its saved admission does not match `admission_id` |
| 409 | `stale_generation` | The row is not `unknown` at `execution_generation`, or the generation moved |
| 503 | `storage_unavailable` | The authority store could not answer; retry on a later reconnect, app open, or user retry |

The client never loops on a failed check.

Pinned fixtures:

| Shape | Fixture |
| --- | --- |
| First Run admission, not a replay | [`runs/create-response.json`](../fixtures/mercurio/contracts/runs/create-response.json) |
| Replayed Run admission with the replay header | [`runs/create-response-replayed.json`](../fixtures/mercurio/contracts/runs/create-response-replayed.json) |
| Run-create key conflict | [`runs/create-response-conflict.json`](../fixtures/mercurio/contracts/runs/create-response-conflict.json) |
| Run status carrying both exact ids | [`runs/status-with-ids-response.json`](../fixtures/mercurio/contracts/runs/status-with-ids-response.json) |
| `unknown` Run status carrying both exact ids | [`runs/status-unknown-response.json`](../fixtures/mercurio/contracts/runs/status-unknown-response.json) |
| Resolve-unknown request body | [`runs/resolve-unknown-request.json`](../fixtures/mercurio/contracts/runs/resolve-unknown-request.json) |
| Recovered receipt (`completed`) | [`runs/resolve-unknown-recovered-response.json`](../fixtures/mercurio/contracts/runs/resolve-unknown-recovered-response.json) |
| Closed receipt with no answer (`interrupted`) | [`runs/resolve-unknown-closed-response.json`](../fixtures/mercurio/contracts/runs/resolve-unknown-closed-response.json) |
| Refused close (`stale_generation`) | [`runs/resolve-unknown-refusal-response.json`](../fixtures/mercurio/contracts/runs/resolve-unknown-refusal-response.json) |

### Run model catalog

The Run model catalog is an additive-optional surface. The client never requires
it and connection verification never depends on it: the manifest version stays
`1` and the required endpoint table above is unchanged.

Two endpoint rows can carry the catalog. The client accepts the first one the
Gateway advertises, in this preference order:

| Preference | Endpoint name | Method | Path | Response shape |
| --- | --- | --- | --- | --- |
| 1 | `run_models` | `GET` | `/api/models` | pinned catalog |
| 2 | `model_options` | `GET` | `/api/model/options` | deployed provider-grouped inventory |

Detection uses the same case-insensitive exact method-and-path rule as required
endpoints, applied to these optional rows: a row is present with the exact
pinned method and path, and that surface is available; no row matches, and the
catalog is unavailable without any failure. The client calls the row it
accepted, so an accepted surface never resolves to a different route.

`GET /v1/models` (the `models` row) is deliberately not a catalog surface. It
means "the agent as a model", not a Run catalog: a live Hermes 0.22.5 Gateway
answers it with the single entry `hermes-agent`, which is not a selectable Run
model.

A bearer-authenticated `GET /api/models` (see the bare request in
[`fixtures/mercurio/contracts/models`](../fixtures/mercurio/contracts/models))
returns HTTP 200 with the pinned shape:

- `object` — the fixed discriminator `hermes.api_server.run_models`;
- `default_model` — string or null; the server's configured Run model, and the
  truthful baseline the client shows when it is non-null;
- `models[]` — a required, non-empty array; each entry carries `id` (a non-blank
  string and the exact value the client sends in Run creation), `display_name`
  (a non-blank UI string), and `provider` (string or null, informational only
  and never credential material);
- `effort` — an optional per-entry object; its presence means the server
  declares effort support for that model. `supported` is a non-empty ordered
  array of server-owned strings that the client never hardcodes, and `default`
  is a string or null that must be a member of `supported` when non-null. An
  entry without `effort` is selectable with no effort control.

A bearer-authenticated `GET /api/model/options` returns HTTP 200 with the
deployed shape (a captured sample is
[`fixtures/mercurio/contracts/models/options-success.json`](../fixtures/mercurio/contracts/models/options-success.json)):

- `providers[]` — a required array of provider rows. Each row carries `slug`
  (a non-blank string, the informational provider label) and `authenticated`
  (a boolean);
- `providers[].models[]` — a required array of model ID strings;
- `model` — string or null; the server's configured Run model, mapped to the
  catalog baseline.

The deployed mapping into the catalog domain follows four rules:

1. Only a provider row with `authenticated: true` contributes entries. An
   unauthenticated provider cannot run a model, so offering one would be a
   selectable-but-dead row.
2. Entries keep provider order, then model order. The first occurrence of a
   model ID wins, because a Run names only the model.
3. `display_name` is the model ID: the deployed inventory publishes no display
   names.
4. `effort` is null for every deployed entry: the deployed inventory publishes
   no effort vocabulary, so the effort control stays hidden and Run creation
   never sends the optional `effort` key.

Unknown additive keys at any level of either response are allowed and ignored,
exactly as on the rest of the boundary. Both catalog shapes, both rows, and the
two Run-create request shapes (unset and selected) are pinned by fixtures and
contract tests, not inferred from a live Gateway. The captured live
capabilities payload pins the drift that motivated the second row: a real
Gateway advertises `model_options` and no `run_models` at all.

Absence is fail-closed in a fixed ladder:

1. No accepted row in the discovered `endpoints` table — the catalog is never
   fetched and model selection stays hidden.
2. The row is advertised but the catalog request returns a non-200 status or a
   transport error — selection stays hidden and connection verification is
   unaffected.
3. A 200 response that is empty or malformed for its surface — for the pinned
   surface a foreign `object` discriminator, a missing or empty `models` array,
   a blank entry field, or an effort `default` outside `supported`; for the
   deployed surface a missing `providers` array, a provider row that is not an
   object, a blank `slug`, a non-boolean `authenticated`, a non-string or blank
   model ID, or no authenticated model at all. A provider row with
   `authenticated: false` is skipped, never invalid, and a provider may list no
   models. The parser fails closed to `INVALID_RESPONSE` internally, the
   catalog is unavailable, selection stays hidden, and the connection stays
   healthy.
4. A catalog entry without its optional `effort` object — that model is
   selectable with no effort control.

Run creation accepts the optional `model` and `effort` keys per Run. An unset
selection is omitted from the request body; a required contract field is never
sent as null. The pinned two-key body in
`fixtures/mercurio/contracts/runs/create-request.json` is the omitted case and
`fixtures/mercurio/contracts/runs/create-request-model-effort.json` pins the
selected case.

## Profile and dashboard boundary

### Profile routes and per-profile keys

A named profile's request base is the instance API origin plus `/p/<profile>`. The client sends
that profile's Gateway routes under the prefix: `/p/<profile>/v1/...` and `/p/<profile>/api/...`.
The `default` profile uses the bare route (`/v1/...`, `/api/...`), never a `/p/default/...`
prefix. A profile name is validated before any request: lowercase letters, digits, hyphens, and
underscores, starting with a lowercase letter or a digit, from 1 to 64 characters. An invalid name
fails closed as `INVALID_PROFILE_NAME` and sends no request. A non-multiplex Gateway serves only
its own profile; a prefix that names a different profile is not served and answers HTTP 404.

Each named profile authorizes only against its own profile-scoped API key. The listener key, the
default-profile key, or another profile's key never authorizes a named profile. A missing, weak,
or wrong key answers HTTP 401 with the authentication-failed outcome and maps to
`AUTHENTICATION_FAILED`. An unknown, unserved, or no-endpoint profile answers HTTP 404 and maps
to `PROFILE_NOT_SERVED`. The two outcomes stay distinct: a wrong key is not a missing profile,
and a missing profile is not an authentication problem.

`GET /v1/capabilities` keeps the existing feature rows and adds no profile identity and no
profile list.

Pinned fixtures:

| Shape | Fixture |
| --- | --- |
| Bare route of the `default` profile | [`profiles/default-capabilities-request.json`](../fixtures/mercurio/contracts/profiles/default-capabilities-request.json) |
| Prefixed route of a named profile | [`profiles/named-capabilities-request.json`](../fixtures/mercurio/contracts/profiles/named-capabilities-request.json) |
| Rejected named-profile key | [`profiles/named-authentication-failed.json`](../fixtures/mercurio/contracts/profiles/named-authentication-failed.json) |
| Unknown profile prefix | [`profiles/unknown-profile-not-served.json`](../fixtures/mercurio/contracts/profiles/unknown-profile-not-served.json) |
| No-endpoint profile prefix | [`profiles/no-endpoint-profile-not-served.json`](../fixtures/mercurio/contracts/profiles/no-endpoint-profile-not-served.json) |

### Public dashboard status probe

`GET /api/status` is the public probe on the dashboard origin and takes no credential. The request
carries no `Authorization` header, so no API key and no dashboard session can reach it. The client
reads these fields:

| Field | Meaning |
| --- | --- |
| `install_id` | Optional stable per-install identity; the key is absent when the dashboard publishes none |
| `version` | Dashboard version string |
| `release_date` | Dashboard release date string |
| `gateway_running` | Whether the instance gateway is running |
| `gateway_state` | The instance gateway state string |
| `gateway_mode` | `multiplex`, `single`, `multiple`, or `none`; an unknown value reads as `UNKNOWN` without failing the probe |
| `profiles` | Profile names the instance lists |
| `auth_required` | Whether the dashboard requires a login |
| `auth_flows` | Advertised interactive sign-in flows: `cookie` and `native_pkce`; an unknown flow name is dropped |

Absence and refusal are fail-closed:

- A reachable dashboard with `auth_required: false` is refused over the network: the probe reads
  it as `UngatedRefused` and never exposes its profile names. The user falls back to a typed
  profile name and key.
- An unreachable probe is not an error: the probe reads `Unavailable` and discovery is simply
  unavailable.
- `native_pkce` absent from `auth_flows` hides the login action while the public discovery fields
  stay available.
- `install_id` absent is not a failure: the normalized dashboard origin becomes the instance key.

Pinned fixtures:

| Shape | Fixture |
| --- | --- |
| Bare status request | [`dashboard/status-request.json`](../fixtures/mercurio/contracts/dashboard/status-request.json) |
| Gated status with `install_id` | [`dashboard/status-install-id-present.json`](../fixtures/mercurio/contracts/dashboard/status-install-id-present.json) |
| Gated status without `install_id` | [`dashboard/status-install-id-absent.json`](../fixtures/mercurio/contracts/dashboard/status-install-id-absent.json) |
| Reachable ungated status (`auth_required: false`) | [`dashboard/status-auth-required-false.json`](../fixtures/mercurio/contracts/dashboard/status-auth-required-false.json) |
| Gated status without `native_pkce` | [`dashboard/status-native-pkce-absent.json`](../fixtures/mercurio/contracts/dashboard/status-native-pkce-absent.json) |

### Authenticated profile metadata

`GET /api/profiles` takes a dashboard session and never an API key. Each entry carries 14 contract
fields: `name`, `is_default`, `model`, `provider`, `has_env`, `skill_count`, `gateway_running`,
`description`, `description_auto`, `display_name`, `distribution_name`, `distribution_version`,
`distribution_source`, and `has_alias`. An entry that omits a defaultable field reads the
documented default, and unknown additive fields are ignored.

The dashboard metadata is display data:

- `gateway_running` is true for a profile a running multiplexer serves. The capability
  verification request against the profile's own API endpoint remains the ground truth.
- A profile the dashboard does not report as running on a running instance, and every profile of
  an instance whose `gateway_mode` is `none`, shows the `NO_API_ENDPOINT` state. Such a profile is
  never a session target.
- A profile of a stopped instance that the dashboard does not report as running shows the
  `NOT_RUNNING` state.
- A `401` on `GET /api/profiles` reads as a session expiry: the client clears the stored dashboard
  session and asks for a new login. No other failure or malformed payload clears it.
- No profile entry and no other dashboard response carries a profile's API key.

Pinned fixtures:

| Shape | Fixture |
| --- | --- |
| Profile list request | [`dashboard/profiles-request.json`](../fixtures/mercurio/contracts/dashboard/profiles-request.json) |
| Profile list with a running default, a running multiplex-served named profile, and a no-endpoint profile | [`dashboard/profiles-response.json`](../fixtures/mercurio/contracts/dashboard/profiles-response.json) |
| Expired dashboard session | [`dashboard/profiles-unauthorized.json`](../fixtures/mercurio/contracts/dashboard/profiles-unauthorized.json) |

### Two-credential separation

One instance keeps two credentials that never cross origins. The dashboard session comes from the
native PKCE flow: `GET /auth/native/authorize` with `code_challenge_method=S256` and an ephemeral
`http://127.0.0.1:<port>/...` loopback redirect, and a custom-scheme redirect is refused. The
one-time code is exchanged at `POST /auth/native/token` with the code verifier.

- The dashboard session is never sent to the API origin and never authorizes a Run.
- The API key is never sent to the dashboard origin.
- No response carries a profile's API key.

## Identity and data policy

Session and Run IDs in the fixtures are opaque, immutable Gateway IDs. The
client must not replace them with local IDs, derive them from text or position,
or use timestamps as identity. History and Run input fixtures contain no
fabricated transcript content. The fixture values are synthetic contract
samples only; they are not user data.

## Malformed cases

The `malformed` directory contains deterministic parser inputs for:

- invalid JSON;
- a missing required JSON field;
- an invalid required JSON field type;
- invalid SSE event framing;
- an incomplete Run admission response; and
- identity-mismatched responses for a Session, history, pin, Run status, or Run
  event, which must fail closed instead of being applied.

The `runs` directory also contains a valid Run observation stream that ends
before a terminal event, so the client must reconcile through the Run resource.

The tests also construct missing-provenance and duplicate-provenance inputs.
Failures use stable safe categories: `INVALID_JSON`,
`INVALID_SSE_FRAMING`, `MISSING_PROVENANCE`, `DUPLICATE_PROVENANCE`,
`INVALID_PROVENANCE`, `MISSING_REQUIRED_FIELD`, and
`INVALID_REQUIRED_FIELD_TYPE`. The parser does not expose raw server content in
these category messages.

## Validation

Run the focused contract check locally:

```text
./gradlew fixtureContractTests
```

The repository quality gate runs this command as the required
`fixture-contract` check. Any added, removed, or changed fixture must update the
catalog or matching contract tests. CI therefore makes fixture changes visible
to compatibility review. This check is deterministic validation, not a live
provider smoke test.

Changing `hermes_revision` or changing any supported request, response, or SSE
shape is a compatibility change. Re-run the contract and lifecycle checks
before changing the pinned descriptor or accepting a new Gateway boundary.

## Excluded behavior

This fixture set does not define archive or restore, attachments, unsupported
interaction types, server search endpoints, event-resume cursors, profile
creation or administration, profile editing or deletion, or production HTTP/SSE
adapters. Ambiguous behavior is excluded rather than inferred.
