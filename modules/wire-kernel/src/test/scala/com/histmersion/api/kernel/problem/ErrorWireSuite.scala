package com.histmersion.api.kernel.problem

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite
import scala.util.Try
import sttp.tapir.{Schema, SchemaType, Validator}

final class ErrorWireSuite extends FunSuite:
  private def taken: Problem =
    Problem(group = Problem.Group("library"), `case` = Problem.Case("Taken"), text = Problem.Text("taken"))

  private def missing: Problem =
    Problem(group = Problem.Group("library"), `case` = Problem.Case("Missing"), text = Problem.Text("missing"))

  private def written: String =
    """{"outcome":"Conflict","problems":[{"group":"library","case":"Taken","text":"taken"},""" +
      """{"group":"library","case":"Missing","text":"missing"}]}"""

  private def minSizes(validator: Validator[?]): List[Int] = validator match
    case Validator.MinSize(size)      => List(size)
    case Validator.All(validators)    => validators.toList.flatMap(minSizes)
    case Validator.Mapped(wrapped, _) => minSizes(wrapped)
    case _                            => Nil

  private def problemsSchema: Schema[?] = summon[KindlingsSchema[Error]].schema.schemaType match
    case SchemaType.SProduct(fields) =>
      fields.find(_.name.name == "problems").map(_.schema).getOrElse(fail("no problems field"))
    case _ => fail("the error's schema is not a product")

  test("the problems are written as a list, in order, and read back"):
    val error = Error(Outcome.Conflict, NonEmptyVector.of(taken, missing))
    assertEquals(writeToString(error), written)
    assertEquals(readFromString[Error](written), error)

  test("an error without problems is refused"):
    assert(Try(readFromString[Error]("""{"outcome":"Fault","problems":[]}""")).isFailure)

  test("the schema says a required array with at least one problem (minItems 1), as the reader does"):
    val problems = problemsSchema
    assert(!problems.isOptional, problems.show)
    problems.schemaType match
      case SchemaType.SArray(_) => ()
      case _                    => fail(problems.show)
    assertEquals(minSizes(problems.validator), List(1))

  test("a problem with no place omits where it is; one that points at fields names them, and says so"):
    val stray = Problem(
      group = Problem.Group("request"),
      `case` = Problem.Case("Undeclared"),
      text = Problem.Text("unknown key 'nope'"),
      at = Vector(Problem.Pointer("/patch/nope"), Problem.Pointer("/tags/0/x"))
    )
    val pointed =
      """{"group":"request","case":"Undeclared","text":"unknown key 'nope'","at":["/patch/nope","/tags/0/x"]}"""
    assertEquals(writeToString(stray), pointed)
    assertEquals(readFromString[Problem](pointed), stray)
    assertEquals(readFromString[Problem]("""{"group":"library","case":"Taken","text":"taken"}"""), taken)
    assertEquals(stray.said, Problem.Text("unknown key 'nope' (at /patch/nope, /tags/0/x)"))
    assertEquals(taken.said, Problem.Text("taken"))

  test("the schema says where a problem is as an optional list of pointers"):
    summon[KindlingsSchema[Problem]].schema.schemaType match
      case SchemaType.SProduct(fields) =>
        val at = fields.find(_.name.name == "at").map(_.schema).getOrElse(fail("no at field"))
        assert(at.isOptional, at.show)
      case _ => fail("the problem's schema is not a product")
