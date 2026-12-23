package com.histmersion
package domain.automation.scheduler

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Instant

import scala.util.Random

final class RankingLawSuite extends FunSuite:
  import RankingLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  private def items(ranked: Vector[Ranking.Ranked]): Vector[Manager.Item.Id] = ranked.map(_.entry.item)

  test("law: the order is a permutation of the candidates and does not depend on their input order"):
    holds(Prop.forAll(scenarios, Gen.long) { (scenario, seed) =>
      val ranking = Ranking(scenario.settings)
      val once = ranking.ordered(scenario.entries, Vector.empty, Ranking.Slots.none, now)
      val shuffled = Random(seed).shuffle(scenario.entries)
      items(once).sorted == scenario.entries.map(_.item).sorted &&
      items(ranking.ordered(shuffled, Vector.empty, Ranking.Slots.none, now)) == items(once)
    })

  test("law: aging never lowers a candidate's effective priority as it waits longer"):
    holds(Prop.forAll(scenarios, Gen.choose(0, 5_000)) { (scenario, extra) =>
      val ranking = Ranking(scenario.settings)
      val before = ranking.ordered(scenario.entries, Vector.empty, Ranking.Slots.none, now)
      val after = ranking.ordered(scenario.entries, Vector.empty, Ranking.Slots.none, later(extra))
      before.forall(early =>
        after
          .find(_.entry.item == early.entry.item)
          .forall(late => Values.level(late.effective) >= Values.level(early.effective))
      )
    })

  test("law: a candidate past max-wait goes before every candidate that is not"):
    holds(Prop.forAll(scenarios) { scenario =>
      val settings = scenario.settings
      val ordered = Ranking(settings).ordered(scenario.entries, Vector.empty, Ranking.Slots.none, now)
      val late = ordered.map(ranked =>
        ranked.reason match
          case Ranking.Reason.Overdue(_) => true
          case Ranking.Reason.Share(_, _) | Ranking.Reason.Gathering | Ranking.Reason.Chosen(_) |
              Ranking.Reason.Unweighted =>
            false
      )
      late == late.sorted(using Ordering.Boolean.reverse)
    })

  test("law: with a minimum share no job type with work goes a whole window without a start"):
    holds(Prop.forAll(scenarios) { scenario =>
      val settings = Values.shared(scenario.settings)
      val ordered = Ranking(settings).ordered(scenario.entries, Vector.empty, Ranking.Slots.none, far)
      val started = ordered.map(_.entry.job.wire)
      ordered.indices.forall { at =>
        val window = started.take(at).reverse.take(4)
        val starved = at >= 4 && started.drop(at).toSet.exists(job => !window.contains(job))
        !starved || Values.shared(ordered(at).reason)
      }
    })

  test("law: goal-first never ranks a newer goal of the same priority before an older goal's candidate"):
    holds(Prop.forAll(scenarios) { scenario =>
      val settings = Values.goalFirst(scenario.settings)
      val ordered = Ranking(settings).ordered(scenario.entries, Vector.empty, Ranking.Slots.none, now)
      ordered
        .zip(ordered.drop(1))
        .forall((one, two) =>
          one.reason != Ranking.Reason.Chosen(Ranking.Strategy.GoalFirst) ||
            two.reason != Ranking.Reason.Chosen(Ranking.Strategy.GoalFirst) ||
            Values.level(one.effective) > Values.level(two.effective) ||
            Values.level(one.effective) == Values.level(two.effective) &&
            Values.created(one) <= Values.created(two)
        )
    })

  test("law: type-balanced keeps every weighted type within one start of its weighted share"):
    holds(Prop.forAll(balanced) { entries =>
      val settings = Values.balanced
      val ordered = Ranking(settings).ordered(entries, Vector.empty, Ranking.Slots.none, now)
      val prefix = ordered.take(Values.everyTypeHasWork(entries, ordered))
      val counts = prefix.groupMapReduce(_.entry.job.wire)(_ => 1)(_ + _)
      val present = jobs.filter(job => entries.exists(_.job.wire == job.wire))
      present.forall(one =>
        present.forall(other =>
          counts.getOrElse(one.wire, 0).toLong * Values.weight(other) <=
            (counts.getOrElse(other.wire, 0).toLong + 1L) * Values.weight(one)
        )
      )
    })

  test("law: gathering slots go to gathering goals first, as many as there are slots"):
    holds(Prop.forAll(scenarios) { scenario =>
      val settings = Values.gathering(scenario.settings)
      val ordered = Ranking(settings).ordered(scenario.entries, Vector.empty, Ranking.Slots.none, now)
      val gatherers = scenario.entries.count(_.gathering == Ranking.Gathering.Gathering)
      val leading = ordered.take(2.min(gatherers))
      ordered.exists(ranked => Values.late(ranked.reason)) ||
      leading.forall(_.entry.gathering == Ranking.Gathering.Gathering)
    })

  test("overrides are parsed against the registered job types; an unknown name or a non-number is refused"):
    assertEquals(
      Ranking.priorities(Values.spec("review=9, compile=2"), jobs),
      Right(
        Map(
          ManagerKindDefinition.JobType.Wire("review") -> ManagerKindDefinition.JobType.Priority(9),
          ManagerKindDefinition.JobType.Wire("compile") -> ManagerKindDefinition.JobType.Priority(2)
        )
      )
    )
    assertEquals(
      Ranking.weights(Values.spec("bogus=3"), jobs).left.map(_.toVector),
      Left(Vector(Ranking.Refused.UnknownJob(ManagerKindDefinition.JobType.Wire("bogus"), jobs.map(_.wire))))
    )
    assertEquals(
      Ranking.weights(Values.spec("review=x"), jobs).left.map(_.toVector),
      Left(Vector(Ranking.Refused.Malformed(Values.spec("review=x"))))
    )
    assertEquals(Ranking.weights(Values.spec(""), jobs), Right(Map.empty))

