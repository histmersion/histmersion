package com.histmersion.operations.registry

import com.histmersion.domain.kernel.problem.Outcome
import munit.FunSuite
import sttp.tapir.{header, path, query, stringBody, DecodeResult}

final class UndecodableSuite extends FunSuite:
  test("a failing input is named as the request names it"):
    assertEquals(Undecodable.Input.of(query[Int]("limit")), Undecodable.Input("limit"))
    assertEquals(Undecodable.Input.of(header[String]("X-Probe")), Undecodable.Input("X-Probe"))
    assertEquals(Undecodable.Input.of(path[Int]("id")), Undecodable.Input("id"))
    assertEquals(Undecodable.Input.of(path[Int]), Undecodable.Input("path"))
    assertEquals(Undecodable.Input.of(stringBody), Undecodable.Input("body"))

  test("every decode failure has its case"):
    assertEquals(Undecodable.Failure.of(DecodeResult.Missing), Undecodable.Failure.Missing)
    assertEquals(Undecodable.Failure.of(DecodeResult.Multiple(List("1", "2"))), Undecodable.Failure.Repeated)
    assertEquals(Undecodable.Failure.of(DecodeResult.Mismatch("a", "b")), Undecodable.Failure.Mismatched)
    assertEquals(
      Undecodable.Failure.of(DecodeResult.Error("x", IllegalArgumentException("x"))),
      Undecodable.Failure.Unreadable
    )
    assertEquals(Undecodable.Failure.of(DecodeResult.InvalidValue(Nil)), Undecodable.Failure.Invalid)

  test("an undecodable request is the caller's mistake"):
    val problems = Undecodable.of(query[Int]("limit"), DecodeResult.Missing)
    assertEquals(problems.toVector.map(_.outcome), Vector(Outcome.Usage))
    assertEquals(
      problems.head,
      Undecodable(input = Undecodable.Input("limit"), failure = Undecodable.Failure.Missing)
    )
