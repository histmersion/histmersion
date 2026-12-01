package com.histmersion
package domain.automation.autopilot

import java.time.Instant
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

final private[automation] case class AutopilotRowState(
    enabled: AutopilotRowState.Enabled,
    changedAt: Instant,
    changedBy: AutopilotRowState.ChangedBy,
    paused: List[AutopilotRowState.Paused],
    lastEnsureAt: Option[Instant],
    lastBackupAt: Option[Instant],
    lastLintAt: Option[Instant],
    strategy: Option[AutopilotRowState.Strategy],
    strategyBy: Option[AutopilotRowState.StrategyBy],
    strategyAt: Option[Instant],
    lastDigestAt: Option[Instant],
    drainSince: Option[Instant],
    drainBy: Option[AutopilotRowState.DrainBy],
    drainedAt: Option[Instant]
)

private[automation] object AutopilotRowState:
  enum Enabled derives CanEqual:
    case Enabled, Disabled
  object Enabled extends TwoCases[Enabled]:
    extension (enabled: Enabled) def enabled: Boolean = enabled == Enabled
  type ChangedBy = ChangedBy.T
  object ChangedBy extends Newtype[String, Pure]
  type Paused = Paused.T
  object Paused extends Newtype[String, Pure]
  type Strategy = Strategy.T
  object Strategy extends Newtype[String, Pure]
  type StrategyBy = StrategyBy.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object StrategyBy extends Newtype[String, Pure]
  type DrainBy = DrainBy.T
  object DrainBy extends Newtype[String, Pure]

  def made(now: Instant): AutopilotRowState =
    AutopilotRowState(
      Enabled.Disabled,
      now,
      ChangedBy(""),
      Nil,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None
    )
