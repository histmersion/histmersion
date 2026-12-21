# 0077. Fence run model tokens at admission

- Status: accepted
- Date: 2026-12-21

## Context

Q3 requires lease loss to invalidate old authority and stop owned processes within a bounded grace.
Revocation only in a step's finalizer leaves its token usable while a process tree is stopping. A role
reload can also remove a read permission while the process still holds the token.

## Decision

A checkpointed model step issues its token against an admission port that checks both the run's
running state and its lease fence. Each token admission checks that port again and intersects the
original reads with the starter's current permissions. Newly granted permissions cannot enlarge the
token. The worker also revokes all tokens of its active run before awaiting process cleanup.

The admission port retains ordinary run and lease services, never a borrowed toolbox or tool grant.
Workflow programs receive the scoped model port separately from code checkpoints. Their model client
factory receives the durable run record, and execution carries that record's creator.

The whole-step request keeps its token in `Secret`. The runtime adapter prepares the MCP authorization
header through the existing HTTP secret boundary before converting it to the plugin transport's token.
The request's ordinary representation therefore contains no printable bearer token.

## Consequences

A late provider result still faces the journal's publication fence. Process termination and token
revocation do not replace that fence. The two-holder contract uses an advancing lease clock, a real
shell and child process, and a delayed successful result after interruption; it runs on both storage
twins. Model-step expiry, exceptional cleanup, permission changes and transport signing have separate
focused checks. No schema, checker setting or enforcement exception changes.
