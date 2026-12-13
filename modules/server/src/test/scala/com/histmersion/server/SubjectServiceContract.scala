package com.histmersion
package server

import domain.automation.subjects.{AgentRun, Approval, Autopilot, Goal, Item, Subject, SubjectService, SubjectState}
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

abstract class SubjectServiceContract extends FunSuite:
  import SubjectServiceContract.*

  protected def withService[A](state: SubjectState)(use: SubjectService => A): A

  test("the recheck allowance reads the persistent switch, drain, pending legal backlog and UTC ingest count"):
    val state = SubjectState.empty
      .modify(_.autopilot)
      .setTo(Autopilot.Switch(Autopilot.Enabled(literal = true), Autopilot.Draining(literal = true)))
      .modify(_.items)
      .setTo(
        Vector(enriching.modify(_.kind).setTo(Item.Kind("oa-ingest")).modify(_.status).setTo(Item.Status.Pending), tied)
      )
      .modify(_.ingested)
      .setTo(
        Vector(
          Autopilot.Time.lift.carried(at("2026-12-13T00:00:00Z")),
          Autopilot.Time.lift.carried(at("2026-12-12T23:59:59Z"))
        )
      )
    withService(state) { service =>
      assertEquals(
        service.allowance(Autopilot.Time.lift.carried(at("2026-12-13T10:00:00Z"))),
        Right(Autopilot.Facts(state.autopilot, backlog = Autopilot.Count(1), ingested = Autopilot.Count(1)))
      )
    }

  test("a goal and its candidate-search links read back in total Unicode order under linguistic collations"):
    val goal = Goal(Goal.Slug("zqa-goal"), Goal.Title("Synthetic goal"), Goal.Status.Planned)
    val refs = Vector("z", "é", "a", "A", "-", "\uE000", "𐀀").map(Text.of)
    val links = refs.map(ref => Goal.Link(goal.slug, Goal.Link.Kind.Query, Subject.lift.carried(ref)))
    val state = SubjectState.empty.modify(_.goals).setTo(Vector(goal)).modify(_.links).setTo(links)
    withService(state) { service =>
      assertEquals(service.goal(goal.slug), Right(Some(goal)))
      assertEquals(service.goal(Goal.Slug("zqa-absent")), Right(None))
      val expected = Vector("-", "A", "a", "z", "é", "\uE000", "𐀀")
        .map(Text.of)
        .map(ref => Goal.Link(goal.slug, Goal.Link.Kind.Query, Subject.lift.carried(ref)))
      assertEquals(service.links(goal.slug), Right(expected))
      assertEquals(service.links(Goal.Slug("zqa-absent")), Right(Vector.empty))
    }

  test("the one item of a manager's kind for each target, whole; other managers and kinds stay apart"):
    withService(world) { service =>
      assertEquals(
        service.items(review, articleReview, Set(walls, harbour, kings, Subject("zr_absent"))),
        Right(Map(walls -> newer, harbour -> tied, kings -> other))
      )
      assertEquals(service.items(review, articleReview, Set.empty), Right(Map.empty))
      assertEquals(service.items(Item.Manager("enrich"), articleReview, Set(walls)), Right(Map(walls -> enriching)))
    }

  test("a run's round is the highest snapshot step it took; other steps and other runs do not count"):
    withService(world) { service =>
      assertEquals(
        service.rounds(Set(first, second, AgentRun.Id("zz-run-none"))),
        Right(Map(first -> AgentRun.Round(12)))
      )
      assertEquals(service.rounds(Set.empty), Right(Map.empty))
    }

  test("a run's start is when it was created; an unknown run has none"):
    withService(world) { service =>
      assertEquals(
        service.starts(Set(first, second, AgentRun.Id("zz-run-none"))),
        Right(Map(first -> at("2026-10-01T10:00:00.123456Z"), second -> at("2026-10-02T10:00:00Z")))
      )
    }

  test("the goals linked to a subject by kind, in code point order of their slugs"):
    withService(world) { service =>
      assertEquals(
        service.goals(Goal.Link.Kind.Article, Set(walls, harbour)),
        Right(Map(walls -> goals.sortBy(_.slug)(using Goal.Slug.listed)))
      )
      assertEquals(service.goals(Goal.Link.Kind.Source, Set(walls)), Right(Map.empty))
      assertEquals(
        service.goals(Goal.Link.Kind.Source, Set(harbour)),
        Right(Map(harbour -> goals.filter(_.slug == Goal.Slug("Zeta"))))
      )
    }

  test("the approvals waiting for a person about a subject, of the asked kinds, by id"):
    withService(world) { service =>
      assertEquals(
        service.waiting(Set(filter, publish), Set(walls, harbour)),
        Right(Map(walls -> Vector(publishing, filtering), harbour -> Vector(harbouring)))
      )
      assertEquals(service.waiting(Set(publish), Set(walls)), Right(Map(walls -> Vector(publishing))))
      assertEquals(service.waiting(Set.empty, Set(walls)), Right(Map.empty))
    }

