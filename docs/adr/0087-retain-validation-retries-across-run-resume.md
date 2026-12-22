# Retain validation retries across run resume

Status: superseded in part by [0089](0089-align-run-pause-and-retry-continuation-with-master.md).

The original retry-feedback and final-pause assertions below were corrected after comparison with master.
Attempt counts and stored rejection words persist; prompt feedback is local to one execution. A requested pause
does not replace a final completed or failed outcome. The revised shared contracts are recorded in ADR 0089.

Validation attempts belong to the durable checkpoint, so a pause, replacement holder or fresh engine does not
reset their count or erase the validation's words. Shared store contracts pause after a failed validation,
resume under a new tenure, pause again after the successful model checkpoint and finish under a third tenure.
Only the failed model attempt is retried. The completed model call replays, failed usage remains in totals,
and the final dry write is recorded without performing its owner write.

A second contract pauses even after the last permitted validation attempt. A later resume fails with the stored
validation reason and makes no further call. Public wording identifies exhausted retries, unreadable checkpoints
and reordered checkpoints. These are execution-layer contracts over scripted model answers; whole pipeline run
blocks still belong to their planned owners.

Failure recording also covers a code body whose result cannot be checkpointed. Its owner transaction rolls back,
then the existing fresh failure bracket retains the refusal while its fence and continuation remain valid.