object RankingLawSuite:
  def now: Manager.Time = Values.at(Instant.parse("2026-12-05T10:00:00Z"))
  def far: Manager.Time = Values.at(Instant.parse("2026-12-05T10:00:00Z"))

  def later(minutes: Int): Manager.Time = Values.at(Instant.parse("2026-12-05T10:00:00Z").plusSeconds(minutes * 60L))

  def jobs: Vector[ManagerKindDefinition.JobType] = Vector(
    Values.job("review", priority = 1, weight = 3),
    Values.job("compile", priority = 5, weight = 2),
    Values.job("sweep", priority = 3, weight = 1)
  )

  final case class Scenario(entries: Vector[Ranking.Entry], settings: Ranking.Settings)

  private def goals: Vector[String] = Vector("rome", "ostia", "veii")

  private def entry(id: Long): Gen[Ranking.Entry] =
    for
      goal <- Gen.option(Gen.oneOf(goals.indices))
      priority <- Gen.choose(0, 3)
      job <- Gen.oneOf(jobs)
      item <- Gen.choose(-2, 2)
      waited <- Gen.choose(0, 3_000)
      pinned <- Gen.oneOf(Ranking.Pin.Pinned, Ranking.Pin.Unpinned)
      gathering <- Gen.oneOf(Ranking.Gathering.Gathering, Ranking.Gathering.Gathered)
    yield Ranking.Entry(
      item = Values.item(id),
      goal = goal.map(index => Values.goal(goals(index))),
      goalPriority = Values.priority(priority),
      goalCreated = goal.map(index => Values.at(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(index * 86_400L))),
      pin = if goal.isEmpty then Ranking.Pin.Unpinned else pinned,
      job = job,
      itemPriority = Values.itemPriority(item),
      waitingSince = Values.at(Instant.parse("2026-12-05T10:00:00Z").minusSeconds(waited * 60L)),
      gathering = gathering
    )

  def scenarios: Gen[Scenario] =
    for
      size <- Gen.choose(0, 12)
      entries <- Gen.sequence[Vector[Ranking.Entry], Ranking.Entry]((1 to size).map(id => entry(id.toLong)))
      strategy <- Gen.oneOf(Ranking.Strategy.values.toSeq)
      aging <- Gen.choose(0, 6)
      maxWait <- Gen.choose(0, 40)
    yield Scenario(entries, Values.settings(strategy, aging = aging, maxWait = maxWait))

  def balanced: Gen[Vector[Ranking.Entry]] =
    Gen
      .choose(0, 15)
      .flatMap(size =>
        Gen
          .sequence[Vector[Ranking.Entry], Ranking.Entry]((1 to size).map(id => entry(id.toLong)))
          .map(_.map(found => Values.unhurried(found)))
      )

  object Values extends Newtype[Int, Pure]:
    def at(instant: Instant): Manager.Time = Manager.Time.lift.carried(Instants.of(instant))
    def item(id: Long): Manager.Item.Id = Manager.Item.Id.lift.carried(Longs.of(id))
    def goal(slug: String): Goal.Slug = Goal.Slug.lift.carried(Strings.of(slug))
    def spec(raw: String): Ranking.Spec = Ranking.Spec.lift.carried(Strings.of(raw))
    def priority(level: Int): Ranking.Level = Ranking.Level.lift.carried(carry(level))
    def itemPriority(level: Int): Manager.Item.Priority = Manager.Item.Priority.lift.carried(carry(level))
    def level(level: Ranking.Level): Int = unwrap(lift.carried(level))
    def weight(job: ManagerKindDefinition.JobType): Int = unwrap(lift.carried(job.weight))
    def created(ranked: Ranking.Ranked): Long = ranked.entry.goalCreated.fold(Long.MaxValue)(Instants.millis)
    def job(wire: String, priority: Int, weight: Int): ManagerKindDefinition.JobType =
      ManagerKindDefinition.JobType(
        ManagerKindDefinition.JobType.Wire.lift.carried(Strings.of(wire)),
        ManagerKindDefinition.JobType.Label.lift.carried(Strings.of(wire)),
        ManagerKindDefinition.JobType.Priority.lift.carried(carry(priority)),
        ManagerKindDefinition.JobType.Weight.lift.carried(carry(weight))
      )
    def settings(strategy: Ranking.Strategy, aging: Int, maxWait: Int): Ranking.Settings =
      Ranking.Settings(
        strategy = strategy,
        agingHours = Ranking.Hours.lift.carried(carry(aging)),
        maxWaitHours = Ranking.Hours.lift.carried(carry(maxWait)),
        minShare = Ranking.Permille.lift.carried(carry(0)),
        gatheringSlots = Ranking.Slots.none,
        priorities = Map.empty,
        weights = Map.empty
      )
    def shared(settings: Ranking.Settings): Ranking.Settings =
      settings
        .modify(_.maxWaitHours)
        .setTo(Ranking.Hours.lift.carried(carry(0)))
        .modify(_.minShare)
        .setTo(Ranking.Permille.lift.carried(carry(250)))
    def goalFirst(settings: Ranking.Settings): Ranking.Settings =
      settings
        .modify(_.strategy)
        .setTo(Ranking.Strategy.GoalFirst)
        .modify(_.maxWaitHours)
        .setTo(Ranking.Hours.lift.carried(carry(0)))
    def gathering(settings: Ranking.Settings): Ranking.Settings =
      settings.modify(_.gatheringSlots).setTo(Ranking.Slots.lift.carried(carry(2)))
    def balanced: Ranking.Settings = settings(Ranking.Strategy.TypeBalanced, aging = 0, maxWait = 0)
    def unhurried(entry: Ranking.Entry): Ranking.Entry =
      entry.modify(_.gathering).setTo(Ranking.Gathering.Gathered)
    def shared(reason: Ranking.Reason): Boolean = reason match
      case Ranking.Reason.Share(_, _) => true
      case Ranking.Reason.Overdue(_) | Ranking.Reason.Gathering | Ranking.Reason.Chosen(_) |
          Ranking.Reason.Unweighted =>
        false
    def late(reason: Ranking.Reason): Boolean = reason match
      case Ranking.Reason.Overdue(_) => true
      case Ranking.Reason.Share(_, _) | Ranking.Reason.Gathering | Ranking.Reason.Chosen(_) |
          Ranking.Reason.Unweighted =>
        false
    def everyTypeHasWork(entries: Vector[Ranking.Entry], ordered: Vector[Ranking.Ranked]): Int =
      val types = entries.map(_.job.wire).toSet
      ordered.indices
        .find(at => !types.subsetOf(ordered.drop(at).map(_.entry.job.wire).toSet))
        .getOrElse(ordered.size)

  object Instants extends Newtype[Instant, Pure]:
    def of(instant: Instant): Instants.T = carry(instant)
    def millis(time: Manager.Time): Long = unwrap(lift.carried(time)).toEpochMilli

  object Longs extends Newtype[Long, Pure]:
    def of(value: Long): Longs.T = carry(value)

  object Strings extends Newtype[String, Pure]:
    def of(value: String): Strings.T = carry(value)
