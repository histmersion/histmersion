package com.histmersion
package kernel.boundary.config

import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.config.Settings.{Hostname, Workers}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigKeyReader, ConfigReader}
import munit.FunSuite
import org.ekrich.config.{ConfigFactory, ConfigValue, ConfigValueFactory}
import org.scalacheck.{Arbitrary, Gen, Prop, Test}

final class NewtypeConfigLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  private def setting(raw: AnyRef): ConfigValue = ConfigValueFactory.fromAnyRef(raw)

  private val anyLong: Gen[Long] = Gen.oneOf(Arbitrary.arbitrary[Long], Gen.choose(-3L, 3L))

  test("a Pure newtype reads every value its base reads, unchanged"):
    holds(Prop.forAll(Arbitrary.arbitrary[String]) { raw =>
      val read = ConfigReader[Hostname].from(setting(raw))
      val base = ConfigReader[String].from(setting(raw))
      read.toOption == base.toOption.map(Hostname.lift.carry) && read.isLeft == base.isLeft
    })

  test("a constrained newtype reads exactly the values its constraint admits, through parse"):
    holds(Prop.forAll(anyLong) { raw =>
      val read = ConfigReader[Workers].from(setting(Long.box(raw)))
      Workers.parse(raw) match
        case Right(workers) => read.toOption.contains(workers)
        case Left(_)        => read.isLeft
    })

  test("a refused value names the newtype and the constraint's reason, and the key it is read under"):
    ConfigReader[Workers].from(setting(Long.box(0L))) match
      case Left(refusal) =>
        val underKey = refusal.withParentPath("workers").withParentPath("pool").getMessage
        assert(refusal.getMessage.contains("Workers"), refusal.getMessage)
        assert(underKey.contains("pool.workers"), underKey)
      case Right(read) => fail(s"0 was read as ${read.toString}")

  test("a value of the wrong type is refused by the base reader, before any constraint"):
    ConfigReader[Workers].from(setting("many")) match
      case Left(_: ConfigDecodingError.WrongType) => ()
      case other                                  => fail(other.toString)

  test("a Pure newtype reads every map key its base reads, unchanged"):
    holds(Prop.forAll(Arbitrary.arbitrary[String]) { raw =>
      ConfigKeyReader[Hostname].fromKey(raw).toOption ==
        ConfigKeyReader[String].fromKey(raw).toOption.map(Hostname.lift.carry)
    })

  test("a constrained newtype reads exactly the map keys its constraint admits"):
    holds(Prop.forAll(anyLong) { raw =>
      val read = ConfigKeyReader[Workers].fromKey(raw.toString)
      Workers.parse(raw) match
        case Right(workers) => read.toOption.contains(workers)
        case Left(_)        => read.left.toOption.exists(_.getMessage.contains("Workers"))
    })

  test("a newtype-keyed map reads each key through the key's newtype"):
    val read = ConfigReader[Map[Hostname, Workers]].from(ConfigFactory.parseString("alpha = 2, beta = 3").root)
    assertEquals(read.map(_.size), Right(2))
    assert(ConfigReader[Map[Workers, Hostname]].from(ConfigFactory.parseString("\"0\" = x").root).isLeft)
