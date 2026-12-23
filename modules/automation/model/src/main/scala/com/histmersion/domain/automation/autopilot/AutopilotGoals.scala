package com.histmersion
package domain.automation.autopilot

import domain.automation.approvals.ApprovalService
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.goals.GoalService
import domain.automation.subjects.{Approval, Goal, Subject}
import domain.kernel.problem.Problems

final class AutopilotGoals(proposals: ApprovalService.Proposals, goals: GoalService, focus: FocusService)
    extends CheckedDecisions.Goals:
  def goalPlan(record: ApprovalService.Record): Either[Problems, Option[GoalPlanCheck]] =
    proposals.read(record).flatMap {
      case ApprovalService.Content.Plan(plan) =>
        goals.snapshot.map { state =>
          val goal = GoalService.State.canonical(state, Goal.Slug.lift.carried(record.proposed.subject))
          Some(
            GoalPlanCheck(
              subGoals = AutopilotPolicy.Count.size(plan.subGoals),
              queries = AutopilotPolicy.Count.size(plan.queries),
              works = AutopilotPolicy.Count.size(plan.works),
              depth = AutopilotPolicy.depth(goal, AutopilotGoals.parentOf(state)),
              openSubGoals = AutopilotPolicy.openSubGoals(goal, AutopilotGoals.childrenOf(state))
            )
          )
        }
      case ApprovalService.Content.Subject(_) | ApprovalService.Content.Source(_) => Right(None)
    }

  def standings(records: Vector[ApprovalService.Record]): Either[Problems, Map[Approval.Id, GoalFocus.Level]] =
    for
      state <- goals.snapshot
      rows <- focus.state
    yield
      val levels = rows.rows.map(row => row.goal -> GoalFocus.Level.standing(row.priority, row.pin)).toMap
      records
        .flatMap(record =>
          AutopilotGoals.goalOf(state, record.proposed.subject).flatMap(levels.get).map(record.id -> _)
        )
        .toMap

  def unfinished: Either[Problems, AutopilotPolicy.Count] =
    goals.snapshot.map(AutopilotGoals.unfinished)

object AutopilotGoals:
  def parentOf(state: GoalService.State): Goal.Slug -> Option[Goal.Slug] =
    slug => GoalService.State.located(state, slug).flatMap(GoalService.State.parent(state, _))

  def childrenOf(state: GoalService.State): Goal.Slug -> Vector[(Goal.Slug, Goal.Status)] =
    slug =>
      GoalService.State
        .located(state, slug)
        .fold(Vector.empty)(GoalService.State.children(state, _).map(child => child.goal.slug -> child.goal.status))

  def unfinished(state: GoalService.State): AutopilotPolicy.Count =
    AutopilotPolicy.unfinishedPlanned(
      state.goals.map(goal =>
        goal.goal.status -> (if goal.planApprovedAt.nonEmpty then AutopilotPolicy.Plan.Planned
                             else AutopilotPolicy.Plan.Needed)
      )
    )

  def goalOf(state: GoalService.State, subject: Subject): Option[Goal.Slug] =
    GoalService.State
      .located(state, Goal.Slug.lift.carried(subject))
      .map(_.goal.slug)
      .orElse(
        state.goals
          .filter(goal => goal.links.exists(link => link.kind == Goal.Link.Kind.Article && link.ref == subject))
          .map(_.goal.slug)
          .sorted(using Goal.Slug.listed)
          .headOption
      )
