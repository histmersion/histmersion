package com.histmersion
package domain.automation.worklists

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.TwoCases

enum QueueScope:
  case Open

  case All

  case ForJob(job: QueueScope.ForJob.Job)

  case ForGoal(
      goal: QueueScope.ForGoal.Goal,
      linked: Set[QueueScope.ForGoal.Linked],
      withDone: QueueScope.ForGoal.WithDone
  )

object QueueScope:
  object ForJob:
    type Job = Job.T
    object Job extends Newtype[String, Pure]
  object ForGoal:
    type Goal = Goal.T
    object Goal extends Newtype[String, Pure]
    type Linked = Linked.T
    object Linked extends Newtype[String, Pure]
    enum WithDone derives CanEqual:
      case WithDone, OpenOnly
    object WithDone extends TwoCases[WithDone]:
      extension (withDone: WithDone) def withDone: Boolean = withDone == WithDone
