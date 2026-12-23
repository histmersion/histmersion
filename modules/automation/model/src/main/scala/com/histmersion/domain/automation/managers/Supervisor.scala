package com.histmersion
package domain.automation.managers

import domain.automation.agents.{AgentRole, Engine, Lease, LeaseService, RunOptions, RunService, RunState}
import domain.automation.autopilot.Housekeeper
import domain.automation.models.{Budgets, Chain}
import domain.automation.scheduler.SchedulerService
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.{Outcome, Problems}
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*

import java.time.{Clock, Duration}

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class Supervisor(
    managers: ManagerService,
    runs: RunService,
    engine: Engine,
    leases: LeaseService,
    schedules: ScheduleService,
    kinds: Vector[ManagerKindDefinition],
    approvals: Supervisor.Approvals,
    tasks: Supervisor.Tasks,
    scheduler: SchedulerService,
    settings: Supervisor.Settings,
    caps: Supervisor.Caps,
    clock: Clock,
    sources: Supervisor.Sources
) extends SharedCapability:
  private def now: Manager.Time = Manager.Time.at(clock)

  private val site: ManagerKindDefinition.Site = Supervisor.KindSite(managers, approvals, clock)

  def tick(lease: Lease)(using Creator): Either[Problems, Supervisor.Report] = tick(lease, Supervisor.Chores.none)

  def tick(lease: Lease, chores: Supervisor.Chores^)(using Creator): Either[Problems, Supervisor.Report] =
    val converted = Supervisor.Report.of(
      None,
      leases
        .fenced(lease)(schedules.converted)
        .map(found => Supervisor.Report.empty.modify(_.converted).setTo(found.map(_.watcher)))
    )
    managers.listed.map { listed =>
      val known = listed.flatMap(manager => kinds.find(_.kind == manager.kind).map(manager -> _))
      val reports = known.map((manager, kind) => Supervisor.Report.of(Some(manager.id), upkeep(lease, manager, kind)))
      val housework = Supervisor.Report.of(
        None,
        leases
          .fenced(lease)(Right(()))
          .flatMap(_ => chores.round)
          .map(turns => Supervisor.Report.empty.modify(_.housework).setTo(turns))
      )
      val dispatched = dispatch(lease)
      val pruned = leases.fenced(lease)(managers.pruned(Manager.Time.before(now, settings.keepEvents))).map(_.size)
      Supervisor.Report
        .joined((converted +: reports) ++ Vector(housework, dispatched))
        .modify(_.failures)
        .using(_ ++ pruned.left.toOption.map(Supervisor.Failure(None, _)).toVector)
    }

  private def upkeep(lease: Lease, manager: Manager, kind: ManagerKindDefinition): Either[Problems, Supervisor.Report] =
    for
      evaluated <- evaluated(lease, manager, kind)
      released <- released(lease, manager)
      fired <- fired(lease, manager, kind)
      refilled <-
        if manager.state == Manager.State.Active then leases.fenced(lease)(kind.refill(manager, site).flatMap(added(_)))
        else Right(Vector.empty)
    yield Supervisor.Report(
      started = Vector.empty,
      evaluated = evaluated,
      released = released,
      fired = fired.toVector,
      added = refilled,
      converted = Vector.empty,
      housework = Vector.empty,
      failures = Vector.empty
    )

  private def added(items: Vector[Manager.Item.Added]): Either[Problems, Vector[Manager.Item.Id]] =
    Supervisor.all(items)(item => managers.add(item).map(_.id))

  private def evaluated(
      lease: Lease,
      manager: Manager,
      kind: ManagerKindDefinition
  ): Either[Problems, Vector[Manager.Item.Id]] =
    managers.items(manager.id, Set(Manager.Item.Status.Active)).flatMap { active =>
      Supervisor.all(active)(item => evaluate(lease, manager, kind, item)).map(_.flatten)
    }

  private def evaluate(
      lease: Lease,
      manager: Manager,
      kind: ManagerKindDefinition,
      item: Manager.Item
  ): Either[Problems, Option[Manager.Item.Id]] =
    item.run match
      case None                                      => requeued(lease, item)
      case Some(run) if item.evaluated.contains(run) => Right(None)
      case Some(run)                                 =>
        runs.found(run) match
          case Left(problems) if problems.toVector.exists(_.outcome == Outcome.NotFound) => requeued(lease, item)
          case Left(problems)                                                            => Left(problems)
          case Right(record)                                                             =>
            Supervisor.settled(record.state) match
              case None          => Right(None)
              case Some(outcome) =>
                leases.fenced(lease) {
                  val verdict = outcome match
                    case ManagerKindDefinition.Settled.Outcome.Done =>
                      kind.evaluate(manager, item, ManagerKindDefinition.Settled(run, outcome, None), site)
                    case ManagerKindDefinition.Settled.Outcome.Failed =>
                      Right(ManagerKindDefinition.Verdict.Redo(ManagerKindDefinition.Note("run failed")))
                    case ManagerKindDefinition.Settled.Outcome.Cancelled =>
                      Right(
                        ManagerKindDefinition.Verdict.Stop(
                          Manager.Item.Outcome("stopped: its run was cancelled"),
                          None,
                          item.state
                        )
                      )
                  verdict.flatMap(found => applied(lease, manager, item, run, found)).map(_ => Some(item.id))
                }

  private def requeued(lease: Lease, item: Manager.Item): Either[Problems, Option[Manager.Item.Id]] =
    leases.fenced(lease) {
      val change = Manager.Item.Change
        .of(item)
        .modify(_.status)
        .setTo(Manager.Item.Status.Pending)
        .modify(_.run)
        .setTo(None)
        .modify(_.outcome)
        .setTo(Some(Manager.Item.Outcome("its run is gone; queued again")))
      managers
        .transition(item.id, Manager.Item.Status.Active, change, Manager.Item.Status.Move.Proceed)
        .map(_ => Some(item.id))
    }

  private def applied(
      lease: Lease,
      manager: Manager,
      item: Manager.Item,
      run: Id[RunJobs.Row],
      verdict: ManagerKindDefinition.Verdict
  ): Either[Problems, Manager.Item] =
    val evaluated = Manager.Item.Change.of(item).modify(_.evaluated).setTo(Some(run))
    val change = verdict match
      case ManagerKindDefinition.Verdict.Again(notBefore, state, note) =>
        evaluated
          .modify(_.status)
          .setTo(Manager.Item.Status.Pending)
          .modify(_.notBefore)
          .setTo(notBefore)
          .modify(_.state)
          .setTo(state)
          .modify(_.outcome)
          .setTo(Some(Manager.Item.Outcome.lift.rewrapped(note)))
      case ManagerKindDefinition.Verdict.Finished(outcome, state) =>
        evaluated
          .modify(_.status)
          .setTo(Manager.Item.Status.Done)
          .modify(_.state)
          .setTo(state)
          .modify(_.outcome)
          .setTo(Some(outcome))
      case ManagerKindDefinition.Verdict.Stop(outcome, _, state) =>
        evaluated
          .modify(_.status)
          .setTo(Manager.Item.Status.Stopped)
          .modify(_.state)
          .setTo(state)
          .modify(_.outcome)
          .setTo(Some(outcome))
      case ManagerKindDefinition.Verdict.Redo(note) =>
        settings.retries.after(item.failures) match
          case Manager.Retries.Next.Retry(failures, after) =>
            evaluated
              .modify(_.status)
              .setTo(Manager.Item.Status.Pending)
              .modify(_.failures)
              .setTo(failures)
              .modify(_.notBefore)
              .setTo(Some(Manager.Time.after(now, after)))
              .modify(_.outcome)
              .setTo(Some(Manager.Item.Outcome.lift.rewrapped(note)))
          case Manager.Retries.Next.Stop(failures) =>
            evaluated
              .modify(_.status)
              .setTo(Manager.Item.Status.Stopped)
              .modify(_.failures)
              .setTo(failures)
              .modify(_.outcome)
              .setTo(Some(Manager.Item.Outcome("stopped: it failed too often")))
      case ManagerKindDefinition.Verdict.Wait(approval, note) =>
        evaluated
          .modify(_.status)
          .setTo(Manager.Item.Status.Held)
          .modify(_.hold)
          .setTo(
            Some(
              Manager.Item.Hold(
                until = None,
                untilSource = None,
                reason = Manager.Item.Hold.Reason.lift.rewrapped(note),
                hint = None,
                untilApproval = Some(approval),
                focus = None
              )
            )
          )
    val kind = verdict match
      case ManagerKindDefinition.Verdict.Stop(_, _, _) => Manager.Event.Kind.Stopped
      case ManagerKindDefinition.Verdict.Wait(_, _)    => Manager.Event.Kind.Held
      case ManagerKindDefinition.Verdict.Again(_, _, _) | ManagerKindDefinition.Verdict.Finished(_, _) |
          ManagerKindDefinition.Verdict.Redo(_) =>
        Manager.Event.Kind.Evaluated
    leases.fenced(lease) {
      for
        moved <- managers.transition(item.id, Manager.Item.Status.Active, change, Manager.Item.Status.Move.Proceed)
        _ <- managers.appended(
          Manager.Event.Written(manager.id, Some(item.id), Some(run), kind, Supervisor.noted(moved))
        )
        _ <- if moved.status == Manager.Item.Status.Done then finished(manager, moved) else Right(())
        _ <- verdict match
          case ManagerKindDefinition.Verdict.Stop(_, Some(note), _) =>
            tasks.raised(Supervisor.Task(manager.id, manager.goal, moved.target, note))
          case ManagerKindDefinition.Verdict.Stop(_, None, _) | ManagerKindDefinition.Verdict.Again(_, _, _) |
              ManagerKindDefinition.Verdict.Finished(_, _) | ManagerKindDefinition.Verdict.Redo(_) |
              ManagerKindDefinition.Verdict.Wait(_, _) =>
            Right(())
      yield moved
    }

  private def finished(manager: Manager, item: Manager.Item): Either[Problems, Unit] =
    kinds.find(_.kind == manager.kind).fold(Right(()))(_.afterDone(manager, item, site))

  private def released(lease: Lease, manager: Manager): Either[Problems, Vector[Manager.Item.Id]] =
    managers.items(manager.id, Set(Manager.Item.Status.Held)).flatMap { held =>
      sources.present(held.flatMap(_.hold).flatMap(_.untilSource).toSet).flatMap { present =>
        Supervisor.all(held)(item => leases.fenced(lease)(release(manager, item, present))).map(_.flatten)
      }
    }

  private def release(
      manager: Manager,
      item: Manager.Item,
      present: Set[Manager.Item.Hold.Source]
  ): Either[Problems, Option[Manager.Item.Id]] =
    val decision: Either[Problems, Option[(Manager.Item.Status, Manager.Item.Outcome)]] = item.hold match
      case None       => Right(Some(Manager.Item.Status.Pending -> Manager.Item.Outcome("released")))
      case Some(hold) =>
        hold.untilApproval match
          case Some(approval) =>
            approvals.decided(approval).map {
              case ManagerKindDefinition.Decided.Open     => None
              case ManagerKindDefinition.Decided.Approved =>
                Some(Manager.Item.Status.Done -> Manager.Item.Outcome("its approval was approved"))
              case ManagerKindDefinition.Decided.Rejected =>
                Some(Manager.Item.Status.Stopped -> Manager.Item.Outcome("stopped: its approval was rejected"))
              case ManagerKindDefinition.Decided.Failed =>
                Some(Manager.Item.Status.Stopped -> Manager.Item.Outcome("stopped: its approval failed"))
            }
          case None =>
            Right(
              if hold.until.exists(until => Manager.Item.Hold.Until.passed(until, now)) then
                Some(Manager.Item.Status.Pending -> Manager.Item.Outcome("released: its date passed"))
              else if hold.untilSource.exists(present.contains) then
                Some(Manager.Item.Status.Pending -> Manager.Item.Outcome("released: its source exists"))
              else if hold.until.isEmpty && hold.untilSource.isEmpty then
                Some(Manager.Item.Status.Pending -> Manager.Item.Outcome("released: the focus holds nothing"))
              else None
            )
    decision.flatMap {
      case None                    => Right(None)
      case Some((status, outcome)) =>
        val change = Manager.Item.Change
          .of(item)
          .modify(_.status)
          .setTo(status)
          .modify(_.hold)
          .setTo(None)
          .modify(_.outcome)
          .setTo(Some(outcome))
        for
          moved <- managers.transition(item.id, Manager.Item.Status.Held, change, Manager.Item.Status.Move.Proceed)
          _ <- if moved.status == Manager.Item.Status.Done then finished(manager, moved) else Right(())
        yield Some(item.id)
    }

  private def fired(lease: Lease, manager: Manager, kind: ManagerKindDefinition): Either[Problems, Option[Manager.Id]] =
    manager.cron.orElse(kind.cron) match
      case None       => Right(None)
      case Some(text) =>
        Cron.parse(text).flatMap { cron =>
          Cron.Step.at(manager.state, Some(cron), manager.nextTick, Manager.Time.firing(now)) match
            case Cron.Step.Idle           => Right(None)
            case Cron.Step.Schedule(next) =>
              leases.fenced(lease)(managers.scheduled(manager.id, next)).map(_ => None)
            case Cron.Step.Fire(next) =>
              leases.fenced(lease) {
                for
                  found <- kind.fire(manager, site)
                  _ <- added(found).map(_ => ())
                  _ <- managers.scheduled(manager.id, next)
                  _ <- managers.appended(
                    Manager.Event
                      .Written(manager.id, None, None, Manager.Event.Kind.Fired, Manager.Event.Text("cron fired"))
                  )
                yield Some(manager.id)
              }
        }

  private def dispatch(lease: Lease)(using Creator): Supervisor.Report =
    @tailrec def loop(
        excluded: Set[Manager.Item.Id],
        ran: Vector[Manager.Item.Id]
    ): Either[Problems, Vector[Manager.Item.Id]] =
      val round = scheduler.pass(excluded).flatMap { decision =>
        Supervisor.all(decision.started) { chosen =>
          val item = chosen.candidate.item
          kinds.find(_.kind == chosen.candidate.manager.kind) match
            case Some(kind) => started(lease, chosen.candidate.manager, kind, item).map(item.id -> _)
            case None       => Right(item.id -> None)
        }
      }
      round match
        case Left(problems)  => Left(problems)
        case Right(outcomes) =>
          val starts = outcomes.flatMap(_._2)
          val unstarted = outcomes.collect { case (id, None) => id }
          if unstarted.isEmpty then Right(ran ++ starts) else loop(excluded ++ unstarted, ran ++ starts)
    val outcome = loop(Set.empty, Vector.empty)
    outcome.fold(
      problems => Supervisor.Report.empty.modify(_.failures).setTo(Vector(Supervisor.Failure(None, problems))),
      ids => Supervisor.Report.empty.modify(_.started).setTo(ids)
    )

  private def started(lease: Lease, manager: Manager, kind: ManagerKindDefinition, item: Manager.Item)(using
      Creator
  ): Either[Problems, Option[Manager.Item.Id]] =
    kind.dispatch(manager, item, site).flatMap {
      case ManagerKindDefinition.Dispatch.Start(workflow, state, params, budget) =>
        caps.run.flatMap { perRun =>
          val request = RunService.Request(
            pipeline = RunJobs.Pipeline.lift.rewrapped(workflow),
            target = RunJobs.Target.lift.rewrapped(item.target),
            params = params,
            dry = RunJobs.Dry.No,
            starter = Some(Principal.System(SystemRole.Managers)),
            specification = RunJobs.Specification.empty
              .modify(_.goal)
              .setTo(manager.goal.map(RunJobs.Goal.lift.rewrapped(_)))
              .modify(_.origin)
              .setTo(Some(RunJobs.Origin("manager")))
              .modify(_.manager)
              .setTo(Some(RunJobs.Manager.lift.rewrapped(manager.id)))
              .modify(_.managerItem)
              .setTo(Some(RunJobs.ManagerItem.lift.rewrapped(item.id)))
              .modify(_.budgetUsd)
              .setTo(Some(budget.getOrElse(RunJobs.BudgetUsd.lift.carried(perRun.usd))))
              .modify(_.budgetTokens)
              .setTo(Some(RunJobs.BudgetTokens.lift.carried(perRun.tokens)))
          )
          engine.admit(request) match
            case Left(problems)  => refused(lease, manager, item, problems)
            case Right(admitted) =>
              engine
                .started(lease, admitted) { record =>
                  val change = Manager.Item.Change
                    .of(item)
                    .modify(_.status)
                    .setTo(Manager.Item.Status.Active)
                    .modify(_.run)
                    .setTo(Some(record.row.id))
                    .modify(_.state)
                    .setTo(state)
                    .modify(_.attempts)
                    .using(Manager.Item.Attempts.next)
                  for
                    _ <- managers.transition(
                      item.id,
                      Manager.Item.Status.Pending,
                      change,
                      Manager.Item.Status.Move.Proceed
                    )
                    hints <- managers.live(manager.id, Some(item.id))
                    _ <- managers.consumed(hints.map(_.id), record.row.id).map(_ => ())
                    _ <- managers.appended(
                      Manager.Event.Written(
                        manager.id,
                        Some(item.id),
                        Some(record.row.id),
                        Manager.Event.Kind.Started,
                        Manager.Event.Text.lift.rewrapped(item.target)
                      )
                    )
                  yield ()
                }
                .map(_ => Some(item.id))
        }
      case ManagerKindDefinition.Dispatch.Settle(status, outcome) =>
        val change = Manager.Item.Change.of(item).modify(_.status).setTo(status).modify(_.outcome).setTo(Some(outcome))
        leases
          .fenced(lease)(
            managers.transition(item.id, Manager.Item.Status.Pending, change, Manager.Item.Status.Move.Proceed)
          )
          .map(_ => None)
      case ManagerKindDefinition.Dispatch.PreCheck(_) | ManagerKindDefinition.Dispatch.Wait(_) => Right(None)
    }

  private def refused(
      lease: Lease,
      manager: Manager,
      item: Manager.Item,
      problems: Problems
  ): Either[Problems, Option[Manager.Item.Id]] =
    val outcome = Manager.Item.Outcome("its run was refused at start")
    val change = settings.retries.after(item.failures) match
      case Manager.Retries.Next.Retry(failures, after) =>
        Manager.Item.Change
          .of(item)
          .modify(_.failures)
          .setTo(failures)
          .modify(_.notBefore)
          .setTo(Some(Manager.Time.after(now, after)))
          .modify(_.outcome)
          .setTo(Some(outcome))
      case Manager.Retries.Next.Stop(failures) =>
        Manager.Item.Change
          .of(item)
          .modify(_.status)
          .setTo(Manager.Item.Status.Stopped)
          .modify(_.failures)
          .setTo(failures)
          .modify(_.outcome)
          .setTo(Some(Manager.Item.Outcome("stopped: its run was refused too often")))
    leases
      .fenced(lease) {
        for
          moved <- managers.transition(item.id, Manager.Item.Status.Pending, change, Manager.Item.Status.Move.Proceed)
          _ <- managers.appended(
            Manager.Event.Written(
              manager.id,
              Some(item.id),
              None,
              if moved.status == Manager.Item.Status.Stopped then Manager.Event.Kind.Stopped
              else Manager.Event.Kind.Evaluated,
              Supervisor.noted(moved)
            )
          )
        yield None
      }
      .left
      .map(_.concat(problems))

