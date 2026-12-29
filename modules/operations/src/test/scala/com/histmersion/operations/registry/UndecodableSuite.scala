package com.histmersion
package operations.registry

import domain.kernel.problem.Outcome

import munit.FunSuite
import sttp.capabilities.StreamMaxLengthExceededException
import sttp.tapir.{header, path, query, queryParams, stringBody, DecodeResult, ValidationError, Validator}
import sttp.tapir.DecodeResult.Error.{JsonDecodeException, JsonError}

final class UndecodableSuite extends FunSuite:
  private def none: Option[Undecodable.Sent] = None

  test("a failing input is named as the request names it"):
    assertEquals(Undecodable.Input.of(query[Int]("limit")), Undecodable.Input("limit"))
    assertEquals(Undecodable.Input.of(header[String]("X-Probe")), Undecodable.Input("X-Probe"))
    assertEquals(Undecodable.Input.of(path[Int]("id")), Undecodable.Input("id"))
    assertEquals(Undecodable.Input.of(path[Int]), Undecodable.Input("path"))
    assertEquals(Undecodable.Input.of(stringBody), Undecodable.Input("body"))

  test("a missing, repeated or unreadable input keeps what was sent"):
    assertEquals(Undecodable.Failure.of(DecodeResult.Missing, none).toVector, Vector(Undecodable.Failure.Missing))
    assertEquals(
      Undecodable.Failure.of(DecodeResult.Multiple(List("1", "2")), none).toVector,
      Vector(Undecodable.Failure.Repeated(Undecodable.Sent("1, 2")))
    )
    assertEquals(
      Undecodable.Failure.of(DecodeResult.Error("many", NumberFormatException("many")), none).toVector,
      Vector(Undecodable.Failure.Unreadable(Undecodable.Sent("many")))
    )

  test("a word outside the input's vocabulary is unknown, with the words it takes"):
    assertEquals(
      Undecodable.Failure.of(DecodeResult.Mismatch("all, opened, read", "bogus"), none).toVector,
      Vector(
        Undecodable.Failure.Unknown(
          sent = Undecodable.Sent("bogus"),
          known = Vector(Undecodable.Sent("all, opened, read"))
        )
      )
    )
    val enumeration = Validator.enumeration(List("owner", "agents"))
    assertEquals(
      Undecodable.Failure
        .of(DecodeResult.InvalidValue(List(ValidationError(enumeration, "bogus"))), Some(Undecodable.Sent("bogus")))
        .toVector,
      Vector(
        Undecodable.Failure.Unknown(
          sent = Undecodable.Sent("bogus"),
          known = Vector(Undecodable.Sent("owner"), Undecodable.Sent("agents"))
        )
      )
    )

  test("a value outside its bounds names the bound, every broken rule kept"):
    val errors = List(ValidationError(Validator.min(1), 0), ValidationError(Validator.max(9), 0))
    assertEquals(
      Undecodable.Failure.of(DecodeResult.InvalidValue(errors), Some(Undecodable.Sent("0"))).toVector,
      Vector(
        Undecodable.Failure.Below(sent = Undecodable.Sent("0"), least = Undecodable.Sent("1")),
        Undecodable.Failure.Above(sent = Undecodable.Sent("0"), greatest = Undecodable.Sent("9"))
      )
    )
    assertEquals(
      Undecodable.Failure.of(DecodeResult.Error("", StreamMaxLengthExceededException(10)), none).toVector,
      Vector(Undecodable.Failure.Above(sent = Undecodable.Sent("more"), greatest = Undecodable.Sent("10")))
    )

  test("a body that is no JSON reports what the reader met"):
    val broken = JsonDecodeException(List(JsonError("unexpected end of input", Nil)), IllegalStateException("{"))
    assertEquals(
      Undecodable.Failure.of(DecodeResult.Error("{", broken), none).toVector,
      Vector(Undecodable.Failure.Unparsable(Undecodable.Reported("unexpected end of input")))
    )

  test("a query parameter an operation does not take is refused, naming it and the ones it takes"):
    val declared = Undecodable.Parameters.of(
      Vector(
        query[Option[Int]]("limit")
          .and(query[Option[String]]("q"))
          .map((limit, q) => q.toVector ++ limit.map(_.toString))(_ => (None, None)),
        path[String]("id").and(header[Option[String]]("X-Probe"))
      )
    )
    val known = Vector(Undecodable.Sent("limit"), Undecodable.Sent("q"))
    assertEquals(Undecodable.Parameters.refused(declared, Vector("q", "limit", "q")), None)
    assertEquals(Undecodable.Parameters.refused(declared, Vector.empty), None)
    assertEquals(
      Undecodable.Parameters.refused(declared, Vector("q", "statu", "statu", "goal")).map(_.toVector),
      Some(
        Vector(
          Undecodable(input = Undecodable.Input("statu"), failure = Undecodable.Failure.Unasked(known)),
          Undecodable(input = Undecodable.Input("goal"), failure = Undecodable.Failure.Unasked(known))
        )
      )
    )
    val bare = Undecodable.Parameters.of(Vector(path[String]("id")))
    assertEquals(
      Undecodable.Parameters.refused(bare, Vector("x")).map(_.toVector),
      Some(Vector(Undecodable(input = Undecodable.Input("x"), failure = Undecodable.Failure.Unasked(Vector.empty))))
    )
    val open = Undecodable.Parameters.of(Vector(path[String]("id").and(queryParams)))
    assertEquals(Undecodable.Parameters.refused(open, Vector("anything")), None)

  test("an undecodable request is the caller's mistake"):
    val problem = Undecodable(input = Undecodable.Input("limit"), failure = Undecodable.Failure.Missing)
    assertEquals(problem.outcome, Outcome.Usage)
