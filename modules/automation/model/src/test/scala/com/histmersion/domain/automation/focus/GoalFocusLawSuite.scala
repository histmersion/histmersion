package com.histmersion
package domain.automation.focus

import domain.automation.subjects.Goal
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Instant

import scala.util.Random

final class GoalFocusLawSuite extends FunSuite:
  import GoalFocusLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  private def active(plan: GoalFocus.Plan): Set[Goal.Slug] = plan.active.map(_.goal).toSet

  test("law: the plan does not depend on the order the facts arrive in"):
    holds(Prop.forAll(worlds, Gen.long) { (world, seed) =>
      GoalFocus.plan(world.facts, world.max, Raw.count(3)) ==
        GoalFocus.plan(Random(seed).shuffle(world.facts), world.max, Raw.count(3))
    })

  test("law: pins are always active, the rest never exceed the cap, and every goal is active or queued once"):
    holds(Prop.forAll(worlds) { world =>
      val plan = GoalFocus.plan(world.facts, world.max, Raw.count(3))
      val pins = world.facts.filter(_.pin == GoalFocus.Pin.Pinned).map(_.goal).toSet
      val unpinned = plan.active.count(placed => !pins.contains(placed.goal))
      pins.subsetOf(active(plan)) &&
      world.max.forall(cap => unpinned <= (Raw.number(cap) - pins.size).max(0)) &&
      (plan.active ++ plan.queued).map(_.goal).sortBy(Raw.slug) == world.facts.map(_.goal).sortBy(Raw.slug)
    })

  test("law: finish first: no queued goal is at a nearer stage than a goal chosen over it"):
    holds(Prop.forAll(worlds) { world =>
      val plan =
        GoalFocus.plan(world.facts.map(_.modify(_.active).setTo(GoalFocus.Active.Inactive)), world.max, Raw.count(3))
      plan.active.forall(placed =>
        placed.why match
          case GoalFocus.Why.Chosen(stage) => plan.queued.forall(_.stage.ordinal >= stage.ordinal)
          case GoalFocus.Why.Pinned | GoalFocus.Why.Kept(_) | GoalFocus.Why.Displaced(_, _) |
              GoalFocus.Why.Full(_, _) =>
            true
      )
    })

  test("law: no flapping: planning again from the plan's own active set keeps it"):
    holds(Prop.forAll(worlds) { world =>
      val first = GoalFocus.plan(world.facts, world.max, Raw.count(3))
      val marked = world.facts.map(found =>
        found
          .modify(_.active)
          .setTo(
            if active(first).contains(found.goal) then GoalFocus.Active.Active else GoalFocus.Active.Inactive
          )
      )
      active(GoalFocus.plan(marked, world.max, Raw.count(3))) == active(first)
    })

  test("law: with equal stages a pin beats a priority, and a priority beats an older goal"):
    val pinned = fact("b", created = 2, priority = 0).modify(_.pin).setTo(GoalFocus.Pin.Pinned)
    val urgent = fact("c", created = 3, priority = 5)
    val old = fact("a", created = 1, priority = 0)
    val plan = GoalFocus.plan(Vector(old, urgent, pinned), Some(Raw.count(2)), Raw.count(3))
    assertEquals(plan.active.map(_.goal), Vector(Raw.goal("b"), Raw.goal("c")))
    assertEquals(plan.queued.map(_.goal), Vector(Raw.goal("a")))

  test("the stage: articles to review, then to compile, then ready (planned articles count), then gathering"):
    val base = fact("a", created = 1, priority = 0)
    assertEquals(GoalFocus.stage(base, Raw.count(3)), GoalFocus.Stage.Gathering)
    assertEquals(GoalFocus.stage(base.modify(_.planned).setTo(Raw.count(1)), Raw.count(3)), GoalFocus.Stage.Ready)
    assertEquals(GoalFocus.stage(base.modify(_.sources).setTo(Raw.count(3)), Raw.count(3)), GoalFocus.Stage.Ready)
    assertEquals(
      GoalFocus.stage(base.modify(_.compileOpen).setTo(Raw.count(1)), Raw.count(3)),
      GoalFocus.Stage.Compiling
    )
    assertEquals(
      GoalFocus.stage(base.modify(_.unreviewed).setTo(Raw.count(1)), Raw.count(3)),
      GoalFocus.Stage.Reviewing
    )

  test("a goal with articles to review takes the slot of one still gathering"):
    val gathering = fact("a", created = 1, priority = 9).modify(_.active).setTo(GoalFocus.Active.Active)
    val reviewing = fact("b", created = 2, priority = 0).modify(_.unreviewed).setTo(Raw.count(2))
    val plan = GoalFocus.plan(Vector(gathering, reviewing), Some(Raw.count(1)), Raw.count(3))
    assertEquals(
      plan.active.map(placed => (placed.goal, placed.why)),
      Vector(Raw.goal("b") -> GoalFocus.Why.Displaced(GoalFocus.Stage.Reviewing, Raw.goal("a")))
    )