object Supervisor:
  trait Caps:
    def run: Either[Problems, Budgets.PerRun]

  final private class KindSite(managers: ManagerService, approvals: Approvals, clock: Clock)
      extends ManagerKindDefinition.Site:
    def add(added: Manager.Item.Added): Either[Problems, Manager.Item] = managers.add(added)
    def chain(into: Manager.Id, added: Manager.Item.Added): Either[Problems, Manager.Item] =
      managers.add(added.modify(_.key.manager).setTo(into))
    def event(written: Manager.Event.Written): Either[Problems, Manager.Event] = managers.appended(written)
    def approval(id: Approval.Id): Either[Problems, ManagerKindDefinition.Decided] = approvals.decided(id)
    def items(manager: Manager.Id, statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]] =
      managers.items(manager, statuses)
    def standing(manager: Manager.Id): Either[Problems, Vector[Manager.Hint]] =
      managers.hints(manager, Manager.Hint.Listed.Live)
    def now: Manager.Time = Manager.Time.at(clock)

  def libraryWide: Set[ManagerKindDefinition.Kind] =
    Set(ManagerKindDefinition.Kind("review"), ManagerKindDefinition.Kind("enrich"))

  def ensured(managers: ManagerService, kinds: Vector[ManagerKindDefinition])(using
      Creator
  ): Either[Problems, Vector[Manager]] =
    all(kinds.filter(kind => libraryWide.contains(kind.kind))) { kind =>
      managers.ensure(
        ManagerService.Created(
          Manager.Id.lift.rewrapped(kind.kind),
          kind.kind,
          None,
          Manager.State.Paused,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty,
          None,
          None
        )
      )
    }

  trait Sources:
    def present(sources: Set[Manager.Item.Hold.Source]): Either[Problems, Set[Manager.Item.Hold.Source]]

  object Sources:
    def none: Sources = new Sources:
      def present(sources: Set[Manager.Item.Hold.Source]): Either[Problems, Set[Manager.Item.Hold.Source]] =
        Right(Set.empty)

  def overrides(config: Manager.Config, roles: Vector[AgentRole]): Vector[RunOptions.Model] =
    config.models.toVector.flatten
      .flatMap(entry =>
        for
          role <- AgentRole.named(entry.role).filter(roles.contains)
          chain <- Chain.Spec.chain(Chain.Spec.lift.rewrapped(entry.model)).toOption
        yield RunOptions.Model(role, chain)
      )
      .distinctBy(_.role)

  def modelled(config: Manager.Config, roles: Vector[AgentRole], chosen: RunOptions): RunOptions =
    chosen.modify(_.modelFor).setTo(overrides(config, roles))

  trait Approvals:
    def decided(id: Approval.Id): Either[Problems, ManagerKindDefinition.Decided]

  final case class Task(
      manager: Manager.Id,
      goal: Option[Goal.Slug],
      target: Manager.Item.Target,
      note: ManagerKindDefinition.Note
  ) derives CanEqual

  trait Tasks:
    def raised(task: Task): Either[Problems, Unit]

  final case class Settings(retries: Manager.Retries, keepEvents: Duration) derives CanEqual

  trait Chores:
    def round: Either[Problems, Vector[Housekeeper.Turn]]

  object Chores:
    def none: Chores = new Chores:
      def round: Either[Problems, Vector[Housekeeper.Turn]] = Right(Vector.empty)

  final case class Failure(manager: Option[Manager.Id], problems: Problems)

  final case class Report(
      started: Vector[Manager.Item.Id],
      evaluated: Vector[Manager.Item.Id],
      released: Vector[Manager.Item.Id],
      fired: Vector[Manager.Id],
      added: Vector[Manager.Item.Id],
      converted: Vector[Manager.Id],
      housework: Vector[Housekeeper.Turn],
      failures: Vector[Failure]
  )

  object Report:
    def empty: Report = Report(
      started = Vector.empty,
      evaluated = Vector.empty,
      released = Vector.empty,
      fired = Vector.empty,
      added = Vector.empty,
      converted = Vector.empty,
      housework = Vector.empty,
      failures = Vector.empty
    )

    def of(manager: Option[Manager.Id], found: Either[Problems, Report]): Report =
      found.fold(problems => empty.modify(_.failures).setTo(Vector(Failure(manager, problems))), identity)

    def joined(reports: Vector[Report]): Report = Report(
      started = reports.flatMap(_.started),
      evaluated = reports.flatMap(_.evaluated),
      released = reports.flatMap(_.released),
      fired = reports.flatMap(_.fired),
      added = reports.flatMap(_.added),
      converted = reports.flatMap(_.converted),
      housework = reports.flatMap(_.housework),
      failures = reports.flatMap(_.failures)
    )

  private def settled(state: RunState): Option[ManagerKindDefinition.Settled.Outcome] = state match
    case RunState.Done      => Some(ManagerKindDefinition.Settled.Outcome.Done)
    case RunState.Failed    => Some(ManagerKindDefinition.Settled.Outcome.Failed)
    case RunState.Cancelled => Some(ManagerKindDefinition.Settled.Outcome.Cancelled)
    case RunState.Queued | RunState.Running | RunState.Paused | RunState.Waiting => None

  private def noted(item: Manager.Item): Manager.Event.Text =
    Manager.Event.Text.lift.rewrapped(item.outcome.getOrElse(Manager.Item.Outcome.lift.rewrapped(item.target)))

  private def all[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
      for
        kept <- done
        next <- step(value)
      yield kept :+ next
    )
