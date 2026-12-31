package com.histmersion
package server

import domain.automation.subjects.{AgentRun, Approval, Goal, OpenWork, OpenWorkService, Subject}
import domain.kernel.creator.Creator
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

abstract class OpenWorkServiceContract extends FunSuite:
  import OpenWorkServiceContract.*
  protected def withService[A](snapshot: OpenWork.Snapshot)(use: OpenWorkService => A): A

  test("complete research reads preserve decisions, tasks and paused runs in the same total order on both twins"):
    val snapshot = world
    withService(snapshot) { service =>
      val actual = service.read(now).getOrElse(fail("read"))
      assertEquals(
        actual.decisions.map(_.id),
        Vector(OpenWork.ApprovalId(3L), OpenWork.ApprovalId(2L), OpenWork.ApprovalId(1L))
      )
      assertEquals(actual.tasks.map(_.id), Vector(OpenWork.Number(4), OpenWork.Number(8)))
      assertEquals(
        actual.runs.map(_.run),
        Vector(AgentRun.Id("A"), AgentRun.Id("z"), AgentRun.Id("é"), AgentRun.Id("\uE000"), AgentRun.Id("𐀀"))
      )
      assertEquals(actual.decisions, snapshot.decisions.sortBy(_.id).reverse)
      assertEquals(actual.tasks, snapshot.tasks.sortBy(_.id))
      assertEquals(actual.runs.map(_.cause), Vector.fill(5)(None))
    }

  test("an empty research work store returns an empty snapshot"):
    withService(OpenWork.Snapshot.empty)(service => assertEquals(service.read(now), Right(OpenWork.Snapshot.empty)))

object OpenWorkServiceContract:
  private object Moment extends Newtype[Instant, Pure]:
    def at(value: String): T = carry(Instant.parse(value))
  def now: OpenWork.Time = OpenWork.Time.lift.carried(Moment.at("2026-12-13T10:00:00Z"))
  def before: OpenWork.Time = OpenWork.Time.lift.carried(Moment.at("2026-12-12T10:00:00.123456Z"))
  def after: OpenWork.Time = OpenWork.Time.lift.carried(Moment.at("2026-12-14T10:00:00Z"))
  def creator: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  def decision(id: OpenWork.ApprovalId, at: OpenWork.Time, plan: Option[OpenWork.Plan]): OpenWork.Decision =
    OpenWork.Decision(
      id = id,
      run = None,
      kind = if plan.isDefined then Approval.Kind("goal-plan") else Approval.Kind("edge"),
      citekey = if plan.isDefined then None else Some(Subject.lift.carried(Text.of(s"zqa_source_${id.toString}"))),
      status = None,
      current = None,
      edgeKind = None,
      target = None,
      evidence = Some(plan.fold(OpenWork.Text("Synthetic evidence"))(_.rationale)),
      quote = None,
      note = None,
      result = None,
      created = at,
      decided = None,
      subject = Some(Subject("zqa-goal")),
      plan = plan,
      creator = creator,
      checked = None,
      payload = None
    )
  def world: OpenWork.Snapshot =
    val plan = OpenWork.Plan(
      Subject("zqa-goal"),
      OpenWork.Text("Synthetic plan"),
      Vector.empty,
      queries = Vector(OpenWork.Text("synthetic query")),
      Vector(
        OpenWork.Work(
          Subject("10.5555/zqa"),
          Some(OpenWork.Text("Synthetic work")),
          Some(OpenWork.Number(2025)),
          Vector(OpenWork.Text("Synthetic author")),
          None,
          OpenWork.Flag(literal = false),
          OpenWork.Flag(literal = true),
          OpenWork.Text("Synthetic reason")
        )
      ),
      Vector.empty
    )
    OpenWork.Snapshot(
      Vector(
        decision(OpenWork.ApprovalId(1), before, None),
        decision(OpenWork.ApprovalId(2), now, Some(plan)),
        decision(OpenWork.ApprovalId(3), now, None)
      ),
      Vector(
        OpenWork.Task(
          OpenWork.Number(8),
          OpenWork.Text("Agent task"),
          OpenWork.Actor.Agents,
          creator,
          Some(Goal.Slug("zqa-goal"))
        ),
        OpenWork.Task(OpenWork.Number(4), OpenWork.Text("Owner task"), OpenWork.Actor.Owner, creator, None)
      ),
      Vector("𐀀", "z", "é", "A", "\uE000").map(name =>
        OpenWork.Paused(
          AgentRun.Id.lift.carried(OpenWork.Text.lift.carried(Text.of(name))),
          OpenWork.Text("synthetic-pipeline"),
          None,
          None,
          updated = before,
          created = before,
          OpenWork.Actor.Owner
        )
      ) ++
        Vector(
          OpenWork.Paused(
            AgentRun.Id("expired"),
            OpenWork.Text("synthetic-pipeline"),
            None,
            Some(now),
            updated = before,
            created = before,
            OpenWork.Actor.Agents
          )
        )
    )
  private object Text extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)
