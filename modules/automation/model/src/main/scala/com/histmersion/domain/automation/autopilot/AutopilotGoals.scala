package com.histmersion
package domain.automation.autopilot

import domain.automation.approvals.ApprovalService
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.goals.GoalService
import domain.automation.subjects.{Approval, Goal}
import domain.kernel.problem.Problems

final class AutopilotGoals(proposals: ApprovalService.Proposals, goals: GoalService, focus: FocusService)
    extends CheckedDecisions.Goals:
  def goalPlan(record: ApprovalService.Record): Either[Problems, Option[GoalPlanCheck]] =
    proposals.read(record).flatMap {
      case ApprovalService.Content.Plan(plan) =>
        goals.snapshot.map { state =>
          val goal = Goal.Slug.lift.carried(record.proposed.subject)
          val parentOf: Goal.Slug -> Option[Goal.Slug] =
            slug => GoalService.State.located(state, slug).flatMap(GoalService.State.parent(state, _))
          Some(
            GoalPlanCheck(
              subGoals = AutopilotPolicy.Count.size(plan.subGoals),
              queries = AutopilotPolicy.Count.size(plan.queries),
              works = AutopilotPolicy.Count.size(plan.works),
              depth = AutopilotPolicy.depth(goal, parentOf)
            )
          )
        }
      case ApprovalService.Content.Subject(_) | ApprovalService.Content.Source(_) => Right(None)
    }

  def standings(records: Vector[ApprovalService.Record]): Either[Problems, Map[Approval.Id, GoalFocus.Level]] =
    focus.state.map { state =>
      val levels = state.rows.map(row => row.goal -> GoalFocus.Level.standing(row.priority, row.pin)).toMap
      records.flatMap(record => levels.get(Goal.Slug.lift.carried(record.proposed.subject)).map(record.id -> _)).toMap
    }
