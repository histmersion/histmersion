package com.histmersion
package domain.automation.managers

import com.histmersion.api.automation.Manager as ApiManager
import com.histmersion.api.automation.Managers.ManagerConfig

import java.time.Instant
import com.histmersion.domain.automation.Manager
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

/** A manager as [[ManagerService.InMemory]] holds it. */
@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final case class ManagerRecord(
    id: ManagerRecord.Id,
    kind: Manager.Kind,
    goal: Option[ManagerRecord.Goal],
    state: Manager.State,
    pauseRuns: ManagerRecord.PauseRuns,
    config: ManagerConfig,
    statusNote: Option[ApiManager.Status],
    cron: Option[ManagerRecord.Cron],
    nextTickAt: Option[Instant],
    createdAt: Instant,
    updatedAt: Instant
)

@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
object ManagerRecord:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]
  enum PauseRuns derives CanEqual:
    case Paused, Running
  object PauseRuns extends TwoCases[PauseRuns]:
    extension (pauseRuns: PauseRuns) def pauseRuns: Boolean = pauseRuns == Paused
  type Cron = Cron.T
  object Cron extends Newtype[String, Pure]
