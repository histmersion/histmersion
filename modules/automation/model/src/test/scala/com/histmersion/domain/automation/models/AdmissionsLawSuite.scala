package com.histmersion
package domain.automation.models

import util.nonempty.NonEmptyVector
import util.runtime.Scope

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.Instant
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class AdmissionsLawSuite extends FunSuite:
  private def holds(property: Prop, runs: Int): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(runs), property)
    assert(result.passed, result.status.toString)

  private val start: Instant = Instant.parse("2026-12-19T10:00:00Z")
  private def now(seconds: Long): Spend.At = Spend.At.of(start.plusSeconds(seconds))

  private def units(count: Long): Admissions.Units = Admissions.Units.counted(BigInt(count))
  private def count(units: Admissions.Units): BigInt = Admissions.Units.count(units)

  private val run = Admissions.Cap.Key("run")
  private val daily = Admissions.Cap.Key("daily")
  private val rolling = Admissions.Cap.Key("anthropic:*/5h")

  private def caps(runLimit: Long, dailyLimit: Long, rollingLimit: Long): Vector[Admissions.Cap] =
    Vector(
      Admissions.Cap(run, Measure.Tokens, units(runLimit), None),
      Admissions.Cap(daily, Measure.Usd, units(dailyLimit), Some(Window.Day)),
      Admissions.Cap(rolling, Measure.Tokens, units(rollingLimit), Some(Window.Rolling(Window.Seconds.of(18_000L))))
    )

  private def capped(limit: Long): Admissions =
    Admissions.of(caps(runLimit = limit, dailyLimit = limit, rollingLimit = limit), Vector.empty)

  private def within(admissions: Admissions, at: Spend.At): Boolean =
    admissions
      .standing(at)
      .forall(standing =>
        count(standing.settled) + count(standing.reserved) <= count(standing.cap.limit) &&
          count(standing.available) >= 0
      )

  private def standingOf(admissions: Admissions, key: Admissions.Cap.Key, at: Spend.At): Admissions.Standing =
    admissions.standing(at).filter(_.cap.key == key) match
      case Vector(standing) => standing
      case other            => fail(s"${other.length} standings for one cap")

  private def claim(key: Admissions.Cap.Key, bound: Long): Admissions.Claim =
    Admissions.Claim(key, Admissions.Bound.Of(units(bound)))

  private val keys = Gen.oneOf(run, daily, rolling)

  private val claims: Gen[Vector[Admissions.Claim]] =
    Gen
      .choose(1, 3)
      .flatMap(n => Gen.listOfN(n, Gen.zip(keys, Gen.choose(1L, 400L))))
      .map(pairs => pairs.toVector.map((key, bound) => claim(key, bound)))

  private def reserver(
      admissions: Admissions,
      plan: List[(Vector[Admissions.Claim], Int)],
      breach: AtomicReference[Option[String]]
  ): Unit =
    plan.foreach { step =>
      val percent = step._2
      admissions.reserve(step._1, now(1)) match
        case Right(reservation) =>
          if !within(admissions, now(1)) then breach.set(Some("after reserving"))
          val actual = reservation.claims
            .map(held => held.cap -> Admissions.Units.counted(count(held.bound) * percent / 100))
            .toMap
          val _ = admissions.settle(reservation, actual, now(2))
        case Left(_) => ()
      if !within(admissions, now(2)) then breach.set(Some("after settling"))
    }

  test("concurrent reservers never hold more than a cap, whatever the interleaving"):
    holds(
      Prop.forAll(Gen.choose(200L, 3_000L), Gen.listOfN(8, Gen.listOfN(40, Gen.zip(claims, Gen.choose(0, 100))))) {
        (limit, plans) =>
          val admissions = capped(limit)
          val breach = AtomicReference(Option.empty[String])
          val running = AtomicInteger(plans.length)
          Scope.supervised {
            val observer = Scope.fork {
              while running.get() > 0 do if !within(admissions, now(2)) then breach.set(Some("observed"))
            }
            val _ = plans
              .map(plan =>
                Scope.fork {
                  reserver(admissions, plan, breach)
                  val _ = running.decrementAndGet()
                }
              )
              .map(_.join())
            observer.join()
          }
          breach.get().isEmpty && within(admissions, now(2)) &&
          admissions.standing(now(2)).forall(standing => count(standing.reserved) == 0)
      },
      runs = 60
    )

  test("settling then releasing gives back exactly the unused part of the bound"):
    holds(
      Prop.forAll(Gen.choose(1L, 1_000L), Gen.choose(0, 100), Gen.choose(0L, 5_000L)) { (bound, percent, spent) =>
        val admissions = capped(1_000_000L)
        val seed = admissions.reserve(Vector(claim(run, spent.max(1L))), now(0)).toOption.get
        val _ = admissions.settle(seed, Map(run -> units(spent)), now(0))
        val before = standingOf(admissions, run, now(1))
        val reservation = admissions.reserve(Vector(claim(run, bound)), now(1)).toOption.get
        val held = standingOf(admissions, run, now(1))
        val actual = bound * percent / 100
        val settled = admissions.settle(reservation, Map(run -> units(actual)), now(1))
        val after = standingOf(admissions, run, now(1))
        count(held.available) == count(before.available) - bound &&
        settled == Admissions.Settled.Recorded(units(bound - actual), Vector.empty) &&
        count(after.available) == count(before.available) - actual &&
        count(after.reserved) == 0 &&
        count(after.settled) == count(before.settled) + actual
      },
      runs = 2_000
    )

  test("a refused reservation holds nothing on any cap, and the whole claim is refused when one cap refuses"):
    holds(
      Prop.forAll(claims, Gen.choose(1L, 300L)) { (asked, limit) =>
        val admissions = capped(limit)
        val before = admissions.standing(now(0))
        val merged = Admissions.Claim.merged(asked)
        val fits = merged.forall {
          case Admissions.Claim(_, Admissions.Bound.Of(bound)) => count(bound) <= limit
          case Admissions.Claim(_, Admissions.Bound.Unbounded) => false
        }
        admissions.reserve(asked, now(0)) match
          case Left(_)            => !fits && admissions.standing(now(0)) == before
          case Right(reservation) => fits && reservation.claims.length == merged.length
      },
      runs = 2_000
    )

  test("a call with no defensible bound is refused before anything is held"):
    val admissions = capped(1_000L)
    assertEquals(
      admissions.reserve(Vector(claim(run, 10L), Admissions.Claim(daily, Admissions.Bound.Unbounded)), now(0)),
      Left(NonEmptyVector.one(Admissions.Problem.Unbounded(daily)))
    )
    assert(admissions.standing(now(0)).forall(standing => count(standing.reserved) == 0))

  test("settling twice is settling once, and an unknown usage settles the whole bound"):
    val admissions = capped(1_000L)
    val reservation = admissions.reserve(Vector(claim(run, 100L), claim(daily, 7L)), now(0)).toOption.get
    assertEquals(
      admissions.settle(reservation, Map(run -> units(40L)), now(0)),
      Admissions.Settled.Recorded(units(60L), Vector.empty)
    )
    assertEquals(admissions.settle(reservation, Map(run -> units(40L)), now(0)), Admissions.Settled.Unknown)
    assertEquals(count(standingOf(admissions, run, now(0)).settled), BigInt(40))
    assertEquals(count(standingOf(admissions, daily, now(0)).settled), BigInt(7))

  test("a call that overran its bound is recorded in full and named"):
    val admissions = capped(1_000L)
    val reservation = admissions.reserve(Vector(claim(run, 100L)), now(0)).toOption.get
    assertEquals(
      admissions.settle(reservation, Map(run -> units(150L)), now(0)),
      Admissions.Settled.Recorded(units(0L), Vector(run))
    )
    assertEquals(count(standingOf(admissions, run, now(0)).settled), BigInt(150))

  test("claims on one cap in one call are reserved together"):
    val admissions = capped(100L)
    assert(admissions.reserve(Vector(claim(run, 60L), claim(run, 50L)), now(0)).isLeft)
    assert(admissions.reserve(Vector(claim(run, 60L), claim(run, 40L)), now(0)).isRight)

  test("a windowed cap's settled use ages out across its boundary and frees the cap"):
    val admissions = Admissions.of(caps(runLimit = 1_000_000L, dailyLimit = 100L, rollingLimit = 100L), Vector.empty)
    val dayEnd = Instant.parse("2026-12-19T23:59:59Z")
    val late = Spend.At.of(dayEnd)
    val reservation = admissions.reserve(Vector(claim(daily, 100L)), late).toOption.get
    val _ = admissions.settle(reservation, Map(daily -> units(100L)), late)
    assert(admissions.reserve(Vector(claim(daily, 1L)), late).isLeft)
    assert(admissions.reserve(Vector(claim(daily, 1L)), Spend.At.of(dayEnd.plusSeconds(1))).isRight)

  test("a refused bound waits for enough headroom even when the cap still has some available"):
    val admissions = Admissions.of(
      caps(runLimit = 1000L, dailyLimit = 1000L, rollingLimit = 100L),
      Vector(Admissions.Entry(rolling, now(-60), units(90L)))
    )
    val wanted = Vector(claim(rolling, 20L))
    assert(admissions.reserve(wanted, now(0)).isLeft)
    assertEquals(admissions.frees(rolling, now(0)), None)
    assertEquals(admissions.frees(rolling, units(10L), now(0)), None)
    assertEquals(admissions.frees(rolling, units(20L), now(0)), Some(now(17940)))
    assertEquals(admissions.frees(rolling, units(101L), now(0)), None)
    assert(admissions.reserve(wanted, now(17939)).isLeft)
    assert(admissions.reserve(wanted, now(17940)).isRight)

  test("a release before dispatch gives back the whole bound"):
    holds(
      Prop.forAll(claims) { asked =>
        val admissions = capped(10_000L)
        val before = admissions.standing(now(0))
        admissions.reserve(asked, now(0)) match
          case Right(reservation) =>
            admissions.release(reservation, now(0)) match
              case Admissions.Settled.Recorded(released, _) =>
                count(released) == reservation.claims.map(held => count(held.bound)).sum &&
                admissions.standing(now(0)) == before
              case Admissions.Settled.Unknown => false
          case Left(_) => false
      },
      runs = 2_000
    )

  test("history read at start counts against its caps"):
    val admissions = Admissions.of(
      caps(runLimit = 1_000L, dailyLimit = 1_000L, rollingLimit = 100L),
      Vector(Admissions.Entry(rolling, now(-60), units(90L)))
    )
    assert(admissions.reserve(Vector(claim(rolling, 11L)), now(0)).isLeft)
    assert(admissions.reserve(Vector(claim(rolling, 10L)), now(0)).isRight)

  test("run recovery seeds each cap once while preserving open reservations and later settlements"):
    val admissions = Admissions.of(Vector.empty, Vector.empty)
    val cap = Admissions.Cap(run, Measure.Tokens, units(100L), None)
    val past = Vector(Admissions.Entry(run, now(0), units(30L)))
    admissions.recover(Vector(cap), past)
    val reserved =
      admissions.reserve(Vector(claim(run, 20L)), now(1)).fold(problems => fail(problems.toString), identity)
    admissions.recover(Vector(cap), past)
    assertEquals(count(standingOf(admissions, run, now(1)).settled), BigInt(30))
    assertEquals(count(standingOf(admissions, run, now(1)).reserved), BigInt(20))
    val _ = admissions.settle(reserved, Map(run -> units(10L)), now(2))
    admissions.recover(Vector(Admissions.Cap(run, Measure.Tokens, units(200L), None)), past)
    assertEquals(count(standingOf(admissions, run, now(2)).settled), BigInt(40))
    assertEquals(count(standingOf(admissions, run, now(2)).available), BigInt(160))
    val independent = Admissions.Cap(daily, Measure.Usd, units(100L), None)
    admissions.recover(Vector(independent), Vector(Admissions.Entry(daily, now(2), units(7L))))
    assertEquals(count(standingOf(admissions, daily, now(2)).settled), BigInt(7))
    assertEquals(count(standingOf(admissions, run, now(2)).settled), BigInt(40))

  test("M5: database replacement blocks admission, keeps the reservations in flight and never reuses their ids"):
    val admissions = capped(100L)
    val stale = admissions.reserve(Vector(claim(run, 10L)), now(0)).fold(problems => fail(problems.toString), identity)
    admissions.invalidate()
    admissions.configure(caps(runLimit = 100L, dailyLimit = 100L, rollingLimit = 100L))
    admissions.recover(Vector(Admissions.Cap(run, Measure.Tokens, units(100L), None)), Vector.empty)
    assert(admissions.ready.isLeft)
    assert(
      admissions
        .reserve(Vector(claim(run, 10L)), now(1))
        .left
        .toOption
        .exists(_.toVector.contains(Admissions.Problem.NotRecovered))
    )
    admissions.replace(
      caps(runLimit = 100L, dailyLimit = 100L, rollingLimit = 100L),
      Vector(Admissions.Entry(run, now(1), units(30L)))
    )
    assertEquals(count(standingOf(admissions, run, now(2)).reserved), BigInt(10))
    val fresh = admissions.reserve(Vector(claim(run, 10L)), now(2)).fold(problems => fail(problems.toString), identity)
    assert(stale.id != fresh.id)
    assertEquals(
      admissions.settle(stale, Map(run -> units(99L)), now(2)),
      Admissions.Settled.Recorded(units(0L), Vector(run))
    )
    assertEquals(count(standingOf(admissions, run, now(2)).settled), BigInt(129))
    assertEquals(count(standingOf(admissions, run, now(2)).reserved), BigInt(10))
    assertEquals(admissions.ready, Right(()))
