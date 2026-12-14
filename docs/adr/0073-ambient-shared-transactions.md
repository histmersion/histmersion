# 0073. Ambient shared transactions across feature services

- Status: accepted owner design; implementation in progress
- Date: 2026-12-14

## Context

Feature services already own transactions through `Transactor.read` and `write`.
Evidence, media and identity integrations reached into another feature's repository
to share a connection. Strict repository confinement requires cross-feature
atomicity through the owning services instead.

## Decision

Add a shared-scope port in `util.database`'s model part. An orchestrator opens
`atomically`; existing service calls join through a JDK 25 `ScopedValue` binding.
The transaction exists only for that block. Nested scopes join, reads can join
writes, and writes cannot upgrade a read-only scope. A database mismatch or use
from another thread is refused. The existing capture-checked callbacks remain the
only way to obtain transaction capabilities; the atomic block receives none.

The outermost block owns the maintenance permit, connection, commit and rollback.
Exceptions, returned `Left` values and failed joined writes roll back the scope.
There are no nested commits or savepoints. Trace decoration forwards the scope and
continues applying trace metadata inside the transaction.

In-memory twins enlist immutable state records through scope-aware cells backed by
their existing atomic references. Reads see staged state; successful scopes publish
all enlisted records under one lock, and failures discard them. Standalone reads
and updates use the same lock so publication is atomic to observers. Both twins
run one contract covering commit, rollback, nested joining, read-only refusal and
unchanged standalone behavior.

Foreign repositories are replaced with owning services. Spatial tile SQL that must
remain one query is exposed through an events-owned read port. arch4s enforces
feature confinement, composition-root construction and service transaction callers,
with transaction-port implementations recognized as machinery and compiled
canaries for forbidden uses.

## Consequences

An orchestrator can compose services without changing their public transaction
API. It must keep external I/O outside the atomic block. JDBC transaction access
remains confined to the opening thread even when structured children inherit the
scoped binding. In-memory scopes serialize state publication and updates, favoring
the same observable atomicity over parallel throughput in the test twin.

The detailed semantics and enforcement are in
[`rewrite/design/persistence.md`](../../rewrite/design/persistence.md#21-ambient-shared-transactions-owner-decision-2026-12-14).
