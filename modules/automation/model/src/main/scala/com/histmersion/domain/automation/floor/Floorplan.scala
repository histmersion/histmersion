package com.histmersion
package domain.automation.floor

import domain.automation.approvals.{ApprovalService, DecisionPolicy, DecisionState}
import domain.automation.managers.Manager
import domain.automation.scheduler.{Pass, SchedulerService}
import domain.automation.subjects.OpenWork
import domain.automation.workflows.{Flow, ManagerKindDefinition}
import domain.automation.worklists.QueueItem
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant

object Floorplan:
  type NodeId = NodeId.T
  object NodeId extends Newtype[String, Pure]:
    def of(end: Flow.End): NodeId = end match
      case Flow.End.Item(item)     => carry(s"item:${unwrap(lift.carried(item))}")
      case Flow.End.Decision(kind) => carry(s"decision:${unwrap(lift.carried(kind))}")
      case Flow.End.List(list)     => carry(s"list:${unwrap(lift.carried(list.wire))}")
      case Flow.End.Scheduler      => carry("scheduler")

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Since = Since.T
  object Since extends Newtype[Instant, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(values: Iterable[?]): Count = carry(values.size)
    def plus(one: Count, other: Count): Count = carry(unwrap(one) + unwrap(other))
    private[floor] def positive(count: Count): Boolean = unwrap(count) > 0
    def first[A](values: Vector[A], shown: Count): Vector[A] = values.take(unwrap(shown).max(0))

  enum Family derives CanEqual:
    case Agent, Machine, Buffer, Person, Control

  enum Models derives CanEqual:
    case Uses, NoModel

  enum Status derives CanEqual:
    case Working, Scheduled, Issue, Idle

  enum Severity derives CanEqual:
    case Person, Setting, Provider, Drain, Capacity, Scheduled

    def status: Status = this match
      case Person | Setting | Provider | Drain => Status.Issue
      case Capacity | Scheduled                => Status.Scheduled

  enum Cause derives CanEqual:
    case Scheduler(why: Pass.Why)
    case Backoff(until: Manager.Time)
    case Held(hold: Manager.Item.Hold)
    case Paused(manager: Manager.Id)
    case Unseen
    case Decision(actor: OpenWork.Actor, deadline: Option[ApprovalService.At])
    case Listed(list: QueueItem.List)

    def severity: Severity = this match
      case Scheduler(why)      => Cause.severityOf(why)
      case Backoff(_) | Unseen => Severity.Scheduled
      case Held(hold)          =>
        if hold.untilApproval.isDefined || hold.untilSource.isDefined then Severity.Person else Severity.Scheduled
      case Paused(_)                          => Severity.Setting
      case Decision(OpenWork.Actor.Owner, _)  => Severity.Person
      case Decision(OpenWork.Actor.Agents, _) => Severity.Scheduled
      case Listed(_)                          => Severity.Person

  object Cause:
    def severityOf(why: Pass.Why): Severity = why match
      case Pass.Why.Budget | Pass.Why.UnfinishedGoals => Severity.Setting
      case Pass.Why.Starved                           => Severity.Provider
      case Pass.Why.Draining                          => Severity.Drain
      case Pass.Why.WaitsFor                          => Severity.Person
      case Pass.Why.ArticlesInProgress | Pass.Why.PoolFull(_) | Pass.Why.ManagerFull(_) | Pass.Why.NoPlaceFree |
          Pass.Why.Busy =>
        Severity.Capacity

    def dominant(causes: Vector[Cause]): Option[Cause] =
      Severity.values.iterator
        .map(severity => causes.filter(_.severity == severity))
        .find(_.nonEmpty)
        .map(found => found.distinct.maxBy(cause => found.count(_ == cause)))

  final case class Node(id: NodeId, end: Flow.End, family: Family, building: Flow.Building, models: Models)
      derives CanEqual

  final case class Line(from: NodeId, to: NodeId) derives CanEqual

  final case class Topology(nodes: Vector[Node], lines: Vector[Line]) derives CanEqual

  object Topology:
    def of(kinds: Vector[ManagerKindDefinition], flows: Vector[Flow], sites: Vector[Flow.Sited]): Topology =
      val items = kinds.flatMap(_.items).distinctBy(_.name)
      val byItem = items.map(kind => kind.name -> kind).toMap
      val ends = (Flow.End.Scheduler +: items.map(kind => Flow.End.Item(kind.name))) ++
        flows.flatMap(flow => Vector(flow.from, flow.to))
      val known = ends.distinct.filter {
        case Flow.End.Item(item)                                          => byItem.contains(item)
        case Flow.End.Decision(_) | Flow.End.List(_) | Flow.End.Scheduler => true
      }
      val sited = sites.map(site => site.end -> site.building).toMap
      val nodes = known.map(end => node(end, byItem, sited))
      val present = nodes.map(_.id).toSet
      val lines = flows.distinct
        .map(flow => Line(from = NodeId.of(flow.from), to = NodeId.of(flow.to)))
        .filter(line => present.contains(line.from) && present.contains(line.to) && line.from != line.to)
      Topology(nodes, lines)

    private def node(
        end: Flow.End,
        items: Map[ManagerKindDefinition.Item, ManagerKindDefinition.ItemKind],
        sited: Map[Flow.End, Flow.Building]
    ): Node =
      val (family, fallback, models) = end match
        case Flow.End.Item(item) =>
          items.get(item) match
            case Some(kind) if kind.work == ManagerKindDefinition.Work.Runless =>
              (Family.Buffer, Flow.Building.Shed, Models.NoModel)
            case Some(kind) if kind.model == ManagerKindDefinition.ItemKind.Model.Uses =>
              (Family.Agent, Flow.Building.Workshop, Models.Uses)
            case Some(_) | None => (Family.Machine, Flow.Building.Workshop, Models.NoModel)
        case Flow.End.Decision(_) => (Family.Person, Flow.Building.Booth, Models.NoModel)
        case Flow.End.List(_)     => (Family.Person, Flow.Building.Tray, Models.NoModel)
        case Flow.End.Scheduler   => (Family.Control, Flow.Building.Tower, Models.NoModel)
      Node(NodeId.of(end), end, family, sited.getOrElse(end, fallback), models)

  final case class Card(label: Label, cause: Cause, since: Option[Since]) derives CanEqual

  final case class Station(
      node: Node,
      queued: Count,
      running: Count,
      cards: Vector[Card],
      decider: Option[OpenWork.Actor],
      cause: Option[Cause]
  ) derives CanEqual

  final case class Pipe(line: Line, status: Status, cause: Option[Cause], count: Count) derives CanEqual

  final case class View(stations: Vector[Station], pipes: Vector[Pipe]) derives CanEqual

  final case class Facts(
      decision: SchedulerService.Decision,
      managers: Vector[Manager],
      open: Vector[Manager.Item],
      approvals: Vector[ApprovalService.Outline],
      policy: DecisionPolicy,
      listed: Vector[QueueItem],
      now: Manager.Time
  )

  def view(topology: Topology, facts: Facts, shown: Count): View =
    val stations = topology.nodes.map(node => station(node, facts, shown))
    val byId = stations.map(found => found.node.id -> found).toMap
    View(stations, topology.lines.map(line => pipe(line, byId.get(line.to))))

  def pipe(line: Line, receiving: Option[Station]): Pipe = receiving match
    case Some(found) => Pipe(line = line, status = standing(found), cause = found.cause, count = found.queued)
    case None        => Pipe(line = line, status = Status.Idle, cause = None, count = Count(0))

  def standing(station: Station): Status =
    if Count.positive(station.running) then Status.Working else station.cause.fold(Status.Idle)(_.severity.status)

  def station(node: Node, facts: Facts, shown: Count): Station = node.end match
    case Flow.End.Item(item)     => itemStation(node, item, facts, shown)
    case Flow.End.Decision(kind) =>
      val open = facts.approvals.filter(outline => outline.kind == kind && outline.state == DecisionState.Open)
      val actor = facts.policy.actor(kind)
      val cards = open
        .sortBy(outline => (Instants.of(outline.created), outline.id))
        .map(outline =>
          Card(
            Label.lift.rewrapped(outline.subject),
            Cause.Decision(actor, facts.policy.deadline(outline)),
            Some(Since.lift.rewrapped(outline.created))
          )
        )
      Station(
        node = node,
        queued = Count.of(open),
        running = Count(0),
        cards = Count.first(cards, shown),
        decider = Some(actor),
        cause = Cause.dominant(cards.map(_.cause))
      )
    case Flow.End.List(list) =>
      val open = facts.listed.filter(entry => entry.list == list && entry.status == QueueItem.Status.Open)
      val cards = open
        .sortBy(entry => (Instants.of(entry.createdAt), entry.id))
        .map(entry =>
          Card(Label.lift.rewrapped(entry.text), Cause.Listed(list), Some(Since.lift.rewrapped(entry.createdAt)))
        )
      Station(
        node = node,
        queued = Count.of(open),
        running = Count(0),
        cards = Count.first(cards, shown),
        decider = Some(OpenWork.Actor.Owner),
        cause = Cause.dominant(cards.map(_.cause))
      )
    case Flow.End.Scheduler =>
      val draining = facts.decision.snapshot.drain == Pass.Drain.Draining
      Station(
        node = node,
        queued = Count(0),
        running = Count.lift.rewrapped(facts.decision.snapshot.occupied),
        cards = Vector.empty,
        decider = None,
        cause = Option.when(draining)(Cause.Scheduler(Pass.Why.Draining))
      )

  private def itemStation(node: Node, item: ManagerKindDefinition.Item, facts: Facts, shown: Count): Station =
    val waiting = facts.decision.waiting.filter(_.candidate.item.kind == item).sortBy(_.position)
    val started = facts.decision.started.filter(_.candidate.item.kind == item).map(_.candidate.item.id).toSet
    val decided = waiting.map(_.candidate.item.id).toSet ++ started
    val own = facts.open.filter(_.kind == item)
    val running = own.filter(entry => entry.status == Manager.Item.Status.Active || started.contains(entry.id))
    val paused = facts.managers.filter(_.state != Manager.State.Active).map(_.id).toSet
    val scheduled = waiting.map(entry =>
      Card(
        Label.lift.rewrapped(entry.candidate.item.target),
        Cause.Scheduler(entry.why),
        Some(Since.lift.rewrapped(entry.candidate.item.created))
      )
    )
    val rest = own
      .filter(entry =>
        !decided.contains(entry.id) &&
          (entry.status == Manager.Item.Status.Pending || entry.status == Manager.Item.Status.Held)
      )
      .sortBy(entry => (Instants.of(entry.created), entry.id))
      .map(entry =>
        Card(
          Label.lift.rewrapped(entry.target),
          held(entry, paused, facts.now),
          Some(Since.lift.rewrapped(entry.created))
        )
      )
    val cards = scheduled ++ rest
    Station(
      node = node,
      queued = Count.of(cards),
      running = Count.of(running),
      cards = Count.first(cards, shown),
      decider = None,
      cause = Cause.dominant(cards.map(_.cause))
    )

  private def held(entry: Manager.Item, paused: Set[Manager.Id], now: Manager.Time): Cause =
    entry.hold match
      case Some(hold) => Cause.Held(hold)
      case None       =>
        entry.notBefore.filterNot(at => Manager.Time.due(time = at, now = now)) match
          case Some(until)                            => Cause.Backoff(until)
          case None if paused.contains(entry.manager) => Cause.Paused(entry.manager)
          case None                                   => Cause.Unseen

  private object Instants extends Newtype[Instant, Pure]:
    private[Floorplan] def of[F](time: F)(using source: Newtype.Lift[F, Instant, Pure]): Instant =
      unwrap(lift.rewrapped(time))
