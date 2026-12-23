package com.histmersion
package domain.automation.scheduler

import domain.automation.agents.AgentRole
import domain.automation.focus.FocusService
import domain.automation.managers.Manager
import domain.automation.models.{ModelRef, Price}
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress, ScriptedKind, WorkflowDefinition}
import domain.kernel.creator.Creator

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class SnapshotStandingLawSuite extends FunSuite:
  private val now = Manager.Time.at(Clock.fixed(Instant.parse("2026-12-23T12:00:00Z"), ZoneOffset.UTC))
  private val modelled = ManagerKindDefinition.Item("modelled")
  private val plain = ManagerKindDefinition.Item("plain")
  private val kind = ScriptedKind(
    ManagerKindDefinition.Kind("scripted"),
    Vector(
      ManagerKindDefinition.ItemKind(
        modelled,
        ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("scripted")),
        ManagerKindDefinition.JobType(
          ManagerKindDefinition.JobType.Wire("modelled"),
          ManagerKindDefinition.JobType.Label("modelled"),
          ManagerKindDefinition.JobType.Priority(1),
          ManagerKindDefinition.JobType.Weight(1)
        ),
        ManagerKindDefinition.ItemKind.Model.Uses,
        Vector(AgentRole.Reviewer),
        Vector.empty
      ),
      ManagerKindDefinition.ItemKind(
        plain,
        ManagerKindDefinition.Work.Pipeline(WorkflowDefinition.Id("plain")),
        ManagerKindDefinition.JobType(
          ManagerKindDefinition.JobType.Wire("plain"),
          ManagerKindDefinition.JobType.Label("plain"),
          ManagerKindDefinition.JobType.Priority(1),
          ManagerKindDefinition.JobType.Weight(1)
        ),
        ManagerKindDefinition.ItemKind.Model.NoModel,
        Vector.empty,
        Vector.empty
      ),
      ScriptedKind.runless(ManagerKindDefinition.Item("backlog"), ManagerKindDefinition.JobType.Wire("plain"))
    ),
    Vector.empty
  )

  private def manager(config: Manager.Config): Manager = Manager(
    Manager.Id("one"),
    kind.kind,
    None,
    Manager.State.Active,
    Manager.PauseRuns(literal = false),
    config,
    status = None,
    cron = None,
    nextTick = None,
    created = now,
    updated = now,
    creator = Creator.unrecorded
  )

  private def item(id: Manager.Item.Id, of: ManagerKindDefinition.Item): Manager.Item = Manager.Item(
    id,
    Manager.Id("one"),
    of,
    Manager.Item.Target.lift.rewrapped(of),
    Manager.Item.Status.Pending,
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

  private def blocks(
      config: Manager.Config,
      standing: Snapshot.Standing
  ): Map[ManagerKindDefinition.Item, Option[Pass.Why]] =
    Snapshot
      .of(
        Snapshot.Read(
          managers = Vector(manager(config)),
          items = Vector(
            item(Manager.Item.Id(1L), modelled),
            item(Manager.Item.Id(2L), plain),
            item(Manager.Item.Id(3L), ManagerKindDefinition.Item("backlog"))
          ),
          runs = Vector.empty,
          kinds = Vector(kind),
          focus = FocusService.State.empty,
          goals = Vector.empty,
          facts = Map.empty,
          drain = Pass.Drain.Working,
          standing = standing
        ),
        Snapshot.Limits(Pass.Places(5), ObjectiveProgress.Count(1), Ranking.Slots(10)),
        now
      )
      .candidates
      .map(candidate => candidate.item.kind -> candidate.blocked)
      .toMap

  test("an open standing blocks nothing and a runless item is never a candidate"):
    assertEquals(blocks(Manager.Config.empty, Snapshot.Standing.open), Map(modelled -> None, plain -> None))

  test("a reached budget, a manager's daily cap and a starved role hold model work only"):
    val reached = Snapshot.Standing.open.modify(_.budget).setTo(Snapshot.Budget.Reached)
    assertEquals(blocks(Manager.Config.empty, reached), Map(modelled -> Some(Pass.Why.Budget), plain -> None))
    val spent = Snapshot.Standing.open
      .modify(_.spentToday)
      .setTo(Map(Manager.Id("one") -> Price.Usd.total(Vector.empty)))
      .modify(_.dailyCap)
      .setTo(Some(Manager.Config.Usd(0.0)))
    assertEquals(blocks(Manager.Config.empty, spent)(modelled), None)
    val capped = Manager.Config.empty.modify(_.dailyUsd).setTo(Some(Manager.Config.Usd(0.0)))
    assertEquals(blocks(capped, Snapshot.Standing.open)(modelled), None)
    val starved = Snapshot.Standing.open.modify(_.starved).setTo(Set(Snapshot.Work(Manager.Id("one"), modelled)))
    assertEquals(blocks(Manager.Config.empty, starved), Map(modelled -> Some(Pass.Why.Starved), plain -> None))

  test("a manager over its own daily cap waits; the default cap applies when it has none"):
    val heavy = Snapshot.Standing.open
      .modify(_.spentToday)
      .setTo(Map(Manager.Id("one") -> Manager.Config.Usd.price(Manager.Config.Usd(2.5))))
    val own = Manager.Config.empty.modify(_.dailyUsd).setTo(Some(Manager.Config.Usd(2.0)))
    assertEquals(blocks(own, heavy)(modelled), Some(Pass.Why.Budget))
    assertEquals(
      blocks(Manager.Config.empty, heavy.modify(_.dailyCap).setTo(Some(Manager.Config.Usd(3.0))))(modelled),
      None
    )
    assertEquals(
      blocks(Manager.Config.empty, heavy.modify(_.dailyCap).setTo(Some(Manager.Config.Usd(2.5))))(modelled),
      Some(Pass.Why.Budget)
    )

  test("a pool the standing assigns replaces the job type's pool, and its cap reaches the pass"):
    val pooled = Snapshot.Standing.open
      .modify(_.pools)
      .setTo(Map(Snapshot.Work(Manager.Id("one"), modelled) -> Pass.Pool("claude-plan")))
      .modify(_.poolCaps)
      .setTo(Map(Pass.Pool("claude-plan") -> Pass.Places(1)))
    val snapshot = Snapshot.of(
      Snapshot.Read(
        managers = Vector(manager(Manager.Config.empty)),
        items = Vector(item(Manager.Item.Id(1L), modelled)),
        runs = Vector.empty,
        kinds = Vector(kind),
        focus = FocusService.State.empty,
        goals = Vector.empty,
        facts = Map.empty,
        drain = Pass.Drain.Working,
        standing = pooled
      ),
      Snapshot.Limits(Pass.Places(5), ObjectiveProgress.Count(1), Ranking.Slots(10)),
      now
    )
    assertEquals(snapshot.candidates.map(_.candidate.pool), Vector(Pass.Pool("claude-plan")))
    assertEquals(snapshot.poolCaps, Map(Pass.Pool("claude-plan") -> Pass.Places(1)))

  private def work: Snapshot.Work = Snapshot.Work(Manager.Id("one"), modelled)
  private def reviewer: ModelStanding.Asked = ModelStanding.Asked(AgentRole.Reviewer, None)

  private def model(reading: ModelStanding.Reading): ModelStanding =
    ModelStanding(Map(reviewer -> reading), Map(Pass.Pool("claude-plan") -> Pass.Places(1)))

  private def applied(model: ModelStanding, items: Vector[Manager.Item]): Snapshot.Standing =
    ModelStanding.applied(Snapshot.Standing.open, Vector(manager(Manager.Config.empty)), items, Vector(kind), model)

  test("the model standing asks each role of a model-using kind once, with the manager's override for it"):
    assertEquals(ModelStanding.wanted(Vector(manager(Manager.Config.empty)), Vector(kind)), Set(reviewer))
    val paused = manager(Manager.Config.empty).modify(_.state).setTo(Manager.State.Paused)
    assertEquals(ModelStanding.wanted(Vector(paused), Vector(kind)), Set.empty)
    val overridden = Manager.Config.empty
      .modify(_.models)
      .setTo(Some(Vector(Manager.Config.Override(AgentRole.Reviewer.name, ModelRef.Wire("local:review")))))
    assertEquals(
      ModelStanding.wanted(Vector(manager(overridden)), Vector(kind)).map(_.chain.nonEmpty),
      Set(true)
    )

  test("law: no reading changes nothing but the pool caps; a starved role starves the work and assigns no pool"):
    assertEquals(applied(ModelStanding.none, Vector.empty), Snapshot.Standing.open)
    val starved = applied(model(ModelStanding.Reading.Starved), Vector.empty)
    assertEquals(starved.starved, Set(work))
    assertEquals(starved.pools, Map.empty)
    assertEquals(blocks(Manager.Config.empty, starved), Map(modelled -> Some(Pass.Why.Starved), plain -> None))
    val metered = applied(model(ModelStanding.Reading.Usable(None)), Vector.empty)
    assertEquals((metered.starved, metered.pools), (Set.empty, Map.empty))

  test("a plan-billed chain assigns its pool, and the work's active items fill it"):
    val active = item(Manager.Item.Id(1L), modelled).modify(_.status).setTo(Manager.Item.Status.Active)
    val pooled = applied(model(ModelStanding.Reading.Usable(Some(Pass.Pool("claude-plan")))), Vector(active))
    assertEquals(pooled.pools, Map(work -> Pass.Pool("claude-plan")))
    assertEquals(pooled.poolCaps, Map(Pass.Pool("claude-plan") -> Pass.Places(1)))
    assertEquals(pooled.poolBusy, Map(Pass.Pool("claude-plan") -> Pass.Places(1)))
    val idle = applied(model(ModelStanding.Reading.Usable(Some(Pass.Pool("claude-plan")))), Vector.empty)
    assertEquals(idle.poolBusy, Map.empty)
