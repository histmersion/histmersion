package com.histmersion
package domain.automation.goals

import domain.automation.focus.GoalFocus
import domain.automation.subjects.{Goal, Subject}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.identity.{Origin, Record}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

import scala.util.Random

final class GoalBoardLawSuite extends FunSuite:
  import GoalBoardLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  private def cards(lanes: Vector[GoalBoard.Lane]): Vector[GoalBoard.Card] = lanes.flatMap(_.cards)

  private def shape(lanes: Vector[GoalBoard.Lane]): Vector[(Option[String], Vector[(String, Int, Option[String])])] =
    lanes.map(lane =>
      lane.root.map(Raw.slug) -> lane.cards.map(card =>
        (Raw.slug(card.goal.goal.slug), Raw.depth(card.depth), card.parent.map(Raw.slug))
      )
    )

  test("law: every goal sits in exactly one lane, once"):
    holds(Prop.forAll(worlds) { world =>
      val shown = cards(GoalBoard.lanes(world.state, world.facts, Raw.since)).map(card => Raw.slug(card.goal.goal.slug))
      shown.sorted == world.state.goals.map(goal => Raw.slug(goal.goal.slug)).sorted
    })

  test("law: the board does not depend on the order the goals arrive in"):
    holds(Prop.forAll(worlds, Gen.long) { (world, seed) =>
      val shuffled = GoalService.State(Random(seed).shuffle(world.state.goals), Vector.empty)
      shape(GoalBoard.lanes(world.state, world.facts, Raw.since)) ==
        shape(GoalBoard.lanes(shuffled, world.facts, Raw.since))
    })

  test("law: a card's depth is its distance from its lane's root, and its parent is the card above it one level up"):
    holds(Prop.forAll(worlds) { world =>
      GoalBoard.lanes(world.state, world.facts, Raw.since).forall { lane =>
        lane.cards.indices.forall { at =>
          val card = lane.cards(at)
          val depth = Raw.depth(card.depth)
          if lane.root.isEmpty then depth == 0 && card.parent.isEmpty
          else if depth == 0 then lane.root.contains(card.goal.goal.slug) && at == 0
          else
            lane.cards
              .take(at)
              .findLast(above => Raw.depth(above.depth) == depth - 1)
              .exists(above => card.parent.contains(above.goal.goal.slug))
        }
      }
    })

  test("law: a leaf's rollup is its own progress; a parent's is its own plus its children's"):
    holds(Prop.forAll(worlds) { world =>
      GoalBoard.lanes(world.state, world.facts, Raw.since).forall { lane =>
        lane.cards.forall { card =>
          val children = lane.cards.filter(_.parent.contains(card.goal.goal.slug))
          val own = card.facts.progress
          if children.isEmpty then card.rollup == own
          else
            Raw.count(card.rollup.total) == Raw.count(own.total) + children.map(c => Raw.count(c.rollup.total)).sum &&
            Raw.count(card.rollup.done) == Raw.count(own.done) + children.map(c => Raw.count(c.rollup.done)).sum
        }
      }
    })

  test("law: siblings are ordered pinned first, then by priority, then active, then by slug"):
    holds(Prop.forAll(worlds) { world =>
      val order = GoalBoard.ordering(world.facts)
      GoalBoard.lanes(world.state, world.facts, Raw.since).forall { lane =>
        val siblings = lane.cards.groupBy(_.parent).values
        siblings.forall(group =>
          group.map(card => Raw.slug(card.goal.goal.slug)) ==
            group.map(_.goal).sorted(using order).map(goal => Raw.slug(goal.goal.slug))
        )
      }
    })

  test("law: runs working now and new articles add up over a goal's sub-goals"):
    holds(Prop.forAll(worlds) { world =>
      GoalBoard.lanes(world.state, world.facts, Raw.since).forall { lane =>
        lane.cards.forall { card =>
          val children = lane.cards.filter(_.parent.contains(card.goal.goal.slug))
          Raw.count(card.working) ==
            Raw.count(card.facts.working) + children.map(child => Raw.count(child.working)).sum &&
            Raw.count(card.recentWithin) >= card.recent.size &&
            children.forall(child => Raw.count(card.recentWithin) >= Raw.count(child.recentWithin))
        }
      }
    })

  test("law: a parent's spread counts its descendants by status"):
    holds(Prop.forAll(worlds) { world =>
      GoalBoard.lanes(world.state, world.facts, Raw.since).forall { lane =>
        lane.cards.forall { card =>
          val children = lane.cards.filter(_.parent.contains(card.goal.goal.slug))
          card.spread.map(spread => Raw.count(spread.count)).sum ==
            children.size + children.map(child => child.spread.map(spread => Raw.count(spread.count)).sum).sum
        }
      }
    })

  test("a goal without sub-goals goes to the shared lane, after the lanes of goals with sub-goals"):
    val parent = stored(1, "walls", None, Goal.Status.Seeding, Vector.empty)
    val child = stored(2, "gates", Some(1), Goal.Status.Planned, Vector.empty)
    val alone = stored(3, "amber", None, Goal.Status.Done, Vector.empty)
    val lanes = GoalBoard.lanes(GoalService.State(Vector(alone, child, parent), Vector.empty), Map.empty, Raw.since)
    assertEquals(
      lanes.map(lane => (lane.root.map(Raw.slug), lane.cards.map(card => Raw.slug(card.goal.goal.slug)))),
      Vector(Some("walls") -> Vector("walls", "gates"), None -> Vector("amber"))
    )

  test("a cycle stored by mistake still shows every goal once and ends"):
    val one = stored(1, "one", Some(2), Goal.Status.Planned, Vector.empty)
    val two = stored(2, "two", Some(1), Goal.Status.Planned, Vector.empty)
    val shown = cards(GoalBoard.lanes(GoalService.State(Vector(one, two), Vector.empty), Map.empty, Raw.since))
    assertEquals(shown.map(card => Raw.slug(card.goal.goal.slug)).sorted, Vector("one", "two"))

  test("new articles are the article links made since the window began, newest first, each once"):
    val links = Vector(
      link(Goal.Link.Kind.Article, "old", Raw.day(1)),
      link(Goal.Link.Kind.Article, "fresh", Raw.day(9)),
      link(Goal.Link.Kind.Article, "fresher", Raw.day(10)),
      link(Goal.Link.Kind.Source, "paper", Raw.day(10))
    )
    val goal = stored(1, "walls", None, Goal.Status.Seeding, links)
    assertEquals(
      GoalBoard.recent(goal, Raw.since).map(found => Raw.subject(found.article)),
      Vector("fresher", "fresh")
    )

  test("progress is the articles reviewed of the articles linked, never below zero"):
    assertEquals(
      GoalBoard.Count.left(all = GoalBoard.Count(2), open = GoalBoard.Count(5)),
      GoalBoard.Count(0)
    )
    assertEquals(
      GoalBoard.Progress.summed(
        Vector(
          GoalBoard.Progress(done = GoalBoard.Count(1), total = GoalBoard.Count(3)),
          GoalBoard.Progress(done = GoalBoard.Count(2), total = GoalBoard.Count(2))
        )
      ),
      GoalBoard.Progress(done = GoalBoard.Count(3), total = GoalBoard.Count(5))
    )

  test("the window of new articles starts its days before now"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T00:00:00Z"), ZoneOffset.UTC)
    assertEquals(GoalBoard.At.since(clock, GoalBoard.Days(7)), Raw.since)

object GoalBoardLawSuite:
  final case class World(state: GoalService.State, facts: Map[Goal.Slug, GoalBoard.Facts])

  def uid(n: Long): Id[Record] = Id.of[Record](UUID(0L, n))

  def link(kind: Goal.Link.Kind, ref: String, at: Bundle.Time): StoredGoal.Link =
    StoredGoal.Link(kind, Raw.ref(ref), None, at)

  def stored(
      n: Long,
      slug: String,
      parent: Option[Long],
      status: Goal.Status,
      links: Vector[StoredGoal.Link]
  ): StoredGoal = StoredGoal(
    Goal(Raw.goal(slug), Goal.Title("A goal"), status),
    Carried.Mark(uid(n), Id.of[Origin](UUID(1L, 1L)), Raw.day(0), Creator.unrecorded),
    Raw.day(0),
    None,
    Vector.empty,
    Vector.empty,
    None,
    parent.map(uid),
    None,
    None,
    None,
    links,
    Vector.empty
  )

  private def goal(index: Int, below: Int): Gen[StoredGoal] =
    for
      parent <- if below == 0 then Gen.const(None) else Gen.option(Gen.choose(0, below - 1))
      status <- Gen.oneOf(Goal.Status.values.toVector)
      articles <- Gen.choose(0, 3)
      days <- Gen.listOfN(articles, Gen.choose(0, 12))
      refs <- Gen.listOfN(articles, Gen.oneOf("a", "b", "c", "d"))
    yield stored(
      index.toLong,
      s"g$index",
      parent.map(_.toLong),
      status,
      refs.zip(days).map((ref, day) => link(Goal.Link.Kind.Article, ref, Raw.day(day))).toVector
    )

  private def facts: Gen[GoalBoard.Facts] =
    for
      total <- Gen.choose(0, 4)
      open <- Gen.choose(0, 4)
      working <- Gen.choose(0, 2)
      pin <- Gen.frequency(1 -> GoalFocus.Pin.Pinned, 4 -> GoalFocus.Pin.Unpinned)
      active <- Gen.oneOf(GoalFocus.Active.Active, GoalFocus.Active.Inactive)
      priority <- Gen.choose(0, 2)
    yield GoalBoard.Facts(
      progress = GoalBoard.Progress(
        done = GoalBoard.Count.left(all = Raw.counted(total), open = Raw.counted(open)),
        total = Raw.counted(total)
      ),
      sources = GoalBoard.Count.none,
      focus = GoalBoard.Focus(pin = pin, active = active, priority = Raw.priority(priority)),
      working = Raw.counted(working)
    )

  def worlds: Gen[World] =
    for
      size <- Gen.choose(0, 10)
      goals <- Gen.sequence[Vector[StoredGoal], StoredGoal](
        (0 until size).map(index => goal(index = index, below = index))
      )
      found <- Gen.listOfN(size, facts)
    yield World(
      GoalService.State(goals, Vector.empty),
      goals.map(_.goal.slug).zip(found).toMap
    )

  object Raw extends Newtype[Int, Pure]:
    def counted(value: Int): GoalBoard.Count = GoalBoard.Count.lift.carried(carry(value))
    def count(count: GoalBoard.Count): Int = unwrap(lift.carried(count))
    def depth(depth: GoalBoard.Depth): Int = unwrap(lift.carried(depth))
    def priority(value: Int): GoalBoard.Priority = GoalBoard.Priority.lift.carried(carry(value))
    def goal(slug: String): Goal.Slug = Goal.Slug.lift.carried(Texts.of(slug))
    def slug(goal: Goal.Slug): String = Texts.raw(goal)
    def ref(text: String): Subject = Subject.lift.carried(Texts.of(text))
    def subject(ref: Subject): String = Texts.raw(ref)
    def day(day: Int): Bundle.Time =
      Bundle.Time.lift.carried(Instants.of(Instant.parse("2026-12-10T00:00:00Z").plusSeconds(day * 86_400L)))
    def since: GoalBoard.At =
      GoalBoard.At.lift.carried(Instants.of(Instant.parse("2026-12-13T00:00:00Z")))

  object Texts extends Newtype[String, Pure]:
    def of(raw: String): Texts.T = carry(raw)
    def raw[T, C](value: T)(using source: Newtype.Lift[T, String, C]): String = unwrap(lift.carried(value))

  object Instants extends Newtype[Instant, Pure]:
    def of(raw: Instant): Instants.T = carry(raw)
