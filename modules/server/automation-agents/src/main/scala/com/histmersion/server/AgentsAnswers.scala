package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.automation.autopilot.{AutopilotAnswers, AutopilotControllers}
import domain.automation.goals.{GoalControllers, GoalRecordService, GoalService}
import domain.automation.managers.{Cron, Manager, ManagerAnswers, ManagerControllers, ManagerService, Steering}
import domain.automation.managers.hints.{HintBook, HintEffect, HintRecorder}
import domain.automation.models.{
  Admissions,
  Misread,
  ModelControllers,
  ModelPicker,
  ModelWording,
  PlanRefresh,
  ProviderControllers,
  ProviderSwitchControllers,
  Spending,
  ToolLoop
}
import domain.automation.scheduler.{SchedulerAnswers, SchedulerControllers, SchedulerService}
import domain.kernel.problem.Problem
import kernel.boundary.text.Show.shown
import operations.registry.Answers

final class AgentsAnswers private (lower: Answers) extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case spent: Spending.Problem                     => ModelWording.spending(spent)
    case admitted: Admissions.Problem                => ModelWording.spending(admitted)
    case misread: Misread                            => ModelWording.spending(misread)
    case picked: ModelPicker.Problem                 => ModelWording.spending(picked)
    case refreshed: PlanRefresh.Problem              => ModelWording.refresh(refreshed)
    case asked: ModelControllers.Problem             => ModelWording.controllers(asked)
    case probed: ProviderControllers.Problem         => ModelWording.providers(probed)
    case switched: ProviderSwitchControllers.Refused => ModelWording.switches(switched)
    case answer: ToolLoop.Problem                    => ModelWording.undecoded(answer)
    case refused: ManagerService.Refused             => ManagerAnswers.manager(refused)
    case refused: Steering.Refused                   => ManagerAnswers.steering(refused)
    case refused: ManagerControllers.Refused         => ManagerAnswers.controllers(refused)
    case refused: Manager.Config.Refused             => ManagerAnswers.settings(refused)
    case refused: Cron.Refused                       => ManagerAnswers.cron(refused)
    case refused: HintEffect.Refused                 => ManagerAnswers.hint(refused)
    case refused: HintBook.Refused                   => ManagerAnswers.book(refused)
    case refused: HintRecorder.Refused               => ManagerAnswers.recorder(refused)
    case refused: SchedulerService.Refused           => SchedulerAnswers.service(refused)
    case refused: SchedulerControllers.Refused       => SchedulerAnswers.controllers(refused)
    case refused: AutopilotControllers.Refused       => AutopilotAnswers.controllers(refused)
    case refused: GoalRecordService.Refused          => AgentsAnswers.goal(refused)
    case asked: GoalControllers.Problem              => AgentsAnswers.goal(asked)
    case refused: GoalService.Refused                => AgentsAnswers.goal(refused)
    case AgentsComposition.Unconfigured.Scheduler    =>
      UtilAnswers.entry(
        WireProblem.Group("scheduler"),
        WireProblem.Case("Unconfigured"),
        WireProblem.Text("the scheduler is not configured: the managers' tick needs it")
      )
    case _ => lower.wire(problem)

object AgentsAnswers:
  def apply(): AgentsAnswers = new AgentsAnswers(RunsAnswers())

  import UtilAnswers.{entry, text}

  private def goal(problem: GoalRecordService.Refused): WireProblem = problem match
    case GoalRecordService.Refused.Missing(slug) =>
      entry(WireProblem.Group("goal"), WireProblem.Case("Missing"), text(s"no goal slug '${slug.shown}'"))
    case GoalRecordService.Refused.Orphaned(parent) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("Orphaned"),
        text(s"parentSlug: no goal slug '${parent.shown}'")
      )
    case GoalRecordService.Refused.Unnamed(slug) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("Unnamed"),
        text(
          s"'${slug.shown}' is not a goal slug (lower-case letters, digits, '_', '.' and '-', at most 121 characters)"
        )
      )
    case GoalRecordService.Refused.Taken(slug) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("Taken"),
        text(s"goal slug '${slug.shown}' is another goal's slug or old slug")
      )

  private def goal(problem: GoalControllers.Problem): WireProblem = problem match
    case GoalControllers.Problem.UnknownStatus(word) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("UnknownStatus"),
        text(s"unknown goal status '${word.shown}' (one of: planned, seeding, compiled, reviewed, done)")
      )
    case GoalControllers.Problem.UnknownKind(word) =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("UnknownKind"),
        text(s"unknown goal link kind '${word.shown}' (one of: source, article, query, queue-item)")
      )
    case GoalControllers.Problem.Malformed(newtype) =>
      entry(WireProblem.Group("goal"), WireProblem.Case("Malformed"), text(s"not a valid ${newtype.text}"))

  private def goal(problem: GoalService.Refused): WireProblem = problem match
    case GoalService.Refused.Concurrent =>
      entry(
        WireProblem.Group("goal"),
        WireProblem.Case("Concurrent"),
        WireProblem.Text("the goal changed while it was being written; read it again")
      )
    case GoalService.Refused.Taken =>
      entry(WireProblem.Group("goal"), WireProblem.Case("Taken"), WireProblem.Text("the goal slug is taken"))
    case GoalService.Refused.Missing =>
      entry(WireProblem.Group("goal"), WireProblem.Case("Missing"), WireProblem.Text("no such goal"))
