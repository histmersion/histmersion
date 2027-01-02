package com.histmersion
package domain.automation.scheduler

import domain.automation.agents.{RunService, RunState}
import domain.automation.managers.Manager
import domain.automation.subjects.{Approval, Goal}
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait SchedulerService:
  def pass(excluded: Set[Manager.Item.Id]): Either[Problems, SchedulerService.Decision]
  def dry: Either[Problems, SchedulerService.Decision]
  def status: Either[Problems, SchedulerService.Status]
  def schedule: Either[Problems, Schedule]
  def why(asked: SchedulerService.Asked): Either[Problems, SchedulerService.Explanation]
  def stalls(days: Stalls.Days): Either[Problems, Stalls.Report]
  def choose(choice: SchedulerService.Choice, by: SchedulerService.By): Either[Problems, SchedulerService.Status]

object SchedulerService:
  type By = By.T
  object By extends Newtype[String, Pure]

  type Position = Position.T
  object Position extends Newtype[Int, Pure]:
    private[SchedulerService] def of(index: Int): Position = carry(index + 1)

  enum Choice derives CanEqual:
    case Use(strategy: Ranking.Strategy)
    case Default

  final case class Chosen(strategy: Ranking.Strategy, by: Option[By], at: Option[Manager.Time]) derives CanEqual

  enum Asked derives CanEqual:
    case Item(id: Manager.Item.Id)
    case Target(target: Manager.Item.Target)

  enum Mode derives CanEqual:
    case Live, Dry

  enum From derives CanEqual:
    case Person, Config

  final case class Started(candidate: Snapshot.Candidate, reason: Ranking.Reason) derives CanEqual

  final case class Waiting(candidate: Snapshot.Candidate, ranked: Ranking.Ranked, why: Pass.Why, position: Position)
      derives CanEqual

  final case class Decision(
      mode: Mode,
      strategy: Ranking.Strategy,
      from: From,
      started: Vector[Started],
      waiting: Vector[Waiting],
      snapshot: Snapshot
  ) derives CanEqual

  final case class Settings(
      ranking: Ranking.Settings,
      maxRuns: Pass.Places,
      overcommit: Pass.Percent,
      limits: Snapshot.Limits
  ) derives CanEqual

  final case class Status(
      decision: Decision,
      chosen: Option[Chosen],
      settings: Settings,
      lastPass: Option[Manager.Time],
      at: Manager.Time
  ) derives CanEqual

  final case class Explanation(item: Manager.Item, code: Explanation.Code) derives CanEqual

  object Explanation:
    enum Code derives CanEqual:
      case Started(reason: Ranking.Reason)
      case Waiting(why: Pass.Why, position: Position)
      case NotDue(at: Manager.Time)
      case Paused(manager: Manager.Id, state: Manager.State)
      case Held(reason: Manager.Item.Hold.Reason)
      case Person(approval: Option[Approval.Id])
      case Running(state: Option[RunState])
      case Settled(status: Manager.Item.Status, outcome: Option[Manager.Item.Outcome])
      case Unseen

  enum Refused extends Problem derives CanEqual:
    case NoOpenItem(target: Manager.Item.Target)

    def outcome: Outcome = Outcome.NotFound

  trait Snapshots extends Explaining:
    def read(window: Ranking.Slots): Either[Problems, Snapshot.Read]
    def item(id: Manager.Item.Id): Either[Problems, Manager.Item]

  trait Repository:
    def chosen(using ReadTx): Either[Problems, Option[Chosen]]
    def chose(strategy: Option[Ranking.Strategy], by: By, at: Manager.Time)(using WriteTx): Either[Problems, Unit]

  def apply(
      transactor: Transactor,
      repository: Repository,
      snapshots: Snapshots,
      settings: Settings,
      clock: Clock
  ): SchedulerService = Implementation(transactor, repository, snapshots, settings, clock)

  trait Store:
    def service(snapshots: Snapshots, settings: Settings): SchedulerService

  def store(transactor: Transactor, repository: Repository, clock: Clock): Store = new Store:
    def service(snapshots: Snapshots, settings: Settings): SchedulerService =
      Implementation(transactor, repository, snapshots, settings, clock)

  object InMemory:
    def store(shared: SharedState[Option[Chosen]], clock: Clock): Store = new Store:
      def service(snapshots: Snapshots, settings: Settings): SchedulerService =
        InMemory(shared, snapshots, settings, clock)

  def decided(snapshot: Snapshot, settings: Settings, chosen: Option[Chosen], mode: Mode): Decision =
    val strategy = chosen.fold(settings.ranking.strategy)(_.strategy)
    val byItem = snapshot.candidates.map(candidate => candidate.item.id -> candidate).toMap
    val ranked = Ranking(settings.ranking.modify(_.strategy).setTo(strategy))
      .ordered(snapshot.candidates.map(_.entry), snapshot.recent, Ranking.Slots.none, snapshot.at)
      .flatMap(found => byItem.get(found.entry.item).map(_ -> found))
    val limits = Pass.Limits(
      maxRuns = settings.maxRuns,
      occupied = snapshot.occupied,
      poolCaps = snapshot.poolCaps,
      poolBusy = snapshot.poolBusy,
      overcommit = settings.overcommit,
      managerCaps = snapshot.managerCaps,
      managerBusy = snapshot.managerBusy,
      drain = snapshot.drain
    )
    val decision = Pass(limits).decide(ranked.map(_._1.candidate))
    val rankedById = ranked.map((candidate, found) => candidate.item.id -> (candidate, found)).toMap
    Decision(
      mode = mode,
      strategy = strategy,
      from = chosen.fold(From.Config)(_ => From.Person),
      started = ranked.collect {
        case (candidate, found) if decision.started.contains(candidate.item.id) => Started(candidate, found.reason)
      },
      waiting = decision.waiting.zipWithIndex.flatMap((waiting, index) =>
        rankedById
          .get(waiting.item)
          .map((candidate, found) => Waiting(candidate, found, waiting.why, Position.of(index)))
      ),
      snapshot = snapshot
    )

  def explained(item: Manager.Item, decision: Decision, site: Explaining): Either[Problems, Explanation.Code] =
    item.status match
      case Manager.Item.Status.Pending =>
        decision.started.find(_.candidate.item.id == item.id) match
          case Some(started) => Right(Explanation.Code.Started(started.reason))
          case None          =>
            decision.waiting.find(_.candidate.item.id == item.id) match
              case Some(waiting) => Right(Explanation.Code.Waiting(waiting.why, waiting.position))
              case None          =>
                item.notBefore.filterNot(at => Manager.Time.due(time = at, now = decision.snapshot.at)) match
                  case Some(at) => Right(Explanation.Code.NotDue(at))
                  case None     =>
                    site
                      .manager(item.manager)
                      .map(manager =>
                        if manager.state == Manager.State.Active then Explanation.Code.Unseen
                        else Explanation.Code.Paused(manager.id, manager.state)
                      )
      case Manager.Item.Status.Held =>
        Right(item.hold.fold(Explanation.Code.Held(Manager.Item.Hold.Reason("held"))) { hold =>
          hold.untilApproval.fold(Explanation.Code.Held(hold.reason))(approval =>
            Explanation.Code.Person(Some(approval))
          )
        })
      case Manager.Item.Status.Active =>
        site.run(item).map {
          case Some(record) if record.state == RunState.Waiting => Explanation.Code.Person(None)
          case found                                            => Explanation.Code.Running(found.map(_.state))
        }
      case Manager.Item.Status.Done | Manager.Item.Status.Stopped | Manager.Item.Status.Failed |
          Manager.Item.Status.Cancelled =>
        Right(Explanation.Code.Settled(item.status, item.outcome))

  trait Explaining:
    def manager(id: Manager.Id): Either[Problems, Manager]
    def run(item: Manager.Item): Either[Problems, Option[RunService.Record]]

  private def waitsByGoal(decision: Decision): Map[Goal.Slug, Vector[Pass.Why]] =
    decision.waiting
      .flatMap(waiting => waiting.candidate.goal.map(_ -> waiting.why))
      .groupMap(_._1)(_._2)

  sealed abstract class Passes(snapshots: Snapshots, settings: Settings, clock: Clock) extends SchedulerService:
    private val last = AtomicReference[Option[Decision]](None)
    private val lastPass = AtomicReference[Option[Manager.Time]](None)

    protected def chosen: Either[Problems, Option[Chosen]]
    protected def recorded(strategy: Option[Ranking.Strategy], by: By, at: Manager.Time): Either[Problems, Unit]

    private def snapshot(excluded: Set[Manager.Item.Id]): Either[Problems, Snapshot] =
      snapshots
        .read(settings.limits.shareWindow)
        .map(read =>
          Snapshot
            .of(read, settings.limits, Manager.Time.at(clock))
            .modify(_.candidates)
            .using(_.filterNot(candidate => excluded.contains(candidate.item.id)))
        )

    private def decision(mode: Mode, excluded: Set[Manager.Item.Id]): Either[Problems, Decision] =
      for
        found <- snapshot(excluded)
        choice <- chosen
      yield decided(found, settings, choice, mode)

    def pass(excluded: Set[Manager.Item.Id]): Either[Problems, Decision] =
      decision(Mode.Live, excluded).map { found =>
        last.set(Some(found))
        lastPass.set(Some(found.snapshot.at))
        found
      }

    def dry: Either[Problems, Decision] = decision(Mode.Dry, Set.empty)

    private def current: Either[Problems, Decision] = last.get().fold(dry)(Right(_))

    def status: Either[Problems, Status] =
      for
        found <- current
        choice <- chosen
      yield Status(found, choice, settings, lastPass.get(), Manager.Time.at(clock))

    def schedule: Either[Problems, Schedule] =
      for
        found <- current
        read <- snapshots.read(settings.limits.shareWindow)
      yield Schedule.of(read.managers, read.items, found, Manager.Time.at(clock), lastPass.get())

    def why(asked: Asked): Either[Problems, Explanation] =
      for
        item <- asked match
          case Asked.Item(id)       => snapshots.item(id)
          case Asked.Target(target) =>
            snapshots
              .read(settings.limits.shareWindow)
              .flatMap(read =>
                read.items
                  .filter(item => item.target == target && !Manager.Item.Status.settled(item.status))
                  .sorted(using Manager.Item.listed)
                  .headOption
                  .toRight(NonEmptyVector.one(Refused.NoOpenItem(target)))
              )
        found <- current
        code <- explained(item, found, snapshots)
      yield Explanation(item, code)

    def stalls(days: Stalls.Days): Either[Problems, Stalls.Report] =
      current.map(found => Stalls.report(found.snapshot, waitsByGoal(found), days))

    def choose(choice: Choice, by: By): Either[Problems, Status] =
      val strategy = choice match
        case Choice.Use(strategy) => Some(strategy)
        case Choice.Default       => None
      recorded(strategy, by, Manager.Time.at(clock)).flatMap { _ =>
        last.set(None)
        status
      }

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      snapshots: Snapshots,
      settings: Settings,
      clock: Clock
  ) extends Passes(snapshots, settings, clock):
    protected def chosen: Either[Problems, Option[Chosen]] = transactor.read(repository.chosen)
    protected def recorded(strategy: Option[Ranking.Strategy], by: By, at: Manager.Time): Either[Problems, Unit] =
      transactor.write(repository.chose(strategy, by, at))

  final class InMemory(shared: SharedState[Option[Chosen]], snapshots: Snapshots, settings: Settings, clock: Clock)
      extends Passes(snapshots, settings, clock):
    protected def chosen: Either[Problems, Option[Chosen]] = Right(shared.get())
    protected def recorded(strategy: Option[Ranking.Strategy], by: By, at: Manager.Time): Either[Problems, Unit] =
      shared.atomically {
        shared.set(strategy.map(Chosen(_, Some(by), Some(at))))
        Right(())
      }
