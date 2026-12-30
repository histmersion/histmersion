package com.histmersion
package domain.library.managers

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class DaysToDrainSuite extends FunSuite:
  import DaysToDrainSuite.*
  import IngestBacklogLawSuite.Raw

  private def days(asked: Drain): Option[Int] =
    IngestBacklog
      .daysToDrain(
        asked.lanes.map(lane =>
          IngestBacklog.Lane(backlog = Raw.count(lane._1), perDay = Raw.count(lane._2), leftToday = Raw.count(lane._3))
        ),
        sharedPerDay = asked.perDay.map(Raw.count),
        sharedLeftToday = asked.today.map(Raw.count)
      )
      .map(Days.number)

  test("days to drain: 0 = today, the shared cap truncates a day, None when nothing can drain (master's cases)"):
    assertEquals(days(Drain(Vector.empty)), Some(0))
    assertEquals(days(Drain(Vector((3, 5, 5)))), Some(0), "today's allowance takes it all")
    assertEquals(days(Drain(Vector((10, 5, 0)))), Some(2), "nothing left today, 5 a day")
    assertEquals(days(Drain(Vector((10, 5, 2)))), Some(2), "2 today, 5, then 3")
    val lanes = Vector.fill(26)((3, 5, 0)) ++ Vector.fill(9)((2, 5, 0))
    assertEquals(days(Drain(lanes, perDay = Some(20), today = Some(0))), Some(5), "96 works, 20 a day, today's spent")
    assertEquals(days(Drain(lanes)), Some(1), "no shared cap: every watcher drains its 2–3 tomorrow")
    assertEquals(days(Drain(Vector((4, 0, 0)))), None, "a cap of 0 never drains")
    assertEquals(
      days(Drain(Vector((4, 5, 5)), perDay = Some(0), today = Some(0))),
      None,
      "a shared cap of 0 never drains"
    )

  test("law: a single lane with room drains in ceil((backlog - today) / per day) more days"):
    held(Prop.forAll(Gen.zip(Gen.choose(0, 200), Gen.choose(1, 20), Gen.choose(0, 20))) { lane =>
      val left = (lane._1 - lane._3).max(0)
      val expected = if left == 0 then 0 else (left + lane._2 - 1) / lane._2
      days(Drain(Vector(lane))) == Some(expected)
    })

  test("law: a shared cap limits a single lane to the smaller of the two caps each day"):
    held(Prop.forAll(Gen.zip(Gen.choose(0, 200), Gen.choose(1, 20), Gen.choose(1, 20))) { asked =>
      val (backlog, perDay, cap) = asked
      val daily = perDay.min(cap)
      val expected = if backlog == 0 then 0 else (backlog + daily - 1) / daily - 1
      days(Drain(Vector((backlog, perDay, perDay)), perDay = Some(cap), today = Some(cap))) == Some(expected)
    })

  test("law: the backlog drains no slower when every lane's allowance grows"):
    held(Prop.forAll(lanesGen, Gen.choose(0, 5)) { (raw, more) =>
      val wider = raw.map(lane => (lane._1, lane._2 + more, lane._3 + more))
      (days(Drain(raw)), days(Drain(wider))) match
        case (Some(slow), Some(fast)) => fast <= slow
        case (None, _)                => true
        case (Some(_), None)          => false
    })

  private def held(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

object DaysToDrainSuite:
  final case class Drain(lanes: Vector[(Int, Int, Int)], perDay: Option[Int] = None, today: Option[Int] = None)

  private def lanesGen: Gen[Vector[(Int, Int, Int)]] =
    Gen
      .choose(0, 6)
      .flatMap(size =>
        Gen.listOfN(size, Gen.zip(Gen.choose(0, 30), Gen.choose(1, 6), Gen.choose(0, 6))).map(_.toVector)
      )

  private object Days extends Newtype[Int, Pure]:
    def number(days: IngestBacklog.Days): Int = unwrap(lift.carried(days))
