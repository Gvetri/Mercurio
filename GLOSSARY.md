# Glossary

Language for the Android client that connects to one Gateway server.

## Language

**Gateway**:
The server the client connects to over HTTPS with a bearer credential. The client never hosts a Gateway.
_Avoid_: backend, host, server app

**Session**:
A conversation on the Gateway with its own history.
_Avoid_: chat, thread

**Run**:
One execution the client submits to a Session and observes through status and events.
_Avoid_: job, task, request

**Draft**:
Unsent composer text kept for one Session and persisted per endpoint on the device.
_Avoid_: pending message, queued text

**Authoritative refresh**:
A server read whose result replaces local copies of the same data outright.
_Avoid_: sync, merge, incremental update

**Offline cache**:
The bounded, read-only device store of already-loaded session list entries and Session messages; never authoritative, clearable in Settings.
_Avoid_: local history, offline mode, conversation storage

**Connection**:
One saved access to a Gateway instance for one profile on one machine, with its machine label,
instance identity, profile name, API origin, optional dashboard origin, and its own API key.
_Avoid_: account, workspace

**Profile**:
A named agent configuration inside a Gateway instance. Only a profile that exposes an API endpoint
is a Connection target.
_Avoid_: persona

**Active connection**:
The one saved Connection the client uses at a time. The client keeps exactly one active Connection
while any Connection is saved.
_Avoid_: current server, selected Gateway

**Model selection**:
The per-run choice of a model offered by the Gateway catalog. Choosing a provider or credential on the client stays out of scope.
_Avoid_: provider selection, model config

**Reasoning effort**:
An optional per-run hint for how much reasoning the server applies, offered with Model selection.
_Avoid_: thinking budget, effort level

**Deep link**:
A link in the app's own scheme that opens a Session or the composer from outside the app.
_Avoid_: URI handler, app link, intent URL

**Canonical scheme**:
The one URI scheme the client owns (`mercurio`). Deep links use it; interactive sign-in uses a
loopback redirect and never this scheme.
_Avoid_: custom scheme, protocol

**Inline image**:
An image referenced by URL inside Message content and rendered in the transcript.
_Avoid_: attachment, media file

**Link preview**:
A compact card of fetched title, site domain, optional description, and optional thumbnail shown for an HTTPS link in a Message.
_Avoid_: embed, snippet, open graph card

**Lightbox**:
The full-screen viewer for a loaded Inline image, offering zoom, save, and share.
_Avoid_: gallery, photo browser

**Installed build**:
The client's own package on the device: its version code, its version name, and the source that installed it (Google Play or another source). Every build shares one climbing version-code sequence.
_Avoid_: app version, build identity

**Update check**:
One manual query of the published Nightly release listing, followed by one request for the newest candidate's signing metadata. The result is up to date, an offered build, or a named refusal. Nothing is downloaded.
_Avoid_: update scan, version probe

**Send identity**:
The one UUID a send is given and persists before its network call. On a Gateway that advertises the run-key capability the create request carries it, so a retry returns the first admission instead of creating a second Run. A fresh send or an edited message gets a new one; a reused identity with different content is a conflict.
_Avoid_: attempt key, idempotency token, submission nonce
