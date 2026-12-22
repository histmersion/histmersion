# Atomic approval decisions

Status: accepted by Q7 (owner, 2026-12-16).

An approval is claimed by locking its open row inside a short shared write transaction. The claim is not a stored
state. The effect and the final compare-and-set from `open` to `approved`, `rejected` or `failed` publish together.
No terminal state has an outgoing transition.

Owner effects participate in the same ambient transaction and use the deciding principal's owner permission. The
stored proposal's creator supplies attribution; it supplies no authority. A savepoint surrounds validation and owner
writes. A declared failure rolls back the effect while retaining the approval lock, then publishes `failed` with the
failure explanation. An unexpected exception or process crash rolls back the entire transaction and leaves the
approval open. Another decider may then claim it. Losing or repeating a claim cannot run an effect.

PostgreSQL savepoints and memory checkpoints have the same behavior, including failures swallowed by a participating
service and rollback by a later outer transaction. The existing approvals schema is sufficient: no pending state,
claim token or migration is introduced.

Goal-plan and article-publication approvals validate their immutable proposals and record a decision only. S7's run
owner reads the durable decision by run and step, including a decision made before the run starts waiting. It owns
the continuation and its checkpoint transaction. Any wake-up is an optional hint: restart and waiting-run recovery
must reread durable approvals, so losing a wake-up cannot lose the decision. S8 does not start a run worker.

Nontransactional owner effects are not registered. Enabling one requires a separately reviewed recovery protocol
with an idempotency key and reconciliation for every crash window; marking an approval approved before such an
effect is forbidden. If that protocol needs additional schema, the owner decides the schema change first.

Unattended activation waits for a system-principal and role interface. A missing owner permission never inherits
the approving operation's research-write grant. Policy views put missing-authority and held decisions in the person's
bucket. Manual modes cannot select an unattended decision. Deadline calculation uses the proposal's creation instant
and the live `histmersion.agents.approvals.auto-wait` duration in seconds; an absent setting supplies no deadline.

The durable engine's approval step now records the immutable proposal under its explicit proposer creator, separately
from the admitted run starter. A decided step is checkpointed before its continuation. A dry step records the skipped
proposal and simulates approval without opening a row. PostgreSQL and memory use the same oldest-first run-specific
approval query, ordered by creation time and id. The existing worker rechecks waiting runs before admitting more work;
no decision depends on an in-memory wake-up. A new holder can therefore recover a decision made before waiting.

Cancellation holds the run lock and closes its open step approvals in the same ambient transaction. Decisions hold
only approval locks and never call back into the run control path. Cancelling an already decided blocking proposal
keeps that final decision and prevents its unfinished continuation from running.

Configured automatic decisions during a person's admitted run borrow only that recorded starter's current grants.
Missing research or owner permission leaves the proposal open for a person; manual and held policy do likewise.
Opening, applying and recording an automatic decision publish in one shared transaction. A refused effect records
`failed` with an automatic-failure marker, so the failure stays in the automatic decision facet. Blocking approvals
record their automatic decision for the run's continuation; they apply no owner effect in the decision path.
