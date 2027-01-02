package com.histmersion
package domain.library.managers

import domain.automation.agents.RunOptions
import domain.automation.managers.{Cron, Manager, Supervisor}
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.{Flow, ManagerKindDefinition, WorkflowDefinition}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.principal.SystemRole
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.acquisition.Work
import domain.library.workflows.{AcquisitionSweep, CurrencyCheck}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*

final class WatchKind(
    goals: WatchKind.Goals,
    ingests: WatchKind.Ingests,
    settings: Live[WatchKind.Settings],
    options: RunOptions.Writer
) extends ManagerKindDefinition:
  def kind: ManagerKindDefinition.Kind = WatchKind.kind
  def creator: Creator = LibraryKinds.creator(Creator.Workflow("watch-manager"))
  def actsAs: SystemRole = SystemRole.LibraryHousework
  def items: Vector[ManagerKindDefinition.ItemKind] = Vector(
    ManagerKindDefinition.ItemKind(
      WatchKind.sweep,
      ManagerKindDefinition.Work.Pipeline(AcquisitionSweep.definition.id),
      LibraryKinds.sweep,
      ManagerKindDefinition.ItemKind.Model.Uses,
      AcquisitionSweep.definition.roles,
      Vector.empty
    ),
    ManagerKindDefinition.ItemKind(
      WatchKind.currency,
      ManagerKindDefinition.Work.Pipeline(CurrencyCheck.definition.id),
      LibraryKinds.currency,
      ManagerKindDefinition.ItemKind.Model.NoModel,
      CurrencyCheck.definition.roles,
      Vector.empty
    ),
    ManagerKindDefinition.ItemKind(
      WatchKind.ingest,
      ManagerKindDefinition.Work.Runless,
      LibraryKinds.sweep,
      ManagerKindDefinition.ItemKind.Model.NoModel,
      Vector.empty,
      Vector(Manager.Item.StateKey("oa"))
    )
  )
  def cron: Option[Cron.Text] = Some(settings.current.cron)
  def defaults: Manager.Config = Manager.Config.empty.modify(_.maxRuns).setTo(Some(settings.current.maxRuns))
  def settingsKeys: Vector[ManagerKindDefinition.SettingKey] = LibraryKinds.watching

  def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target] =
    if item == WatchKind.ingest then
      Work.Doi
        .parsed(Work.Written.lift.carried(asked))
        .map(Manager.Item.Target.lift.carried(_))
        .toRight(NonEmptyVector.one(WatchKind.Refused.Unknown(asked)))
    else
      goal(asked).flatMap {
        case Some(goal) => Right(Manager.Item.Target.lift.carried(goal))
        case None       => Left(NonEmptyVector.one(WatchKind.Refused.Unknown(asked)))
      }

  def expand(
      manager: Manager,
      item: ManagerKindDefinition.Item,
      asked: Vector[Manager.Item.Target],
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Expansion] =
    Right(ManagerKindDefinition.Expansion(Vector.empty, Vector.empty))

  def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] = Right(())

  def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    manager.goal match
      case None       => Right(Vector.empty)
      case Some(goal) =>
        val target = Manager.Item.Target.lift.carried(goal)
        site.items(manager.id, WatchKind.open).map { open =>
          WatchKind
            .swept(manager.config)
            .filterNot(item => open.exists(found => found.kind == item && found.target == target))
            .map(item =>
              Manager.Item.Added(
                Manager.Item.Key(manager.id, item, target),
                Manager.Item.Priority.none,
                None,
                Manager.Item.State.empty,
                Manager.Item.Origin.Cron
              )
            )
        }

  def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    Right(Vector.empty)

  def dispatch(
      manager: Manager,
      item: Manager.Item,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Dispatch] =
    if item.kind == WatchKind.ingest then
      Right(ManagerKindDefinition.Dispatch.Wait(ManagerKindDefinition.Note("the ingest backlog drains it")))
    else
      goal(item.target).flatMap {
        case None =>
          Right(
            ManagerKindDefinition.Dispatch
              .Settle(Manager.Item.Status.Cancelled, Manager.Item.Outcome("the goal no longer exists"))
          )
        case Some(_) =>
          allowance(manager, item, site).map { asked =>
            val roles = items.find(_.name == item.kind).fold(Vector.empty)(_.roles)
            ManagerKindDefinition.Dispatch.Start(
              workflow(item),
              item.state,
              options.written(asked.modify(_.modelFor).setTo(Supervisor.overrides(manager.config, roles))),
              manager.config.budgetUsd.map(Manager.Config.Usd.budget)
            )
          }
      }

  private def allowance(
      manager: Manager,
      item: Manager.Item,
      site: ManagerKindDefinition.Site
  ): Either[Problems, RunOptions] =
    if item.kind == WatchKind.sweep && WatchKind.autoIngesting(manager.config) then
      for
        today <- ingests.today(manager.id, site.now)
        shared <- ingests.sharedLeft(site.now)
        backlog <- ingests.backlog(manager.id)
      yield WatchKind.ingesting(manager.config, settings.current, today, shared, backlog)
    else Right(RunOptions.none)

  private def goal(target: Manager.Item.Target): Either[Problems, Option[Goal.Slug]] =
    Goal.Slug.lift.parsed(target).toOption.fold[Either[Problems, Option[Goal.Slug]]](Right(None))(goals.goal)

  private def workflow(item: Manager.Item): WorkflowDefinition.Id =
    if item.kind == WatchKind.sweep then AcquisitionSweep.definition.id else CurrencyCheck.definition.id

  def evaluate(
      manager: Manager,
      item: Manager.Item,
      settled: ManagerKindDefinition.Settled,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Verdict] =
    Right(
      ManagerKindDefinition.Verdict.Finished(
        if item.kind == WatchKind.sweep then Manager.Item.Outcome("acquisition-sweep done")
        else Manager.Item.Outcome("currency-check done"),
        item.state
      )
    )

  def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
    if item.kind == WatchKind.ingest then Right(())
    else
      site
        .event(
          Manager.Event.Written(
            manager.id,
            Some(item.id),
            item.run,
            Manager.Event.Kind.Swept,
            Manager.Event.Text.lift.rewrapped(item.outcome.getOrElse(Manager.Item.Outcome("swept")))
          )
        )
        .map(_ => ())

  def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] =
    if item.kind == WatchKind.ingest then Vector.empty
    else
      item.outcome.toVector.map(outcome =>
        ManagerKindDefinition.Mark(
          ManagerKindDefinition.Note("last sweep"),
          ManagerKindDefinition.Note.lift.rewrapped(outcome)
        )
      )

