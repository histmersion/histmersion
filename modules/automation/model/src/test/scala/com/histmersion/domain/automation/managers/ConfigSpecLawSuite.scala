package com.histmersion
package domain.automation.managers

import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class ConfigSpecLawSuite extends FunSuite:
  import ConfigSpecLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  test("law: a manager's settings written as key=value parse back to the same settings"):
    holds(Prop.forAll(configs)(config => Manager.Config.parsed(Manager.Config.specs(config)) == Right(config)))

  test("law: the keys a settings record names are exactly the keys its written form names"):
    holds(Prop.forAll(configs) { config =>
      Manager.Config.keys(config).toSet ==
        Manager.Config
          .specs(config)
          .flatMap(spec => Manager.Config.parsed(Vector(spec)).toOption)
          .flatMap(Manager.Config.keys)
          .toSet
    })

  test("law: merging over the empty settings is the identity, and the later settings win"):
    holds(Prop.forAll(configs, configs) { (base, over) =>
      Manager.Config.merged(base = base, over = Manager.Config.empty) == base &&
      Manager.Config.merged(base = Manager.Config.empty, over = over) == over &&
      Manager.Config.keys(Manager.Config.merged(base = base, over = over)).toSet ==
        (Manager.Config.keys(base) ++ Manager.Config.keys(over)).toSet
    })

  test("kebab-case keys read as their camelCase names; unknown keys and bad values are refused by name"):
    assertEquals(
      Manager.Config.parsed(Vector(Manager.Config.Spec("max-runs=2"), Manager.Config.Spec("auto-ingest=on"))),
      Right(
        Manager.Config.empty
          .modify(_.maxRuns)
          .setTo(Some(Manager.Config.Count(2)))
          .modify(_.autoIngest)
          .setTo(Some(Manager.Config.Flag(literal = true)))
      )
    )
    assertEquals(
      Manager.Config.parsed(Vector(Manager.Config.Spec("speed=2"))).left.map(_.toVector),
      Left(Vector(Manager.Config.Refused.Unknown(ManagerKindDefinition.SettingKey("speed"), Manager.Config.known)))
    )
    assertEquals(
      Manager.Config.parsed(Vector(Manager.Config.Spec("max-runs=-1"))).left.map(_.toVector),
      Left(
        Vector(
          Manager.Config.Refused
            .Invalid(ManagerKindDefinition.SettingKey("maxRuns"), Manager.Config.Spec("max-runs=-1"))
        )
      )
    )
    assertEquals(
      Manager.Config.parsed(Vector(Manager.Config.Spec("sweeps=acquisition,nonsense"))).isLeft,
      true
    )
    assertEquals(
      Manager.Config.parsed(Vector(Manager.Config.Spec("rounds"))).left.map(_.toVector),
      Left(Vector(Manager.Config.Refused.Unreadable(Manager.Config.Spec("rounds"))))
    )

object ConfigSpecLawSuite:
  private def counts: Gen[Option[Manager.Config.Count]] = Gen.option(Gen.chooseNum(0, 50).map(Raw.count))

  def configs: Gen[Manager.Config] =
    for
      maxRuns <- counts
      rounds <- counts
      lowWater <- counts
      cooldown <- Gen.option(Gen.chooseNum(0, 600).map(Raw.minutes))
      budget <- Gen.option(Gen.oneOf(0.5, 1.25, 20.0).map(Raw.usd))
      daily <- Gen.option(Gen.oneOf(0.0, 3.5).map(Raw.usd))
      tags <- Gen.option(Gen.listOf(Gen.oneOf("myth", "bronze-age")).map(_.toVector.map(Raw.tag)))
      sweeps <- Gen.option(Gen.someOf("acquisition", "currency").map(_.toVector.sorted.map(Raw.sweep)))
      flag <- Gen.option(Gen.oneOf(true, false).map(Raw.flag))
      goal <- Gen.option(Gen.oneOf("hittites", "pie-homeland"))
    yield Manager.Config.empty
      .modify(_.maxRuns)
      .setTo(maxRuns)
      .modify(_.rounds)
      .setTo(rounds)
      .modify(_.lowWater)
      .setTo(lowWater)
      .modify(_.cooldownMinutes)
      .setTo(cooldown)
      .modify(_.budgetUsd)
      .setTo(budget)
      .modify(_.dailyUsd)
      .setTo(daily)
      .modify(_.includeTags)
      .setTo(tags.filter(_.nonEmpty))
      .modify(_.sweeps)
      .setTo(sweeps)
      .modify(_.autoIngest)
      .setTo(flag)
      .modify(_.includeGoal)
      .setTo(goal.map(Raw.goal))

  private object Raw extends Newtype[String, Pure]:
    def tag(raw: String): Manager.Config.Tag = Manager.Config.Tag.lift.carried(carry(raw))
    def sweep(raw: String): Manager.Config.Sweep = Manager.Config.Sweep.lift.carried(carry(raw))
    def goal(raw: String): Goal.Slug = Goal.Slug.lift.carried(carry(raw))
    def count(raw: Int): Manager.Config.Count = Counted.count(raw)
    def minutes(raw: Int): Manager.Config.Minutes = Counted.minutes(raw)
    def usd(raw: Double): Manager.Config.Usd = Priced.usd(raw)
    def flag(raw: Boolean): Manager.Config.Flag = Flagged.flag(raw)

  private object Counted extends Newtype[Int, Pure]:
    def count(raw: Int): Manager.Config.Count = Manager.Config.Count.lift.carried(carry(raw))
    def minutes(raw: Int): Manager.Config.Minutes = Manager.Config.Minutes.lift.carried(carry(raw))

  private object Priced extends Newtype[Double, Pure]:
    def usd(raw: Double): Manager.Config.Usd = Manager.Config.Usd.lift.carried(carry(raw))

  private object Flagged extends Newtype[Boolean, Pure]:
    def flag(raw: Boolean): Manager.Config.Flag = Manager.Config.Flag.lift.carried(carry(raw))
