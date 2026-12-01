package com.histmersion
package domain.automation.goals

import com.histmersion.domain.automation.Goal
import io.github.iltotore.iron.constraint.any.Pure
private[automation] trait GoalLinkTargets:
  def title(kind: Goal.LinkKind, ref: BGoalLinkRow.Ref): Option[GoalLinkTargets.LinkTitle]
  def queueList(ref: BGoalLinkRow.Ref): Option[GoalLinkTargets.QueueLines]

private[automation] object GoalLinkTargets:
  type LinkTitle = LinkTitle.T
  object LinkTitle extends Newtype[String, Pure]
  type QueueLines = QueueLines.T
  object QueueLines extends Newtype[String, Pure]

  val none: GoalLinkTargets = new GoalLinkTargets:
    def title(kind: Goal.LinkKind, ref: BGoalLinkRow.Ref): Option[LinkTitle] = None
    def queueList(ref: BGoalLinkRow.Ref): Option[QueueLines] = None
