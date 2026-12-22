package com.histmersion
package domain.automation.scheduler

import domain.automation.managers.Manager
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class PassLawSuite extends FunSuite:
  import PassLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  test("law: a pass starts at most the room, at most each pool's cap with overcommit and each manager's maxRuns"):
    holds(Prop.forAll(scenarios) { scenario =>
      val decision = Pass(scenario.limits).decide(scenario.candidates)
      val started = scenario.candidates.filter(candidate => decision.started.contains(candidate.item))
      val room = (scenario.maxRuns - scenario.occupied).max(0)
      started.size <= room &&
      pools.forall { pool =>
        val admitted = started.count(_.pool == pool)
        val busy = scenario.poolBusy.getOrElse(pool, 0)
        val cap = scenario.poolCaps.get(pool).fold(Int.MaxValue)(cap => cap.max(0) * scenario.overcommit.max(100) / 100)
        admitted == 0 || admitted + busy <= cap
      } &&
      managers.forall { manager =>
        val admitted = started.count(_.manager == manager)
        val busy = scenario.managerBusy.getOrElse(manager, 0)
        admitted == 0 || scenario.managerCaps.get(manager).forall(cap => admitted + busy <= cap)
      }
    })

  test("law: every candidate is started or waits with one reason, a blocked one keeps its own, and order is kept"):
    holds(Prop.forAll(scenarios) { scenario =>
      val decision = Pass(scenario.limits).decide(scenario.candidates)
      val items = scenario.candidates.map(_.item)
      (decision.started ++ decision.waiting.map(_.item)).sortBy(identity) == items.sortBy(identity) &&
      decision.started == items.filter(decision.started.contains) &&
      scenario.candidates.forall(candidate =>
        candidate.blocked.forall(why => decision.waiting.contains(Pass.Waiting(candidate.item, why)))
      )
    })

  test("law: a drain admits nothing, and an unblocked candidate is refused only for a full room, pool or manager"):
    holds(Prop.forAll(scenarios) { scenario =>
      val drained = Pass(scenario.limits.modify(_.drain).setTo(Pass.Drain.Draining)).decide(scenario.candidates)
      val decision = Pass(scenario.limits).decide(scenario.candidates)
      drained.started.isEmpty &&
      decision.waiting.forall {
        case Pass.Waiting(_, Pass.Why.NoPlaceFree | Pass.Why.PoolFull(_) | Pass.Why.ManagerFull(_)) => true
        case Pass.Waiting(item, why) => scenario.candidates.exists(c => c.item == item && c.blocked.contains(why))
      }
    })

object PassLawSuite:
  final case class Scenario(
      candidates: Vector[Pass.Candidate],
      maxRuns: Int,
      occupied: Int,
      poolCaps: Map[Pass.Pool, Int],
      poolBusy: Map[Pass.Pool, Int],
      overcommit: Int,
      managerCaps: Map[Manager.Id, Int],
      managerBusy: Map[Manager.Id, Int]
  ):
    def limits: Pass.Limits = Pass.Limits(
      maxRuns = Counted.places(maxRuns),
      occupied = Counted.places(occupied),
      poolCaps = poolCaps.map((pool, cap) => pool -> Counted.places(cap)),
      poolBusy = poolBusy.map((pool, busy) => pool -> Counted.places(busy)),
      Counted.percent(overcommit),
      managerCaps = managerCaps.map((manager, cap) => manager -> Counted.places(cap)),
      managerBusy = managerBusy.map((manager, busy) => manager -> Counted.places(busy)),
      Pass.Drain.Working
    )

  def pools: Vector[Pass.Pool] = Vector(Pass.Pool("anthropic"), Pass.Pool("codex"), Pass.Pool("local"))

  def managers: Vector[Manager.Id] = Vector(Manager.Id("review"), Manager.Id("enrich"), Manager.Id("seed:a"))

  private def blocks: Gen[Option[Pass.Why]] = Gen.frequency(
    6 -> Gen.const(None),
    1 -> Gen.oneOf(Pass.Why.Budget, Pass.Why.Starved, Pass.Why.WaitsFor, Pass.Why.UnfinishedGoals).map(Some(_))
  )

  def scenarios: Gen[Scenario] =
    for
      size <- Gen.choose(0, 20)
      raw <- Gen.listOfN(size, Gen.zip(Gen.oneOf(managers), Gen.oneOf(pools), blocks))
      maxRuns <- Gen.choose(0, 8)
      occupied <- Gen.choose(0, 10)
      poolCaps <- Gen.mapOf(Gen.zip(Gen.oneOf(pools), Gen.choose(0, 4)))
      poolBusy <- Gen.mapOf(Gen.zip(Gen.oneOf(pools), Gen.choose(0, 3)))
      overcommit <- Gen.oneOf(50, 100, 150, 200)
      managerCaps <- Gen.mapOf(Gen.zip(Gen.oneOf(managers), Gen.choose(0, 3)))
      managerBusy <- Gen.mapOf(Gen.zip(Gen.oneOf(managers), Gen.choose(0, 3)))
    yield Scenario(
      raw.zipWithIndex.map { case ((manager, pool, blocked), index) =>
        Pass.Candidate(Counted.item(index.toLong + 1), manager, pool, blocked)
      }.toVector,
      maxRuns = maxRuns,
      occupied = occupied,
      poolCaps = poolCaps,
      poolBusy = poolBusy,
      overcommit = overcommit,
      managerCaps = managerCaps,
      managerBusy = managerBusy
    )

  object Counted extends Newtype[Int, Pure]:
    def places(raw: Int): Pass.Places = Pass.Places.lift.carried(carry(raw))
    def percent(raw: Int): Pass.Percent = Pass.Percent.lift.carried(carry(raw))
    def item(raw: Long): Manager.Item.Id = Identified.item(raw)

  object Identified extends Newtype[Long, Pure]:
    def item(raw: Long): Manager.Item.Id = Manager.Item.Id.lift.carried(carry(raw))
