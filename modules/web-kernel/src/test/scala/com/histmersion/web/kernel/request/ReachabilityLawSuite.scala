package com.histmersion
package web.kernel.request

import api.kernel.ApiKey
import api.kernel.operation.Command

import com.raquo.laminar.api.L.Owner
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class ReachabilityLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val answer: Gen[Fetcher.Answer] = Gen.oneOf(
    Gen.const(Fetcher.Answer.Unreachable),
    for
      status <- Gen.oneOf(200, 204, 400, 403, 404, 409, 500, 503)
      body <- Gen.alphaStr
    yield Fetcher.Answer.Answered(status, body)
  )

  private def observed(answers: Vector[Fetcher.Answer]): Vector[Reachability] =
    val remaining = answers.iterator
    val watched = Reachability.watched(Fetcher.scripted(_ => remaining.next()))
    val owner = new Owner {}
    val seen = Vector.newBuilder[Reachability]
    val watching = watched.state.foreach(seen += _)(using owner)
    val sent = answers.indices.map { index =>
      val sending =
        if index % 2 == 0 then watched.fetcher.send(Call.to(Command.Method.Get).segment("api"))
        else watched.fetcher.open(ApiKey("key"))
      sending.foreach(_ => ())(using owner)
    }
    watching.kill()
    sent.foreach(_.kill())
    seen.result()

  test("any answer, a refusal or a fault included, means the server answers; only no answer is unreachable"):
    assertEquals(Reachability.after(Fetcher.Answer.Answered(500, "")), Reachability.Answering)
    assertEquals(Reachability.after(Fetcher.Answer.Answered(403, "refused")), Reachability.Answering)
    assertEquals(Reachability.after(Fetcher.Answer.Unreachable), Reachability.Unreachable)

  test("before any answer the reach is unknown, and afterwards it is the newest answer's"):
    holds(Prop.forAll(Gen.listOf(answer).map(_.toVector)) { answers =>
      val seen = observed(answers)
      seen.headOption.contains(Reachability.Unknown) &&
      seen.last == answers.lastOption.fold(Reachability.Unknown)(Reachability.after)
    })

  test("the state changes only when the reach does"):
    holds(Prop.forAll(Gen.listOf(answer).map(_.toVector)) { answers =>
      val seen = observed(answers)
      seen.zip(seen.drop(1)).forall((before, after) => before != after)
    })

  test("the watched transport passes every answer on unchanged"):
    holds(Prop.forAll(answer) { expected =>
      val watched = Reachability.watched(Fetcher.scripted(_ => expected))
      val owner = new Owner {}
      val passed = Vector.newBuilder[Fetcher.Answer]
      val sending = watched.fetcher.send(Call.to(Command.Method.Get)).foreach(passed += _)(using owner)
      sending.kill()
      passed.result() == Vector(expected)
    })
