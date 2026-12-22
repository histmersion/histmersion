# Retain complete structured step errors

Status: accepted under D1's master-as-specification rule.

The adopted agent_steps.error column contains an array of problem entries, with group, case, data and text.
Reducing that array to its rendered words on read loses the information needed to inspect former failures and
compare attempts. StepAttempt now carries the complete document beside its rendered error. The structured
document is authoritative when both are supplied; callers supplying only words receive the existing
Stored.Unrecognised encoding.

The journal uses the existing Kindlings-derived Failure codec through an injected port. Both stores normalize
the document through the run JSON boundary and reject malformed or empty entry arrays before publication.
PostgreSQL reports an unreadable error column accurately. The nested tuple projection and enabled separation
checking are unchanged. Production code failures retain their structured fault identifier on the attempt.

The public step record adds optional errorEntries. Shared detail Markdown includes those entries, preserving
metadata for REST, MCP and CLI inspection. Frozen engine error documents are exercised on both storage twins;
the tests compare complete entry data and independently check exact normalized read-back and wire projection.
This establishes storage compatibility, not execution replay credit for a frozen pipeline.
