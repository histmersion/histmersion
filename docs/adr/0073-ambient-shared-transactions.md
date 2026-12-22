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
`atomically`; existing service calls join through a per-thread binding
(`util.database.Ambient`, a plain `ThreadLocal` set around the outermost block and
removed in `finally`). The transaction exists only for that block. Nested scopes join, reads can join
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
remains confined to the opening thread: a fork inherits nothing, and a fork started
inside an atomic block is refused at run time (`Ambient.binding` marks the thread
through `domain.kernel.database.SharedScope`, and `util.runtime.Scope` throws
`IllegalStateException("a fork cannot run inside a shared transaction")` when the
mark is set), because such a fork would run its own transaction outside the scope's
rollback and wait on the row locks its opener holds. In-memory scopes serialize state publication and updates, favoring
the same observable atomicity over parallel throughput in the test twin.

The carrier was first a JDK 25 `ScopedValue`. Once the GraalVM JIT (CE 25.5/25.6)
compiles its lookup, a virtual thread can read the binding another virtual thread
made on the same carrier, and the opener can lose its own; that failed the full
server runs of M8 §55 and §62 with "a shared transaction belongs to its opening
thread". Commit `2b53fa1744` moved both carriers to the `ThreadLocal`, which is per
virtual thread and never inherited; `SharedTransactionScopeSuite` is the
reproduction on the JIT the tests run on. `ScopedValue` is not used in main code
(rewrite/investigations/2026-12-22-open-findings.md §2 proposes the rule that bans it).

The detailed semantics and enforcement are in
[`rewrite/design/persistence.md`](../../rewrite/design/persistence.md#21-ambient-shared-transactions-owner-decision-2026-12-14).
