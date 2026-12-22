# Pause between checkpoints and fence cancellation

Status: accepted for M9 S7.

A person's pause is cooperative, as on master: an admitted model call may finish and checkpoint, but no next step
starts. Its token remains usable for that call while its starter retains the read permissions. Cancellation,
interruption and stalls reject late publication and stop owned processes. Cancellation takes precedence; a hard
stop can replace a pending cooperative pause. The watchdog still observes a model whose caller requested pause.

The engine registers an active control before the transition to running commits, removes it on exit, and changes it under
the lease fence and row lock used by checkpoint publication. Model publication checks the control again inside
that lock. Code execution and its checkpoint hold the same row lock. Thus an acknowledged cancellation cannot
race between a check and checkpoint insertion. The worker revokes tokens before interrupting cancelled work.

Queued pause and non-running cancellation persist their state and complete error together. Resume changes the
budgets, clears the previous error and deadline, and retains the current generation through the same admission
path as a new run. It preserves dry mode, attribution, authenticated starter and completed checkpoints. Unsupported
pipelines cannot be resumed into an undispatched queue, and terminal states refuse further control.

Each retained admission carries a data-only receipt. Cleanup removes only the receipt it owns, so an earlier
execution finishing cleanup after a person's resume cannot release the new queued generation. Retention performs
only atomic bookkeeping, without waiting on the component rebuild lock or invoking resource release hooks inside
the admission transaction. Replacement cleanup runs after the transaction.

Shared contracts prove cooperative model replay, physical cancellation with immediate token refusal and rejected
late success, queued controls, budget/dry/context preservation, terminal refusals and expired-holder refusal on
both storage twins. The pure control test also proves that late activity cannot revive an interrupted step.
