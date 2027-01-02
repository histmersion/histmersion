package com.histmersion
package domain.automation.floor

import domain.automation.agents.AgentRole
import domain.automation.approvals.{ApprovalService, DecisionPolicy, DecisionState}
import domain.automation.focus.FocusService
import domain.automation.managers.Manager
import domain.automation.scheduler.{Pass, Ranking, SchedulerService, Snapshot}
import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.automation.workflows.{Flow, ManagerKindDefinition, ObjectiveProgress, ScriptedKind, WorkflowDefinition}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class FloorplanSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-23T12:00:00Z"), ZoneOffset.UTC)
  private val now = Manager.Time.at(clock)
  private val sweep = ManagerKindDefinition.Item("sweep")
  private val plan = ManagerKindDefinition.Item("plan")
  private val backlog = ManagerKindDefinition.Item("backlog")
  private val goalPlan = Approval.Kind("goal-plan")

  private def modelled(name: ManagerKindDefinition.Item): ManagerKindDefinition.ItemKind =
    ManagerKindDefinition.ItemKind(
      name,
      ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id.lift.rewrapped(name)),
      ManagerKindDefinition.JobType(
        ManagerKindDefinition.JobType.Wire.lift.rewrapped(name),
        ManagerKindDefinition.JobType.Label.lift.rewrapped(name),
        ManagerKindDefinition.JobType.Priority(1),
        ManagerKindDefinition.JobType.Weight(1)
      ),
      ManagerKindDefinition.ItemKind.Model.Uses,
      Vector(AgentRole.Reviewer),
      Vector.empty
    )

  private val kind = ScriptedKind(
    ManagerKindDefinition.Kind("scripted"),
    Vector(
      modelled(sweep),
      modelled(plan),
      ScriptedKind.runless(backlog, ManagerKindDefinition.JobType.Wire("backlog"))
    ),
    Vector.empty
  )

  private val flows: Vector[Flow] = Vector(
    Flow(from = Flow.End.Item(sweep), to = Flow.End.Item(backlog)),
    Flow(from = Flow.End.Item(sweep), to = Flow.End.List(QueueItem.List.Acquire)),
    Flow(from = Flow.End.Item(plan), to = Flow.End.Decision(goalPlan)),
    Flow(from = Flow.End.Decision(goalPlan), to = Flow.End.Item(sweep)),
    Flow(from = Flow.End.Item(ManagerKindDefinition.Item("unregistered")), to = Flow.End.Item(plan)),
    Flow(from = Flow.End.Item(plan), to = Flow.End.Item(plan))
  )

  private val topology =
    Floorplan.Topology.of(Vector(kind), flows, Vector(Flow.Sited(Flow.End.Item(sweep), Flow.Building.Radar)))

  private val manager = Manager(
    Manager.Id("one"),
    kind.kind,
    None,
    Manager.State.Active,
    Manager.PauseRuns(literal = false),
    Manager.Config.empty,
    status = None,
    cron = None,
    nextTick = None,
    created = now,
    updated = now,
    creator = Creator.unrecorded
  )

  private def item(id: Manager.Item.Id, of: ManagerKindDefinition.Item, status: Manager.Item.Status): Manager.Item =
    Manager.Item(
      id,
      manager.id,
      of,
      Manager.Item.Target.lift.rewrapped(of),
      status,
      Manager.Item.Priority.none,
      Manager.Item.Attempts(0),
      Manager.Item.Failures(0),
      run = None,
      evaluated = None,
      notBefore = None,
      hold = None,
      state = Manager.Item.State.empty,
      outcome = None,
      origin = Manager.Item.Origin.Selection,
      created = now,
      updated = now
    )

  private val settings = SchedulerService.Settings(
    ranking = Ranking.Settings(
      strategy = Ranking.Strategy.TypeBalanced,
      agingHours = Ranking.Hours(24),
      maxWaitHours = Ranking.Hours(72),
      minShare = Ranking.Permille(0),
      gatheringSlots = Ranking.Slots.none,
      priorities = Map.empty,
      weights = Map.empty
    ),
    maxRuns = Pass.Places(5),
    overcommit = Pass.Percent(200),
    limits = Snapshot.Limits(
      managerRuns = Pass.Places(5),
      minSources = ObjectiveProgress.Count(1),
      shareWindow = Ranking.Slots(100)
    )
  )

  private def decision(items: Vector[Manager.Item], standing: Snapshot.Standing): SchedulerService.Decision =
    val snapshot = Snapshot.of(
      Snapshot.Read(
        managers = Vector(manager),
        items = items,
        runs = Vector.empty,
        kinds = Vector(kind),
        focus = FocusService.State.empty,
        goals = Vector.empty,
        facts = Map.empty,
        drain = Pass.Drain.Working,
        standing = standing
      ),
      settings.limits,
      now
    )
    SchedulerService.decided(snapshot, settings, None, SchedulerService.Mode.Dry)

  private def starved(of: ManagerKindDefinition.Item): Snapshot.Standing =
    Snapshot.Standing.open.modify(_.starved).setTo(Set(Snapshot.Work(manager.id, of)))

  private def outline(id: Approval.Id, kind: Approval.Kind): ApprovalService.Outline =
    ApprovalService.Outline(
      id = id,
      kind = kind,
      subject = Subject("a-goal"),
      run = None,
      seq = None,
      details = ApprovalService.Details.empty,
      state = DecisionState.Open,
      creator = Creator.unrecorded,
      created = ApprovalService.At.now(clock),
      decided = None,
      note = None,
      result = None
    )

  private val owner = DecisionPolicy(automatic = Set.empty, held = Set.empty, authority = Set.empty, autoWait = None)
  private val autopilot =
    DecisionPolicy(automatic = Set(goalPlan), held = Set.empty, authority = Set(goalPlan), autoWait = None)

  private def facts(
      items: Vector[Manager.Item],
      standing: Snapshot.Standing = Snapshot.Standing.open,
      approvals: Vector[ApprovalService.Outline] = Vector.empty,
      policy: DecisionPolicy = owner
  ): Floorplan.Facts =
    Floorplan.Facts(
      decision = decision(items.filter(_.status != Manager.Item.Status.Active), standing),
      managers = Vector(manager),
      open = items,
      approvals = approvals,
      policy = policy,
      listed = Vector.empty,
      now = now
    )

  private def view(facts: Floorplan.Facts): Floorplan.View = Floorplan.view(topology, facts, Floorplan.Count(3))

  private def into(found: Floorplan.View, end: Flow.End): Vector[Floorplan.Pipe] =
    found.pipes.filter(_.line.to == Floorplan.NodeId.of(end))

  private def statusInto(found: Floorplan.View, end: Flow.End): Vector[Floorplan.Status] =
    into(found, end).map(_.status)

  test("the topology holds the scheduler, every registered item kind and every end a flow names, once each"):
    assertEquals(
      topology.nodes.map(_.end),
      Vector(
        Flow.End.Scheduler,
        Flow.End.Item(sweep),
        Flow.End.Item(plan),
        Flow.End.Item(backlog),
        Flow.End.List(QueueItem.List.Acquire),
        Flow.End.Decision(goalPlan)
      )
    )

  test("a flow to or from an unregistered item kind and a flow into itself draw no line"):
    assertEquals(
      topology.lines.map(line => (line.from, line.to)),
      Vector(
        (Floorplan.NodeId.of(Flow.End.Item(sweep)), Floorplan.NodeId.of(Flow.End.Item(backlog))),
        (Floorplan.NodeId.of(Flow.End.Item(sweep)), Floorplan.NodeId.of(Flow.End.List(QueueItem.List.Acquire))),
        (Floorplan.NodeId.of(Flow.End.Item(plan)), Floorplan.NodeId.of(Flow.End.Decision(goalPlan))),
        (Floorplan.NodeId.of(Flow.End.Decision(goalPlan)), Floorplan.NodeId.of(Flow.End.Item(sweep)))
      )
    )

  test("the family and building follow the kind of work, a site overriding the building"):
    val byEnd = topology.nodes.map(node => node.end -> node).toMap
    assertEquals(byEnd(Flow.End.Item(sweep)).family, Floorplan.Family.Agent)
    assertEquals(byEnd(Flow.End.Item(sweep)).building, Flow.Building.Radar)
    assertEquals(byEnd(Flow.End.Item(plan)).building, Flow.Building.Workshop)
    assertEquals(byEnd(Flow.End.Item(backlog)).family, Floorplan.Family.Buffer)
    assertEquals(byEnd(Flow.End.Item(backlog)).building, Flow.Building.Shed)
    assertEquals(byEnd(Flow.End.Decision(goalPlan)).family, Floorplan.Family.Person)
    assertEquals(byEnd(Flow.End.Decision(goalPlan)).building, Flow.Building.Booth)
    assertEquals(byEnd(Flow.End.List(QueueItem.List.Acquire)).building, Flow.Building.Tray)
    assertEquals(byEnd(Flow.End.Scheduler).building, Flow.Building.Tower)

  test("a line is idle when nothing waits or runs at its receiving end"):
    assertEquals(statusInto(view(facts(Vector.empty)), Flow.End.Item(backlog)), Vector(Floorplan.Status.Idle))

  test("a line is working while its receiving end runs an item, whatever else waits there"):
    val found = view(
      facts(
        Vector(
          item(Manager.Item.Id(1L), sweep, Manager.Item.Status.Active),
          item(Manager.Item.Id(2L), sweep, Manager.Item.Status.Pending)
        )
      )
    )
    assertEquals(statusInto(found, Flow.End.Item(sweep)), Vector(Floorplan.Status.Working))

  test("a model role below its plan floor stops the line with the scheduler's own reason"):
    val found =
      view(facts(Vector(item(Manager.Item.Id(1L), plan, Manager.Item.Status.Pending)), standing = starved(plan)))
    assertEquals(into(found, Flow.End.Item(plan)), Vector.empty)
    val station = found.stations.find(_.node.end == Flow.End.Item(plan)).get
    assertEquals(station.cause, Some(Floorplan.Cause.Scheduler(Pass.Why.Starved)))
    assertEquals(Floorplan.standing(station), Floorplan.Status.Issue)

  test("an item waiting for a free place is scheduled, not an issue"):
    val found = view(facts(Vector(item(Manager.Item.Id(1L), sweep, Manager.Item.Status.Pending))))
    val pass = found.stations.find(_.node.end == Flow.End.Item(sweep)).get
    assert(pass.cause.forall(_.severity.status == Floorplan.Status.Scheduled), pass.cause)

  test("a retry waiting for its backoff is scheduled"):
    val later = item(Manager.Item.Id(1L), plan, Manager.Item.Status.Pending)
      .modify(_.notBefore)
      .setTo(Some(Manager.Time.after(now, Duration.ofHours(1))))
    val station = view(facts(Vector(later))).stations.find(_.node.end == Flow.End.Item(plan)).get
    assertEquals(station.cause, Some(Floorplan.Cause.Backoff(Manager.Time.after(now, Duration.ofHours(1)))))
    assertEquals(Floorplan.standing(station), Floorplan.Status.Scheduled)

  test("an approval that waits for you stops its line; one the autopilot decides is scheduled"):
    val waiting = Vector(outline(Approval.Id(1L), goalPlan))
    val yours = view(facts(Vector.empty, approvals = waiting, policy = owner))
    assertEquals(statusInto(yours, Flow.End.Decision(goalPlan)), Vector(Floorplan.Status.Issue))
    val automatic = view(facts(Vector.empty, approvals = waiting, policy = autopilot))
    assertEquals(statusInto(automatic, Flow.End.Decision(goalPlan)), Vector(Floorplan.Status.Scheduled))
    assertEquals(
      automatic.stations.find(_.node.end == Flow.End.Decision(goalPlan)).flatMap(_.decider),
      Some(OpenWork.Actor.Agents)
    )

  test("a station shows at most the asked number of cards and counts every waiting item"):
    val items = Vector(
      Manager.Item.Id(1L),
      Manager.Item.Id(2L),
      Manager.Item.Id(3L),
      Manager.Item.Id(4L),
      Manager.Item.Id(5L)
    ).map(id => item(id, plan, Manager.Item.Status.Held))
    val station = view(facts(items)).stations.find(_.node.end == Flow.End.Item(plan)).get
    assertEquals(station.cards.size, 3)
    assertEquals(station.queued, Floorplan.Count(5))

  test("the dominant cause is the most severe, independent of the order the causes come in"):
    val causes = Vector(
      Floorplan.Cause.Unseen,
      Floorplan.Cause.Scheduler(Pass.Why.NoPlaceFree),
      Floorplan.Cause.Decision(OpenWork.Actor.Owner, None),
      Floorplan.Cause.Scheduler(Pass.Why.Budget)
    )
    val expected = Some(Floorplan.Cause.Decision(OpenWork.Actor.Owner, None))
    causes.permutations.foreach(order => assertEquals(Floorplan.Cause.dominant(order), expected))
    assertEquals(Floorplan.Cause.dominant(Vector.empty), None)

  test("adding a more severe cause never lowers a line's severity"):
    val mild = Vector(Floorplan.Cause.Unseen, Floorplan.Cause.Scheduler(Pass.Why.NoPlaceFree))
    val before = Floorplan.Cause.dominant(mild).map(_.severity.ordinal).get
    Vector(
      Floorplan.Cause.Scheduler(Pass.Why.Starved),
      Floorplan.Cause.Scheduler(Pass.Why.Draining),
      Floorplan.Cause.Paused(manager.id),
      Floorplan.Cause.Unseen
    ).foreach { added =>
      val after = Floorplan.Cause.dominant(mild :+ added).map(_.severity.ordinal).get
      assert(after <= before, (before, after))
    }

  test("every scheduler reason maps to one severity, and only capacity is scheduled"):
    val whys = Vector(
      Pass.Why.Budget,
      Pass.Why.Starved,
      Pass.Why.Draining,
      Pass.Why.WaitsFor,
      Pass.Why.ArticlesInProgress,
      Pass.Why.UnfinishedGoals,
      Pass.Why.PoolFull(Pass.Pool("planner")),
      Pass.Why.ManagerFull(manager.id),
      Pass.Why.NoPlaceFree,
      Pass.Why.Busy
    )
    assertEquals(
      whys.map(why => Floorplan.Cause.severityOf(why).status),
      Vector(
        Floorplan.Status.Issue,
        Floorplan.Status.Issue,
        Floorplan.Status.Issue,
        Floorplan.Status.Issue,
        Floorplan.Status.Scheduled,
        Floorplan.Status.Issue,
        Floorplan.Status.Scheduled,
        Floorplan.Status.Scheduled,
        Floorplan.Status.Scheduled,
        Floorplan.Status.Scheduled
      )
    )
