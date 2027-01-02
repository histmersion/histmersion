package com.histmersion
package domain.automation.floor

import api.automation.floor.FloorView
import domain.automation.approvals.{ApprovalService, DecisionPolicy}
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.scheduler.{Pass, SchedulerControllers, SchedulerService}
import domain.automation.subjects.OpenWork
import domain.automation.workflows.Flow
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.{Clock, Duration, Instant}

final class FloorControllers(
    topology: Floorplan.Topology,
    scheduler: SchedulerService,
    managers: ManagerService,
    approvals: ApprovalService,
    policy: Live[DecisionPolicy],
    queues: QueueService,
    clock: Clock,
    cards: Floorplan.Count
):
  def floor: Either[Problems, FloorView] =
    val now = Manager.Time.at(clock)
    for
      status <- scheduler.status
      listed <- managers.listed
      open <- managers.unsettled
      outlines <- approvals.pending(ApprovalService.At.now(clock))
      acquire <- queues.scoped(QueueItem.List.Acquire, QueueItem.Scope.Listed(QueueItem.Breadth.Open))
      tasks <- queues.scoped(QueueItem.List.Tasks, QueueItem.Scope.Listed(QueueItem.Breadth.Open))
    yield
      val facts = Floorplan.Facts(
        decision = status.decision,
        managers = listed,
        open = open,
        approvals = outlines.map(_.outline),
        policy = policy.current,
        listed = acquire ++ tasks,
        now = now
      )
      FloorControllers.wired(Floorplan.view(topology, facts, cards), status, now)

