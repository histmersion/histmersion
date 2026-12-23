package com.histmersion
package domain.automation.managers

import domain.automation.agents.RunState
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant

final class PersonHoldLawSuite extends FunSuite:
  import Manager.Item.Waiting.{ForNobody, ForPerson}

  private val at = Manager.Time.stamped(Instant.parse("2026-12-23T10:00:00Z"))

  private val manager = Manager(
    Manager.Id("review"),
    ManagerKindDefinition.Kind("review"),
    None,
    Manager.State.Active,
    Manager.PauseRuns(literal = false),
    Manager.Config.empty,
    status = None,
    cron = None,
    nextTick = None,
    created = at,
    updated = at,
    creator = Creator.unrecorded
  )

  private val item = Manager.Item(
    id = Manager.Item.Id(1L),
    manager = manager.id,
    kind = ManagerKindDefinition.Item("article-review"),
    target = Manager.Item.Target("walls"),
    status = Manager.Item.Status.Pending,
    priority = Manager.Item.Priority(0),
    attempts = Manager.Item.Attempts.none,
    failures = Manager.Item.Failures.none,
    run = None,
    evaluated = None,
    notBefore = None,
    hold = None,
    state = Manager.Item.State.empty,
    outcome = None,
    origin = Manager.Item.Origin.Selection,
    created = at,
    updated = at
  )

  private val hold = Manager.Item.Hold(
    until = None,
    untilSource = None,
    reason = Manager.Item.Hold.Reason("a person asked"),
    hint = None,
    untilApproval = None,
    focus = None
  )

  test("a held item waits for a person unless the focus holds it; an active one only while its run waits"):
    val held = item.modify(_.status).setTo(Manager.Item.Status.Held).modify(_.hold).setTo(Some(hold))
    val focused = held.modify(_.hold).setTo(Some(hold.modify(_.focus).setTo(Some(Manager.Item.Hold.Focus("g")))))
    val active = item.modify(_.status).setTo(Manager.Item.Status.Active)
    assertEquals(Manager.Item.waiting(manager, held, None), ForPerson)
    assertEquals(Manager.Item.waiting(manager, focused, None), ForNobody)
    assertEquals(Manager.Item.waiting(manager, active, Some(RunState.Waiting)), ForPerson)
    assertEquals(Manager.Item.waiting(manager, active, Some(RunState.Running)), ForNobody)
    assertEquals(Manager.Item.waiting(manager, active, None), ForNobody)
    assertEquals(Manager.Item.waiting(manager, item, Some(RunState.Waiting)), ForNobody)

  test("nothing of a stopped manager waits for a person"):
    val stopped = manager.modify(_.state).setTo(Manager.State.Stopped)
    val held = item.modify(_.status).setTo(Manager.Item.Status.Held).modify(_.hold).setTo(Some(hold))
    val active = item.modify(_.status).setTo(Manager.Item.Status.Active)
    for status <- RunState.values do
      assertEquals(Manager.Item.waiting(stopped, held, Some(status)), ForNobody)
      assertEquals(Manager.Item.waiting(stopped, active, Some(status)), ForNobody)