object SubjectServiceContract:
  private[server] object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  def at(text: String): AgentRun.Start = AgentRun.Start.lift.carried(Moment.at(text))
  def when(text: String): Item.Time = Item.Time.lift.carried(Moment.at(text))

  def review: Item.Manager = Item.Manager("review")
  def articleReview: Item.Kind = Item.Kind("article-review")
  def walls: Subject = Subject("zr_walls")
  def harbour: Subject = Subject("zr_harbour")
  def kings: Subject = Subject("zr_kings")
  def first: AgentRun.Id = AgentRun.Id("zz-run-a")
  def second: AgentRun.Id = AgentRun.Id("zz-run-b")
  def filter: Approval.Kind = Approval.Kind("article-filter")
  def publish: Approval.Kind = Approval.Kind("article-publish")

  private def item(id: Item.Id, target: Subject, status: Item.Status, updated: Item.Time): Item =
    Item(
      id = id,
      manager = review,
      kind = articleReview,
      target = target,
      status = status,
      outcome = None,
      attempts = Item.Attempts(1),
      run = Some(first),
      updated = updated
    )

  def newer: Item =
    item(Item.Id(2L), walls, Item.Status.Active, when("2026-12-02T10:00:00.000001Z"))
      .modify(_.outcome)
      .setTo(Some(Item.Outcome("stopped: x")))
  def tied: Item = item(Item.Id(4L), harbour, Item.Status.Held, when("2026-12-03T10:00:00Z"))
  def other: Item = item(Item.Id(5L), kings, Item.Status.Stopped, when("2026-12-01T10:00:00Z"))
  def enriching: Item =
    Item(
      id = Item.Id(6L),
      manager = Item.Manager("enrich"),
      kind = articleReview,
      target = walls,
      status = Item.Status.Failed,
      outcome = Some(Item.Outcome("failed: no model")),
      attempts = Item.Attempts(0),
      run = None,
      updated = when("2026-12-05T10:00:00Z")
    )
  def otherKind: Item =
    Item(
      id = Item.Id(7L),
      manager = review,
      kind = Item.Kind("article-seed"),
      target = walls,
      status = Item.Status.Pending,
      outcome = None,
      attempts = Item.Attempts(0),
      run = None,
      updated = when("2026-12-09T10:00:00Z")
    )

  def goals: Vector[Goal] = Vector(
    Goal(Goal.Slug("alpha"), Goal.Title("Alpha"), Goal.Status.Planned),
    Goal(Goal.Slug("Ålpha"), Goal.Title("Accented"), Goal.Status.Seeding),
    Goal(Goal.Slug("Zeta"), Goal.Title("Upper"), Goal.Status.Compiled),
    Goal(Goal.Slug("a-b"), Goal.Title("Dashed"), Goal.Status.Reviewed),
    Goal(Goal.Slug("ab"), Goal.Title("Plain"), Goal.Status.Done)
  )

  def publishing: Approval = Approval(Approval.Id(3L), publish, walls, Approval.State.open)
  def filtering: Approval = Approval(Approval.Id(9L), filter, walls, Approval.State.open)
  def harbouring: Approval = Approval(Approval.Id(4L), filter, harbour, Approval.State.open)

  def world: SubjectState = SubjectState(
    items = Vector(newer, tied, other, enriching, otherKind),
    steps = Vector(
      AgentRun.Step(first, AgentRun.Step.Name("ledger")),
      AgentRun.Step(first, AgentRun.Step.Name("snapshot-1")),
      AgentRun.Step(first, AgentRun.Step.Name("snapshot-12")),
      AgentRun.Step(first, AgentRun.Step.Name("snapshot-2-retry")),
      AgentRun.Step(first, AgentRun.Step.Name("snapshot-x3")),
      AgentRun.Step(first, AgentRun.Step.Name("snapshots-40")),
      AgentRun.Step(AgentRun.Id("zz-run-c"), AgentRun.Step.Name("snapshot-50"))
    ),
    runs = Vector(AgentRun(first, at("2026-10-01T10:00:00.123456Z")), AgentRun(second, at("2026-10-02T10:00:00Z"))),
    goals = goals,
    links = goals.map(goal => Goal.Link(goal.slug, Goal.Link.Kind.Article, walls)) ++ Vector(
      Goal.Link(Goal.Slug("Zeta"), Goal.Link.Kind.Source, harbour),
      Goal.Link(Goal.Slug("zz-gone"), Goal.Link.Kind.Article, harbour)
    ),
    autopilot = Autopilot.Switch.off,
    ingested = Vector.empty,
    approvals = Vector(
      filtering,
      publishing,
      harbouring,
      Approval(Approval.Id(5L), filter, walls, Approval.State("approved")),
      Approval(Approval.Id(6L), Approval.Kind("source-status"), walls, Approval.State.open)
    )
  )