object WatchKind:
  def kind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("watch")
  def sweep: ManagerKindDefinition.Item = ManagerKindDefinition.Item("acquisition-sweep")
  def currency: ManagerKindDefinition.Item = ManagerKindDefinition.Item("currency-check")
  def ingest: ManagerKindDefinition.Item = ManagerKindDefinition.Item("oa-ingest")

  def flows: Vector[Flow] = Vector(
    Flow(from = Flow.End.Item(sweep), to = Flow.End.Item(ingest)),
    Flow(from = Flow.End.Item(sweep), to = Flow.End.List(QueueItem.List.Acquire)),
    Flow(from = Flow.End.Item(ingest), to = Flow.End.Item(EnrichKind.item)),
    Flow(from = Flow.End.Item(currency), to = Flow.End.Decision(Approval.Kind("edge"))),
    Flow(from = Flow.End.Item(currency), to = Flow.End.Decision(Approval.Kind("status-change"))),
    Flow(from = Flow.End.Item(currency), to = Flow.End.List(QueueItem.List.Tasks))
  )

  def sites: Vector[Flow.Sited] = Vector(
    Flow.Sited(Flow.End.Item(sweep), Flow.Building.Radar),
    Flow.Sited(Flow.End.Item(ingest), Flow.Building.Shed),
    Flow.Sited(Flow.End.Item(EnrichKind.item), Flow.Building.Library)
  )

  final case class Settings(cron: Cron.Text, maxRuns: Manager.Config.Count, autoIngestPerDay: Manager.Config.Count)
      derives CanEqual

  trait Goals:
    def goal(slug: Goal.Slug): Either[Problems, Option[Goal.Slug]]

  trait Ingests:
    def today(manager: Manager.Id, now: Manager.Time): Either[Problems, IngestBacklog.Count]
    def sharedLeft(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]]
    def sharedCap(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]]
    def backlog(manager: Manager.Id): Either[Problems, Option[WatchKind.Waiting]]

  final case class Waiting(own: IngestBacklog.Count, all: IngestBacklog.Count) derives CanEqual

  enum Refused extends Problem derives CanEqual:
    case Unknown(target: Manager.Item.Target)
    def outcome: Outcome = Outcome.NotFound

  private def open: Set[Manager.Item.Status] =
    Set(Manager.Item.Status.Pending, Manager.Item.Status.Held, Manager.Item.Status.Active)

  def swept(config: Manager.Config): Vector[ManagerKindDefinition.Item] =
    config.sweeps.fold(Vector(sweep, currency))(chosen =>
      Vector(
        Option.when(chosen.contains(Manager.Config.Sweep("acquisition")))(sweep),
        Option.when(chosen.contains(Manager.Config.Sweep("currency")))(currency)
      ).flatten
    )

  private def autoIngesting(config: Manager.Config): Boolean =
    config.autoIngest.contains(Manager.Config.Flag(literal = true))

  def ingesting(
      config: Manager.Config,
      settings: Settings,
      today: IngestBacklog.Count,
      shared: Option[IngestBacklog.Count],
      backlog: Option[Waiting]
  ): RunOptions =
    if autoIngesting(config) then
      val perDay = config.autoIngestPerDay.getOrElse(settings.autoIngestPerDay)
      val allowed = IngestBacklog.sweepAllowance(
        own = IngestBacklog.Count.left(perDay, today),
        shared = shared,
        ownBacklog = backlog.fold(IngestBacklog.Count.none)(_.own),
        allBacklog = backlog.fold(IngestBacklog.Count.none)(_.all)
      )
      RunOptions.none
        .modify(_.autoIngest)
        .setTo(IngestBacklog.Count.positive(allowed).map(RunOptions.Count.lift.rewrapped(_)))
        .modify(_.oaBacklog)
        .setTo(backlog.map(_ => RunOptions.Switch.On))
    else RunOptions.none
