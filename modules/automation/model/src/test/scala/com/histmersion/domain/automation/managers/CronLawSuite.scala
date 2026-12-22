package com.histmersion
package domain.automation.managers

import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Duration, Instant, ZoneOffset}
import java.time.temporal.ChronoUnit

final class CronLawSuite extends FunSuite:
  import CronLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private def parsed(text: String): Cron = Cron.parse(Written.text(text)).fold(p => fail(p.toString), identity)

  private def firing(expression: Expression)(law: Cron => Boolean): Boolean =
    Cron.parse(Written.text(expression.text)) match
      case Right(cron)    => law(cron)
      case Left(problems) =>
        problems.toVector.collect { case refused: Cron.Refused => refused } ==
          Vector(Cron.Refused.NeverFires(Written.text(expression.text)))

  private def refusal(text: String): Problems = Cron.parse(Written.text(text)).swap.getOrElse(fail(text))

  private def at(text: String): Cron.Time = Timed.of(Instant.parse(text))

  private def shifted(time: Cron.Time, seconds: Long): Cron.Time = Timed.of(Timed.instant(time).plusSeconds(seconds))

  test("law: an expression reads back as its trimmed text, and the next firing is always later"):
    holds(Prop.forAll(expressions, instants) { (expression, after) =>
      firing(expression) { _ =>
        val cron = parsed(s"  ${expression.text} ")
        cron.text == Written
          .text(expression.text) && cron.next(Timed.of(after)).forall(time => Timed.instant(time).isAfter(after))
      }
    })

  test("law: the next firing is the first minute a brute-force scan over eight weeks finds"):
    holds(Prop.forAll(expressions, instants) { (expression, after) =>
      val start = after.truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.MINUTES)
      val scanned = Iterator
        .iterate(start)(_.plus(1, ChronoUnit.MINUTES))
        .take(8 * 7 * 24 * 60)
        .find(expression.fires)
      firing(expression) { cron =>
        val found = cron.next(Timed.of(after)).map(Timed.instant)
        scanned match
          case Some(minute) => found.contains(minute)
          case None         => found.forall(_.isAfter(start.plus(8 * 7, ChronoUnit.DAYS).minusSeconds(61)))
      }
    })

  test("Sunday is both 0 and 7, and day-of-month OR day-of-week applies when both are restricted"):
    val friday = at("2026-01-02T12:00:00Z")
    assertEquals(parsed("0 9 * * 0").next(friday), Some(at("2026-01-04T09:00:00Z")))
    assertEquals(parsed("0 9 * * 7").next(friday), Some(at("2026-01-04T09:00:00Z")))
    assertEquals(parsed("0 9 10 * 0").next(friday), Some(at("2026-01-04T09:00:00Z")))
    assertEquals(parsed("0 9 3 * 1").next(friday), Some(at("2026-01-03T09:00:00Z")))
    assertEquals(parsed("0 9 10 * *").next(friday), Some(at("2026-01-10T09:00:00Z")))

  test("Feb 29 fires only in leap years, and ranges, steps and lists read as master's"):
    assertEquals(parsed("0 0 29 2 *").next(at("2026-03-01T00:00:00Z")), Some(at("2028-02-29T00:00:00Z")))
    assertEquals(parsed("*/15 * * * *").next(at("2026-01-01T10:16:00Z")), Some(at("2026-01-01T10:30:00Z")))
    assertEquals(parsed("5/20 * * * *").next(at("2026-01-01T10:26:00Z")), Some(at("2026-01-01T10:45:00Z")))
    assertEquals(parsed("0 8-10,14 * * 1-5").next(at("2026-01-02T10:30:00Z")), Some(at("2026-01-02T14:00:00Z")))
    assertEquals(refusal("0 0 31 4 *"), one(Cron.Refused.NeverFires(Written.text("0 0 31 4 *"))))
    assertEquals(parsed("0 0 31 4 1").next(at("2026-04-01T00:00:00Z")), Some(at("2026-04-06T00:00:00Z")))

  test("the macros and UTC: @daily, @weekly, @monthly, @hourly and @midnight"):
    val now = at("2026-01-02T12:34:56Z")
    assertEquals(parsed("@daily").next(now), Some(at("2026-01-03T00:00:00Z")))
    assertEquals(parsed("@MIDNIGHT").next(now), Some(at("2026-01-03T00:00:00Z")))
    assertEquals(parsed("@weekly").next(now), Some(at("2026-01-04T00:00:00Z")))
    assertEquals(parsed("@monthly").next(now), Some(at("2026-02-01T00:00:00Z")))
    assertEquals(parsed("@hourly").next(now), Some(at("2026-01-02T13:00:00Z")))
    assertEquals(parsed("@weekly").text, Written.text("@weekly"))

  test("every refusal names its reason"):
    val text = (raw: String) => Written.text(raw)
    assertEquals(refusal("* * *"), one(Cron.Refused.Fields(text("* * *"), macroNames)))
    assertEquals(refusal("x * * * *"), one(Cron.Refused.Syntax(text("x * * * *"))))
    assertEquals(refusal(""), one(Cron.Refused.Fields(text(""), macroNames)))
    assertEquals(refusal("1,,2 * * * *"), one(Cron.Refused.Syntax(text("1,,2 * * * *"))))
    assertEquals(refusal("1/2/3 * * * *"), one(Cron.Refused.Syntax(text("1/2/3 * * * *"))))
    assertEquals(
      refusal("60 * * * *"),
      one(
        Cron.Refused
          .OutOfRange(
            text("60 * * * *"),
            Cron.Field.Minute,
            Written.token("60"),
            low = Bounded.of(0),
            high = Bounded.of(59)
          )
      )
    )
    assertEquals(
      refusal("0 0 0 * *"),
      one(
        Cron.Refused
          .OutOfRange(
            text("0 0 0 * *"),
            Cron.Field.DayOfMonth,
            Written.token("0"),
            low = Bounded.of(1),
            high = Bounded.of(31)
          )
      )
    )
    assertEquals(
      refusal("*/0 * * * *"),
      one(Cron.Refused.Step(text("*/0 * * * *"), Cron.Field.Minute, Written.token("0")))
    )
    assertEquals(
      refusal("0 5-3 * * *"),
      one(Cron.Refused.Backwards(text("0 5-3 * * *"), Cron.Field.Hour, Written.token("5-3")))
    )
    assertEquals(refusal("0 0 30 2 *"), one(Cron.Refused.NeverFires(text("0 0 30 2 *"))))

  test("the shortest gap, and a cron more frequent than the least interval is refused"):
    val now = at("2026-01-01T00:00:00Z")
    assertEquals(parsed("*/10 * * * *").shortestGap(now), Some(Duration.ofMinutes(10)))
    assertEquals(parsed("0,5 * * * *").shortestGap(now), Some(Duration.ofMinutes(5)))
    assertEquals(
      Cron.checked(Written.text("*/10 * * * *"), now, Duration.ofMinutes(15)),
      Left(
        one(
          Cron.Refused
            .TooOften(Written.text("*/10 * * * *"), gap = Duration.ofMinutes(10), least = Duration.ofMinutes(15))
        )
      )
    )
    assert(Cron.checked(Written.text("@daily"), now, Duration.ofMinutes(15)).isRight)

  test("law: a due cron fires once however many firings were missed; a paused or stopped manager never fires"):
    val cron = parsed("*/5 * * * *")
    val now = at("2026-01-01T12:00:00Z")
    holds(Prop.forAll(Gen.choose(0L, 100_000L)) { missed =>
      Cron.Step.at(Manager.State.Active, Some(cron), Some(shifted(now, -60 * missed)), now) ==
        Cron.Step.Fire(Some(at("2026-01-01T12:05:00Z")))
    })
    assertEquals(Cron.Step.at(Manager.State.Active, Some(cron), None, now), Cron.Step.Schedule(cron.next(now)))
    assertEquals(Cron.Step.at(Manager.State.Active, Some(cron), Some(shifted(now, 1)), now), Cron.Step.Idle)
    assertEquals(Cron.Step.at(Manager.State.Active, None, Some(shifted(now, -60)), now), Cron.Step.Idle)
    Vector(Manager.State.Paused, Manager.State.Stopped).foreach { state =>
      assertEquals(Cron.Step.at(state, Some(cron), Some(shifted(now, -600)), now), Cron.Step.Idle)
      assertEquals(Cron.Step.at(state, Some(cron), None, now), Cron.Step.Idle)
    }