object FloorControllers:
  private[floor] def wired(view: Floorplan.View, status: SchedulerService.Status, now: Manager.Time): FloorView =
    val stations = view.stations.map(station => station.node.id -> station).toMap
    FloorView(
      mode = Words.said(if status.decision.mode == SchedulerService.Mode.Live then "live" else "dry"),
      draining = FloorView.Flag.lift.rewrapped(
        Flags.of(status.decision.snapshot.drain == Pass.Drain.Draining)
      ),
      nodes = view.stations.map(station => node(station, status, now)),
      lines = view.pipes.map(pipe => line(pipe, stations.get(pipe.line.to)))
    )

  private def node(station: Floorplan.Station, status: SchedulerService.Status, now: Manager.Time): FloorView.Node =
    val node = station.node
    FloorView.Node(
      id = FloorView.Id.lift.rewrapped(node.id),
      label = label(node.end),
      family = node.family.transformInto[FloorView.Family],
      building = node.building.transformInto[FloorView.Building],
      models = FloorView.Flag.lift.rewrapped(Flags.of(node.models == Floorplan.Models.Uses)),
      decider = station.decider.map {
        case OpenWork.Actor.Owner  => FloorView.Decider.You
        case OpenWork.Actor.Agents => FloorView.Decider.Autopilot
      },
      status = Floorplan.standing(station).transformInto[FloorView.Status],
      reason = station.cause.map(reason),
      queued = FloorView.Count.lift.rewrapped(station.queued),
      running = FloorView.Count.lift.rewrapped(station.running),
      cards = station.cards.map(card =>
        FloorView.Card(
          label = FloorView.Text.lift.rewrapped(card.label),
          reason = reason(card.cause),
          waitedMinutes = card.since.map(since => Numbers.minutes(since, now))
        )
      ),
      sign = sign(station, status),
      opens = opens(node)
    )

  private def line(pipe: Floorplan.Pipe, receiving: Option[Floorplan.Station]): FloorView.Line =
    FloorView.Line(
      from = FloorView.Id.lift.rewrapped(pipe.line.from),
      to = FloorView.Id.lift.rewrapped(pipe.line.to),
      status = pipe.status.transformInto[FloorView.Status],
      reason = Option.when(pipe.status != Floorplan.Status.Working)(pipe.cause.map(reason)).flatten,
      handler = handler(pipe.status, pipe.cause),
      count = FloorView.Count.lift.rewrapped(receiving.fold(pipe.count)(_.queued))
    )

  private def label(end: Flow.End): FloorView.Text = end match
    case Flow.End.Item(item)                   => FloorView.Text.lift.rewrapped(item)
    case Flow.End.Decision(kind)               => Words.said(s"${kind.shown} approval")
    case Flow.End.List(QueueItem.List.Acquire) => FloorView.Text("to acquire")
    case Flow.End.List(QueueItem.List.Tasks)   => FloorView.Text("backlog")
    case Flow.End.List(QueueItem.List.Log)     => FloorView.Text("worklog")
    case Flow.End.Scheduler                    => FloorView.Text("scheduler")

  private def opens(node: Floorplan.Node): FloorView.Opens = node.end match
    case Flow.End.Item(_) if node.family == Floorplan.Family.Agent => FloorView.Opens.Runs
    case Flow.End.Item(_)                                          => FloorView.Opens.Managers
    case Flow.End.Decision(_)                                      => FloorView.Opens.Approvals
    case Flow.End.List(QueueItem.List.Acquire)                     => FloorView.Opens.Acquire
    case Flow.End.List(QueueItem.List.Tasks | QueueItem.List.Log)  => FloorView.Opens.Tasks
    case Flow.End.Scheduler                                        => FloorView.Opens.Scheduler

  private def sign(station: Floorplan.Station, status: SchedulerService.Status): FloorView.Text =
    val queued = station.queued.shown
    val running = station.running.shown
    station.node.end match
      case Flow.End.Scheduler =>
        val mode = if status.decision.mode == SchedulerService.Mode.Live then "last pass" else "dry pass"
        val drain =
          if status.decision.snapshot.drain == Pass.Drain.Draining then " · draining"
          else ""
        Words.said(s"$mode · $running of ${status.settings.maxRuns.shown} places$drain")
      case Flow.End.Decision(_) =>
        val who = if station.decider.contains(OpenWork.Actor.Owner) then "you decide" else "autopilot"
        Words.said(s"$who · $queued waiting")
      case Flow.End.List(_) => Words.said(s"$queued open")
      case Flow.End.Item(_) =>
        if Floorplan.Count.positive(station.running) then Words.said(s"$running running · $queued waiting")
        else if Floorplan.Count.positive(station.queued) then Words.said(s"$queued waiting")
        else FloorView.Text("idle")

  private def reason(cause: Floorplan.Cause): FloorView.Text = cause match
    case Floorplan.Cause.Scheduler(why) =>
      val (_, text) = SchedulerControllers.blocked(why)
      FloorView.Text.lift.rewrapped(text)
    case Floorplan.Cause.Backoff(until) =>
      Words.said(s"not due before ${until.shown} (a cooldown or a failed run's backoff)")
    case Floorplan.Cause.Held(hold)      => Words.said(s"held: ${hold.reason.shown}")
    case Floorplan.Cause.Paused(manager) => Words.said(s"its manager ${manager.shown} is paused")
    case Floorplan.Cause.Unseen          => FloorView.Text("not looked at yet: the next pass decides it")
    case Floorplan.Cause.Decision(OpenWork.Actor.Owner, _)         => FloorView.Text("waits for your decision")
    case Floorplan.Cause.Decision(OpenWork.Actor.Agents, deadline) =>
      Words.said("the autopilot decides" + deadline.fold("")(at => s" by ${at.shown}"))
    case Floorplan.Cause.Listed(QueueItem.List.Acquire) => FloorView.Text("waits for you to acquire a copy")
    case Floorplan.Cause.Listed(QueueItem.List.Tasks | QueueItem.List.Log) => FloorView.Text("waits for you")

  private def handler(status: Floorplan.Status, cause: Option[Floorplan.Cause]): FloorView.Text =
    (status, cause) match
      case (Floorplan.Status.Working, _)                               => FloorView.Text("automatic")
      case (Floorplan.Status.Idle, _)                                  => FloorView.Text("nobody: nothing upstream")
      case (Floorplan.Status.Scheduled | Floorplan.Status.Issue, None) => FloorView.Text("the scheduler")
      case (Floorplan.Status.Scheduled | Floorplan.Status.Issue, Some(found)) =>
        found.severity match
          case Floorplan.Severity.Person    => FloorView.Text("you")
          case Floorplan.Severity.Setting   => FloorView.Text("you: a setting")
          case Floorplan.Severity.Provider  => FloorView.Text("you: a model provider")
          case Floorplan.Severity.Drain     => FloorView.Text("you: the drain")
          case Floorplan.Severity.Capacity  => FloorView.Text("the scheduler")
          case Floorplan.Severity.Scheduled =>
            found match
              case Floorplan.Cause.Decision(OpenWork.Actor.Agents, _) => FloorView.Text("the autopilot")
              case Floorplan.Cause.Scheduler(_) | Floorplan.Cause.Backoff(_) | Floorplan.Cause.Held(_) |
                  Floorplan.Cause.Paused(_) | Floorplan.Cause.Unseen |
                  Floorplan.Cause.Decision(OpenWork.Actor.Owner, _) | Floorplan.Cause.Listed(_) =>
                FloorView.Text("the scheduler")

  private object Words extends Newtype[String, Pure]:
    private[FloorControllers] def said(raw: String): FloorView.Text = FloorView.Text.lift.carried(carry(raw))

  private object Flags extends Newtype[Boolean, Pure]:
    private[FloorControllers] def of(raw: Boolean): Flags.T = carry(raw)

  private object Numbers extends Newtype[Long, Pure]:
    private[FloorControllers] def minutes(since: Floorplan.Since, now: Manager.Time): FloorView.Minutes =
      FloorView.Minutes.lift.carried(
        carry(Duration.between(Instants.of(since), Instants.of(now)).toMinutes.max(0L))
      )

  private object Instants extends Newtype[Instant, Pure]:
    private[FloorControllers] def of[F](time: F)(using source: Newtype.Lift[F, Instant, Pure]): Instant =
      unwrap(lift.rewrapped(time))
