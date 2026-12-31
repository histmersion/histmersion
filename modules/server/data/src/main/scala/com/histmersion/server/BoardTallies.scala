package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import domain.automation.goals.GoalService
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.problem.Problems
import domain.personal.{Personal, Seen}

final class BoardTallies(queues: QueueService, approvals: ApprovalService, goals: GoalService) extends Seen.Tallies:
  def tally(window: Seen.Window): Either[Problems, Seen.Tally] = window match
    case Seen.Window.Goals =>
      goals.tally.map(found =>
        Seen.Tally(
          count = Seen.Count.lift.carried(found.goals),
          latest = found.latest.map(Personal.Time.lift.carried(_))
        )
      )
    case Seen.Window.Approvals =>
      approvals.tally.map(found =>
        Seen.Tally(
          count = Seen.Count.lift.carried(found.open),
          latest = found.latest.map(Personal.Time.lift.carried(_))
        )
      )
    case Seen.Window.Tasks   => listed(QueueItem.List.Tasks)
    case Seen.Window.Acquire => listed(QueueItem.List.Acquire)
    case Seen.Window.Log     => listed(QueueItem.List.Log)

  private def listed(list: QueueItem.List): Either[Problems, Seen.Tally] =
    queues
      .tally(list)
      .map(found =>
        Seen
          .Tally(count = Seen.Count.lift.carried(found.open), latest = found.latest.map(Personal.Time.lift.carried(_)))
      )
