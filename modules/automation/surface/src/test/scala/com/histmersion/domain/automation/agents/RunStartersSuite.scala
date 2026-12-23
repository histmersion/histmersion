package com.histmersion
package domain.automation.agents

import domain.automation.managers.{Cron, Manager}
import domain.automation.workflows.{ManagerKindDefinition, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class RunStartersSuite extends FunSuite:
  import RunStartersSuite.*

  private val clock = Clock.fixed(Instant.parse("2026-12-23T12:00:00Z"), ZoneOffset.UTC)

  private def master(pipeline: WorkflowDefinition.Id, manager: Option[RunJobs.Manager]): RunService.Record =
    RunService.Record(
      RunJobs
        .Row(
          IdSource.counting(clock.instant()).next[RunJobs.Row](),
          RunJobs.Status("paused"),
          RunJobs.Pipeline.lift.rewrapped(pipeline),
          RunJobs.Target("zzsmith2020"),
          RunJobs.Document("{}"),
          RunJobs.Dry.No,
          Creator.Unknown(None),
          created = RunJobs.Stamp.now(clock),
          updated = RunJobs.Stamp.now(clock)
        )
        .modify(_.specification.manager)
        .setTo(manager),
      RunState.Paused
    )

  private val enrich = WorkflowDefinition.Id("enrich-source")
  private val sweep = WorkflowDefinition.Id("acquisition-sweep")
  private val currency = WorkflowDefinition.Id("currency-check")
  private val review = WorkflowDefinition.Id("review-article")
  private val compile = WorkflowDefinition.Id("compile-article")
  private val propose = WorkflowDefinition.Id("propose-articles")
  private val contested = WorkflowDefinition.Id("contested")

  private def starters: RunStarters = RunStarters(
    Vector(
      Kind(SystemRole.LibraryHousework, Vector(enrich)),
      Kind(SystemRole.LibraryHousework, Vector(sweep, currency)),
      Kind(SystemRole.ResearchKinds, Vector(review, compile)),
      Kind(SystemRole.ResearchKinds, Vector(propose, compile)),
      Kind(SystemRole.Managers, Vector(contested)),
      Kind(SystemRole.Autopilot, Vector(contested))
    )
  )

  test("H2: a run master left with no starter acts as the role of the manager kind whose items start its workflow"):
    assertEquals(
      starters.starter(master(enrich, Some(RunJobs.Manager("enrich")))),
      Right(Principal.System(SystemRole.LibraryHousework))
    )
    assertEquals(
      starters.starter(master(currency, Some(RunJobs.Manager("watch:goal")))),
      Right(Principal.System(SystemRole.LibraryHousework))
    )
    assertEquals(
      starters.starter(master(compile, Some(RunJobs.Manager("seed:goal")))),
      Right(Principal.System(SystemRole.ResearchKinds))
    )

  test("H2: a person's run master left with no starter acts as the trusted local caller master wrote as"):
    assertEquals(starters.starter(master(review, None)), Right(Principal.Local))
    assertEquals(starters.starter(master(WorkflowDefinition.Id("anything"), None)), Right(Principal.Local))

  test("H2: a manager's run whose workflow no kind or several roles start is refused, never widened"):
    assert(starters.starter(master(WorkflowDefinition.Id("unregistered"), Some(RunJobs.Manager("enrich")))).isLeft)
    assert(starters.starter(master(contested, Some(RunJobs.Manager("enrich")))).isLeft)

  test("a stored starter wins, and an anonymous one is refused"):
    val record = master(enrich, Some(RunJobs.Manager("enrich")))
    val person = Principal.System(SystemRole.Housekeeping)
    assertEquals(starters.starter(record.modify(_.row.starter).setTo(Some(person))), Right(person))
    assert(starters.starter(record.modify(_.row.starter).setTo(Some(Principal.Anonymous))).isLeft)

object RunStartersSuite:
  private def job(workflow: WorkflowDefinition.Id): ManagerKindDefinition.JobType =
    ManagerKindDefinition.JobType(
      ManagerKindDefinition.JobType.Wire.lift.rewrapped(workflow),
      ManagerKindDefinition.JobType.Label.lift.rewrapped(workflow),
      ManagerKindDefinition.JobType.Priority(1),
      ManagerKindDefinition.JobType.Weight(1)
    )

  final class Kind(val actsAs: SystemRole, workflows: Vector[WorkflowDefinition.Id]) extends ManagerKindDefinition:
    def kind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("scripted")
    def creator: Creator = Creator.unrecorded
    def items: Vector[ManagerKindDefinition.ItemKind] = workflows.map(workflow =>
      ManagerKindDefinition.ItemKind(
        ManagerKindDefinition.Item.lift.rewrapped(workflow),
        ManagerKindDefinition.Work.Pipeline(workflow),
        job(workflow),
        ManagerKindDefinition.ItemKind.Model.NoModel,
        Vector.empty,
        Vector.empty
      )
    ) :+ ManagerKindDefinition.ItemKind(
      ManagerKindDefinition.Item("runless"),
      ManagerKindDefinition.Work.Runless,
      job(WorkflowDefinition.Id("runless")),
      ManagerKindDefinition.ItemKind.Model.NoModel,
      Vector.empty,
      Vector.empty
    )
    def cron: Option[Cron.Text] = None
    def defaults: Manager.Config = Manager.Config.empty
    def settingsKeys: Vector[ManagerKindDefinition.SettingKey] = Vector.empty
    def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target] =
      Right(asked)
    def expand(
        manager: Manager,
        item: ManagerKindDefinition.Item,
        asked: Vector[Manager.Item.Target],
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Expansion] =
      Right(ManagerKindDefinition.Expansion(Vector.empty, Vector.empty))
    def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] = Right(
      ()
    )
    def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
      Right(Vector.empty)
    def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
      Right(Vector.empty)
    def dispatch(
        manager: Manager,
        item: Manager.Item,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Dispatch] =
      Right(ManagerKindDefinition.Dispatch.Wait(ManagerKindDefinition.Note("scripted")))
    def evaluate(
        manager: Manager,
        item: Manager.Item,
        settled: ManagerKindDefinition.Settled,
        site: ManagerKindDefinition.Site
    ): Either[Problems, ManagerKindDefinition.Verdict] =
      Right(ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("done"), item.state))
    def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
      Right(())
    def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] = Vector.empty