object GoalFocusLawSuite:
  final case class World(facts: Vector[GoalFocus.Facts], max: Option[GoalFocus.Count])

  def fact(slug: String, created: Int, priority: Int): GoalFocus.Facts =
    GoalFocus.Facts(
      goal = Raw.goal(slug),
      parent = None,
      created = Raw.at(created),
      sources = GoalFocus.Count.none,
      articles = GoalFocus.Count.none,
      planned = GoalFocus.Count.none,
      unreviewed = GoalFocus.Count.none,
      compileOpen = GoalFocus.Count.none,
      pin = GoalFocus.Pin.Unpinned,
      priority = Raw.level(priority),
      active = GoalFocus.Active.Inactive
    )

  private def facts(index: Int, parents: Vector[String]): Gen[GoalFocus.Facts] =
    for
      parent <- if parents.isEmpty then Gen.const(None) else Gen.option(Gen.oneOf(parents))
      sources <- Gen.choose(0, 5)
      articles <- Gen.choose(0, 2)
      planned <- Gen.choose(0, 1)
      unreviewed <- Gen.choose(0, 2)
      compile <- Gen.choose(0, 1)
      pinned <- Gen.frequency(1 -> GoalFocus.Pin.Pinned, 6 -> GoalFocus.Pin.Unpinned)
      priority <- Gen.choose(0, 3)
      active <- Gen.oneOf(GoalFocus.Active.Active, GoalFocus.Active.Inactive)
      created <- Gen.choose(0, 20)
    yield GoalFocus.Facts(
      goal = Raw.goal(s"g$index"),
      parent = parent.map(Raw.goal),
      created = Raw.at(created),
      sources = Raw.count(sources),
      articles = Raw.count(articles),
      planned = Raw.count(planned),
      unreviewed = Raw.count(unreviewed),
      compileOpen = Raw.count(compile),
      pin = pinned,
      priority = Raw.level(priority),
      active = active
    )

  def worlds: Gen[World] =
    for
      size <- Gen.choose(0, 9)
      found <- Gen.sequence[Vector[GoalFocus.Facts], GoalFocus.Facts](
        (0 until size).map(index => facts(index, (0 until index).map(at => s"g$at").toVector))
      )
      max <- Gen.option(Gen.choose(0, 4))
    yield World(found, max.map(Raw.count))

  object Raw extends Newtype[Int, Pure]:
    def count(value: Int): GoalFocus.Count = GoalFocus.Count.lift.carried(carry(value))
    def number(count: GoalFocus.Count): Int = unwrap(lift.carried(count))
    def level(value: Int): GoalFocus.Level = GoalFocus.Level.lift.carried(carry(value))
    def goal(slug: String): Goal.Slug = Goal.Slug.lift.carried(Texts.of(slug))
    def slug(goal: Goal.Slug): String = Texts.raw(goal)
    def at(day: Int): GoalFocus.At =
      GoalFocus.At.lift.carried(Instants.of(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(day * 86_400L)))

  object Texts extends Newtype[String, Pure]:
    def of(raw: String): Texts.T = carry(raw)
    def raw(goal: Goal.Slug): String = unwrap(lift.carried(goal))

  object Instants extends Newtype[Instant, Pure]:
    def of(raw: Instant): Instants.T = carry(raw)