object CronLawSuite:
  final case class Expression(text: String, fields: Vector[Vector[(Int, Int, Int)]], every: Vector[Boolean]):
    def fires(minute: Instant): Boolean =
      val time = minute.atOffset(ZoneOffset.UTC)
      def in(field: Int, value: Int): Boolean =
        fields(field).exists((low, high, step) => value >= low && value <= high && (value - low) % step == 0)
      val weekday = time.getDayOfWeek.getValue % 7
      val ofMonth = in(field = 2, value = time.getDayOfMonth)
      val ofWeek = in(field = 4, value = weekday) || (weekday == 0 && in(field = 4, value = 7))
      val day =
        if every(2) && every(4) then true
        else if every(2) then ofWeek
        else if every(4) then ofMonth
        else ofMonth || ofWeek
      in(field = 0, value = time.getMinute) && in(field = 1, value = time.getHour) &&
      in(field = 3, value = time.getMonthValue) && day

  private def limits: Vector[(Int, Int)] = Vector((0, 59), (0, 23), (1, 31), (1, 12), (0, 7))

  private def part(low: Int, high: Int): Gen[(String, (Int, Int, Int))] =
    Gen.frequency(
      3 -> Gen.const(("*", (low, high, 1))),
      3 -> Gen.choose(low, high).map(value => (s"$value", (value, value, 1))),
      2 -> (for
        from <- Gen.choose(low, high)
        to <- Gen.choose(from, high)
      yield (s"$from-$to", (from, to, 1))),
      2 -> Gen.choose(1, 7).map(step => (s"*/$step", (low, high, step))),
      1 -> (for
        from <- Gen.choose(low, high)
        step <- Gen.choose(1, 5)
      yield (s"$from/$step", (from, high, step)))
    )

  private def field(low: Int, high: Int): Gen[(String, Vector[(Int, Int, Int)])] =
    Gen.choose(1, 3).flatMap(size => Gen.listOfN(size, part(low = low, high = high))).map { parts =>
      (parts.map(_._1).mkString(","), parts.map(_._2).toVector)
    }

  def expressions: Gen[Expression] =
    Gen
      .sequence[Vector[(String, Vector[(Int, Int, Int)])], (String, Vector[(Int, Int, Int)])](
        limits.map((low, high) => field(low = low, high = high))
      )
      .map { fields =>
        Expression(fields.map(_._1).mkString(" "), fields.map(_._2), fields.map(_._1 == "*"))
      }

  def instants: Gen[Instant] =
    Gen
      .choose(
        Instant.parse("2020-01-01T00:00:00Z").getEpochSecond,
        Instant.parse("2032-01-01T00:00:00Z").getEpochSecond
      )
      .map(Instant.ofEpochSecond)

  def macroNames: Vector[Cron.Text] =
    Vector("@daily", "@hourly", "@midnight", "@monthly", "@weekly").map(Written.text)

  def one(problem: Cron.Refused): Problems = NonEmptyVector.one(problem)

  object Written extends Newtype[String, Pure]:
    def text(raw: String): Cron.Text = Cron.Text.lift.carried(carry(raw))
    def token(raw: String): Cron.Token = Cron.Token.lift.carried(carry(raw))

  object Timed extends Newtype[Instant, Pure]:
    def of(raw: Instant): Cron.Time = Cron.Time.lift.carried(carry(raw))
    def instant(time: Cron.Time): Instant = unwrap(lift.carried(time))

  object Bounded extends Newtype[Int, Pure]:
    def of(raw: Int): Cron.Bound = Cron.Bound.lift.carried(carry(raw))
