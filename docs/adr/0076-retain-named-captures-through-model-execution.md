# 0076. Retain named captures through model execution

- Status: accepted
- Date: 2026-12-21

## Context

A checkpointed model call uses client ports and a toolbox borrowed for that step. A capture-free callback
cannot retain those ports. Widening the callback to an impure arrow violates the model-part rule, while
widening the toolbox runner to a root capture hides a borrowed capability under separation checking.

## Decision

Use named capture parameters on model callbacks, parallel branches, the tool loop and the supervised
bracket. The formatter-compatible spelling is `(Input -> Output)^{C}`. A parallel branch retains its
callback's capture set until its fork joins; the tool loop retains the specific toolbox capture.

The capture parameter annotates the callback, while the result remains `A`. Existing scope and fork
escape checks still apply. No checker setting, trust annotation or escape exemption changes.

## Consequences

The model adapter can use its client and toolbox through the checkpoint and token brackets without
forgetting their captures. Existing pure callers still infer an empty capture set. The positive
parallel-client and model-adapter tests execute these paths, and all 198 unchanged canary tests pass.

## Code

- util-runtime-model `Scope.supervised`.
- automation-model `RunSteps`, `ToolLoop`, and `RunStepsSuite`.
- automation-surface `RunModels` and `RunModelsSuite`.
