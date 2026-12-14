package com.histmersion
package domain.automation.goals

import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import util.data.exchange.{Bundle, Carried}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class AutomationDecisionSuite extends FunSuite:
  private val at = Bundle.Time.now(Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC))
  private val later = Bundle.Time.now(Clock.fixed(Instant.parse("2026-01-02T03:04:06Z"), ZoneOffset.UTC))
  private val mark = Carried.Mark(Id.of[Record](UUID(0L, 1L)), Id.of[Origin](UUID(1L, 1L)), at, Creator.unrecorded)
  private def goal: StoredGoal = StoredGoal(
    Goal(Goal.Slug("local"), Goal.Title("Local"), Goal.Status.Planned),
    mark,
    at,
    Some(StoredGoal.Notes("Our notes")),
    Vector(StoredGoal.Tag("storm-gods")),
    Vector(StoredGoal.Region("Hatti")),
    None,
    None,
    None,
    None,
    None,
    Vector.empty,
    Vector.empty
  )
  private def plan(text: OpenWork.Text): OpenWork.Plan =
    OpenWork.Plan(Subject("local"), text, Vector.empty, Vector.empty, Vector.empty, Vector.empty)
  private def queue: QueueItem = QueueItem(
    QueueItem.Id(1),
    mark,
    QueueItem.List.Tasks,
    QueueItem.Text("check the storm god"),
    None,
    QueueItem.Status.Open,
    None,
    at,
    None,
    Some(QueueItem.Actor.Person),
    None,
    createdJob = None,
    closedJob = None
  )

  test("goal folds retain local identity, advance status, join notes and union keyed children") {
    val local = goal
      .modify(_.plan)
      .setTo(Some(plan(OpenWork.Text("local"))))
      .modify(_.links)
      .setTo(Vector(StoredGoal.Link(Goal.Link.Kind.Query, Subject("q"), None, at)))
      .modify(_.schedules)
      .setTo(
        Vector(
          StoredGoal.Schedule(
            StoredGoal.ScheduleKind("acquisition"),
            StoredGoal.Cron("0 * * * *"),
            StoredGoal.Enabled(literal = true),
            None
          )
        )
      )
    val incoming = goal
      .modify(_.goal.status)
      .setTo(Goal.Status.Compiled)
      .modify(_.notes)
      .setTo(Some(StoredGoal.Notes("Other notes")))
      .modify(_.tags)
      .setTo(Vector(StoredGoal.Tag("Storm gods"), StoredGoal.Tag("temple")))
      .modify(_.regions)
      .setTo(Vector(StoredGoal.Region("Ḫatti"), StoredGoal.Region("Syria")))
      .modify(_.plan)
      .setTo(Some(plan(OpenWork.Text("incoming"))))
      .modify(_.links)
      .setTo(Vector(StoredGoal.Link(Goal.Link.Kind.Query, Subject("q"), Some(StoredGoal.Notes("other")), later)))
      .modify(_.schedules)
      .setTo(
        Vector(
          StoredGoal.Schedule(
            StoredGoal.ScheduleKind("acquisition"),
            StoredGoal.Cron("5 * * * *"),
            StoredGoal.Enabled(literal = false),
            None
          )
        )
      )
    assertEquals(StoredGoal.planOutcome(local = local, incoming = incoming), StoredGoal.PlanOutcome.Different)
    val folded =
      StoredGoal.folded(local = local, incoming = incoming, Origin.Label("work"), StoredGoal.PlanChoice.Local)
    assertEquals(folded.mark, local.mark)
    assertEquals(folded.goal.slug, local.goal.slug)
    assertEquals(folded.goal.status, Goal.Status.Compiled)
    assertEquals(folded.notes, Some(StoredGoal.Notes("Our notes\n\n### From work\n\nOther notes")))
    assertEquals(folded.tags, Vector(StoredGoal.Tag("storm-gods"), StoredGoal.Tag("temple")))
    assertEquals(folded.regions, Vector(StoredGoal.Region("Hatti"), StoredGoal.Region("Syria")))
    assertEquals(folded.links, local.links)
    assertEquals(folded.schedules, local.schedules)
    assertEquals(folded.plan, local.plan)
    assertEquals(
      StoredGoal.folded(local = local, incoming = incoming, Origin.Label("work"), StoredGoal.PlanChoice.Incoming).plan,
      incoming.plan
    )
    val approved = incoming.modify(_.planApprovedAt).setTo(Some(later))
    val earlier = local.modify(_.planApprovedAt).setTo(Some(at))
    assertEquals(StoredGoal.planOutcome(local = earlier, incoming = approved), StoredGoal.PlanOutcome.Incoming)
    assertEquals(StoredGoal.planOutcome(local = approved, incoming = earlier), StoredGoal.PlanOutcome.Local)
    assertEquals(StoredGoal.planOutcome(local = goal, incoming = goal), StoredGoal.PlanOutcome.Local)
    assertEquals(StoredGoal.planOutcome(local = goal, incoming = approved), StoredGoal.PlanOutcome.Incoming)
    assertEquals(
      StoredGoal.Notes
        .joined(left = Some(StoredGoal.Notes("one two")), right = Some(StoredGoal.Notes("two")), Origin.Label("work")),
      Some(StoredGoal.Notes("one two"))
    )
  }

  test("queue folds retain actor and provenance and finish if either side is done") {
    val incoming = queue
      .modify(_.text)
      .setTo(QueueItem.Text("  Chéck  the storm god "))
      .modify(_.status)
      .setTo(QueueItem.Status.Done)
      .modify(_.doneAt)
      .setTo(Some(later))
      .modify(_.topic)
      .setTo(Some(QueueItem.Topic("other")))
      .modify(_.reason)
      .setTo(Some(QueueItem.Reason("done")))
    assertEquals(QueueItem.matching(incoming, Vector(queue)), Some(queue))
    assertEquals(QueueItem.matching(incoming.modify(_.list).setTo(QueueItem.List.Log), Vector(queue)), None)
    val folded = QueueItem.folded(local = queue, incoming = incoming)
    assertEquals(folded.mark, queue.mark)
    assertEquals(folded.actor, queue.actor)
    assertEquals(folded.status, QueueItem.Status.Done)
    assertEquals(folded.doneAt, Some(later))
    assertEquals(QueueItem.folded(local = folded, incoming = queue).doneAt, Some(later))
    assertEquals(folded.topic, incoming.topic)
    assertEquals(folded.reason, incoming.reason)
    assertEquals(QueueItem.Id.fromReference(QueueItem.Text("12")), Some(QueueItem.Id(12)))
    assertEquals(QueueItem.Id.fromReference(QueueItem.Text("bad")), None)
  }
