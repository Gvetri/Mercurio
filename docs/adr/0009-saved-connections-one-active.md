# Saved connections with one active connection

Status: accepted (2026-12-15)

ADR 0003 deferred saved connections and the multi-server registry choice to the next posture round.
The quick-win features are delivered, and a Gateway instance serves several profiles, each with its
own API endpoint and its own API key, so the client must hold more than one profile to move between
them without retyping an address and a key.

Decision: the client keeps saved connections with one active connection at a time. A connection is
one profile on one instance of one machine: machine → instance → profile. The machine label is
display data; the instance identity is the key. The instance identity is the `install_id` from the
public status probe when the probe publishes one; otherwise it is the normalized dashboard origin,
and an instance with no dashboard uses the normalized API origin. The profile is the `default`
profile or a named profile, and a connection points to exactly one profile. Every connection carries
one API key for that profile. The active connection is the one saved connection the client uses for
every new Session, Run, draft, cached message, recovery record, and model choice. Saved connections
always have exactly one active connection, and the store has an empty active connection only when no
connection is saved. Removing the active connection while another stays saved activates the first
remaining saved connection in save order.

Every persisted record that depends on a connection carries the connection id: the Session view,
drafts, the offline cache, the run-recovery registry, model selection, deep-link targets, and
notification routing. A connection id is a stable opaque identifier, derived deterministically from
the normalized API origin and profile name for a connection saved without discovery, so the
connection saved by the single-connection client keeps a stable id after migration and its
existing endpoint-scoped records can be attached to it.

The client keeps two credentials for one instance and never crosses their origins. A dashboard
session authorizes dashboard routes only; one API key per profile authorizes the Gateway API only.
A dashboard sign-in never replaces a profile's API key, and a dashboard response never authorizes
an API Run.

Non-secret connection metadata lives in a versioned device-local store. Each connection's API key is
stored separately at the encrypted AndroidKeyStore tier, keyed by the connection id; no API key is
stored in plaintext preferences. A corrupt metadata record or an unreadable encrypted credential
fails closed: it reads as absent instead of crashing or leaking a credential.

Migration: the client's stored single connection becomes the first saved connection, active, with
the `default` profile, its normalized endpoint as the API origin, an origin-based instance identity,
its address as the machine label, and its credential preserved in its encrypted credential slot.
The migration is marked complete, so running it again produces the same single connection with the
same id, active state, and credential, and no duplicate. No re-entry is requested.

Considered options: keeping the single active connection (rejected: the client cannot hold or switch
between profiles, and ADR 0003 deferred this decision to now); a full concurrent multi-server
registry (deferred: concurrent streams, per-server credential isolation, and push pairing are a
large surface with no current demand); saved connections with one active connection (chosen).

Consequences: this ADR supersedes ADR 0003. The connection repository saves several connections,
selects one active, removes one, and migrates the old single record. Every connection-dependent
store is keyed by the connection id, so a switch never shows another connection's data.
