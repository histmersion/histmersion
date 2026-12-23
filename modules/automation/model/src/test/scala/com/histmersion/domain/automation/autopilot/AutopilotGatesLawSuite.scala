package com.histmersion
package domain.automation.autopilot

import domain.automation.subjects.Goal
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Duration, Instant}
import java.time.temporal.ChronoUnit

final class AutopilotGatesLawSuite extends FunSuite:
  import AutopilotGatesLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  test("law: the digest is due once a UTC day, after the hour, never with a negative hour"):
    holds(Prop.forAll(Gen.choose(-2, 30), Gen.choose(0L, 3L * 86400L), Gen.option(Gen.choose(0L, 3L * 86400L))) {
      (hour, nowSeconds, lastSeconds) =>
        val now = Instant.EPOCH.plusSeconds(nowSeconds)
        val last = lastSeconds.map(Instant.EPOCH.plusSeconds)
        val due = AutopilotPolicy.digestDue(last.map(Clocks.at), Clocks.hour(hour), Clocks.at(now))
        val day = now.truncatedTo(ChronoUnit.DAYS)
        val pastHour = hour >= 0 && !now.isBefore(day.plus(Duration.ofHours(hour.min(23).toLong)))
        val writtenToday = last.exists(written => !written.isBefore(day))
        (due == AutopilotPolicy.Due.Now) == (pastHour && !writtenToday)
    })

  test("law: once written at a moment it is due, the digest is not due again the same day"):
    holds(Prop.forAll(Gen.choose(0, 23), Gen.choose(0L, 3L * 86400L), Gen.choose(0L, 86399L)) {
      (hour, nowSeconds, laterSeconds) =>
        val now = Clocks.at(Instant.EPOCH.plusSeconds(nowSeconds))
        val later = Instant.EPOCH.plusSeconds(nowSeconds).plusSeconds(laterSeconds)
        val sameDay = later
          .truncatedTo(ChronoUnit.DAYS)
          .compareTo(Instant.EPOCH.plusSeconds(nowSeconds).truncatedTo(ChronoUnit.DAYS)) == 0
        AutopilotPolicy.digestDue(None, Clocks.hour(hour), now) != AutopilotPolicy.Due.Now || !sameDay ||
        AutopilotPolicy.digestDue(Some(now), Clocks.hour(hour), Clocks.at(later)) == AutopilotPolicy.Due.Later
    })

  test("law: goal plans wait only while more planned goals than a positive limit are unfinished"):
    holds(Prop.forAll(Gen.choose(0, 40), Gen.choose(-2, 20)) { (unfinished, most) =>
      val plans = AutopilotPolicy.goalPlans(unfinished = Raw.count(unfinished), most = Raw.count(most))
      (plans == AutopilotPolicy.GoalPlans.Wait) == (most > 0 && unfinished > most)
    })

  test("law: unfinished planned goals count the planned goals neither reviewed nor done"):
    holds(Prop.forAll(Gen.listOf(Gen.zip(Gen.oneOf(Goal.Status.values.toSeq), Gen.oneOf(plans)))) { goals =>
      Raw.number(AutopilotPolicy.unfinishedPlanned(goals.toVector)) == goals.count((status, plan) =>
        plan == AutopilotPolicy.Plan.Planned && status != Goal.Status.Reviewed && status != Goal.Status.Done
      )
    })

  test("law: open sub-goals count every unfinished descendant once, cycles included"):
    holds(Prop.forAll(trees) { tree =>
      val counted = Raw.number(AutopilotPolicy.openSubGoals(Texts.slug(0), Trees.childrenOf(tree)))
      counted == Trees.reachable(tree).count(node => !Trees.finished(tree, node))
    })

  test("law: a goal plan with sub-goals is held when they would pass the open limit, never otherwise"):
    holds(Prop.forAll(Gen.choose(0, 4), Gen.choose(0, 4), Gen.choose(0, 8), Gen.choose(0, 8)) {
      (subGoals, queries, open, most) =>
        val check = GoalPlanCheck(
          subGoals = Raw.count(subGoals),
          queries = Raw.count(queries),
          works = Raw.count(0),
          depth = Raw.count(0),
          openSubGoals = Raw.count(open)
        )
        val ruling =
          check.verdict(deepest = Raw.count(3), today = Raw.count(0), cap = Raw.count(10), mostOpen = Raw.count(most))
        val held = ruling == Ruling.Leave(
          Ruling.Held.OpenSubGoals(open = Raw.count(open), proposed = Raw.count(subGoals), most = Raw.count(most))
        )
        held == (subGoals > 0 && open + subGoals > most)
    })

object AutopilotGatesLawSuite:
  def plans: Seq[AutopilotPolicy.Plan] = AutopilotPolicy.Plan.values.toSeq

  final case class Tree(edges: Vector[(Int, Int)], finished: Set[Int])

  def trees: Gen[Tree] =
    for
      edges <- Gen.listOf(Gen.zip(Gen.choose(0, 6), Gen.choose(0, 6)))
      finished <- Gen.containerOf[Set, Int](Gen.choose(0, 6))
    yield Tree(edges.toVector, finished)

  object Trees:
    def childrenOf(tree: Tree): Goal.Slug -> Vector[(Goal.Slug, Goal.Status)] =
      slug =>
        tree.edges
          .collect { case (parent, child) if Texts.slug(parent) == slug => child }
          .distinct
          .map(child =>
            Texts.slug(child) -> (if tree.finished(child) then Goal.Status.Reviewed else Goal.Status.Planned)
          )
    def reachable(tree: Tree): Set[Int] =
      def walk(frontier: Set[Int], seen: Set[Int]): Set[Int] =
        val next = tree.edges.collect { case (parent, child) if frontier(parent) && !seen(child) => child }.toSet
        if next.isEmpty then seen else walk(frontier = next, seen = seen ++ next)
      walk(frontier = Set(0), seen = Set(0)) - 0
    def finished(tree: Tree, node: Int): Boolean = tree.finished(node)

  object Raw extends Newtype[Int, Pure]:
    def count(value: Int): AutopilotPolicy.Count = AutopilotPolicy.Count.lift.carried(carry(value))
    def number(count: AutopilotPolicy.Count): Int = unwrap(lift.carried(count))

  object Texts extends Newtype[String, Pure]:
    def slug(node: Int): Goal.Slug = Goal.Slug.lift.carried(carry(s"goal-$node"))

  object Clocks extends Newtype[Instant, Pure]:
    def at(raw: Instant): AutopilotPolicy.At = AutopilotPolicy.At.lift.carried(carry(raw))
    def hour(value: Int): AutopilotPolicy.Hour = AutopilotPolicy.Hour.lift.carried(Raw.count(value))
