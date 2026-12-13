package com.histmersion
package kernel.boundary.cli

import kernel.boundary.cli.Arguments.{Label, Limit}
import kernel.boundary.cli.NewtypeCli.{spelled, given}

import munit.FunSuite
import org.rogach.scallop.{stringConverter, ValueConverter}
import org.scalacheck.{Arbitrary, Prop, Test}

final class NewtypeCliLawSuite extends FunSuite:
  test("the CLI boundary retains a long newtype's exact number"):
    import NewtypeCli.number
    assertEquals(Arguments.Limit(1700000000123L).number, 1700000000123L)

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  private def arguments(raw: String): List[(String, List[String])] = List(("label", List(raw)))

  test("a Pure newtype's argument reads as its base does, wrapped"):
    val converter = summon[ValueConverter[Label]]
    holds(Prop.forAll(Arbitrary.arbitrary[String]) { raw =>
      converter.parse(arguments(raw)) == Right(Label.parse(raw).toOption)
    })

  test("a newtype over a string is spelled as its base"):
    holds(Prop.forAll(Arbitrary.arbitrary[String]) { raw =>
      Label.parse(raw).toOption.map(_.spelled) == Some(raw)
    })

  test("a missing argument stays missing"):
    assertEquals(summon[ValueConverter[Label]].parse(Nil), Right(None))

  test("the argument's type is its base's"):
    assertEquals(summon[ValueConverter[Label]].argType, stringConverter.argType)

  test("a constrained newtype has no argument converter: the CLI only carries values"):
    assert(compileErrors("summon[ValueConverter[Limit]]").nonEmpty)
    assert(Limit.parse(5L).isRight)
