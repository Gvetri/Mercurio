# Mercurio

This context covers the concepts used by the native client when connecting to a Hermes Gateway and working with conversation history and agent executions.

## Language

**Mercurio**:
The user-facing name of this app, formerly Hermes Native Client.
_Avoid_: native client

**Gateway**:
An existing service that provides the supported Hermes client capabilities.
_Avoid_: local runtime, desktop app

**Connection**:
One saved access to a Gateway instance for one profile, with its machine label, instance identity,
profile name, API origin, and its own API key.
_Avoid_: account, workspace

**Profile**:
A named agent configuration inside a Gateway instance. Only a profile that exposes an API endpoint
is a Connection target.
_Avoid_: persona

**Active connection**:
The one saved Connection the client uses at a time for new Sessions, Runs, drafts, and cached
messages. The client keeps exactly one active Connection while any Connection is saved.
_Avoid_: current server, selected Gateway

**Session**:
A Gateway-managed conversation with an ordered history of messages.
_Avoid_: chat, thread

**Message**:
An entry in a Session's history; its role or content may be unavailable.
_Avoid_: transcript item

**Run**:
An agent execution started with input for a Session.
_Avoid_: task, job
