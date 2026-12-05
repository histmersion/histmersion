package com.histmersion.operations.registry

import com.histmersion.api.kernel.problem.{Outcome as WireOutcome, Problem as WireProblem}
import com.histmersion.domain.kernel.problem.{Outcome, Problem}
import com.histmersion.util.nonempty.NonEmptyVector
import munit.FunSuite
import sttp.model.StatusCode

final class AnswersSuite extends FunSuite:
  private enum Probe extends Problem derives CanEqual:
    case Missing, Taken, Broken

    def outcome: Outcome = this match
      case Missing => Outcome.NotFound
      case Taken   => Outcome.Conflict
      case Broken  => Outcome.Fault

  private val answers = new Answers:
    def wire(problem: Problem): WireProblem =
      WireProblem(WireProblem.Group("probe"), caseOf(problem), WireProblem.Text("a probe"))

  private def caseOf(problem: Problem): WireProblem.Case = problem match
    case Probe.Missing => WireProblem.Case("Missing")
    case Probe.Taken   => WireProblem.Case("Taken")
    case _             => WireProblem.Case("Broken")

  test("every outcome has a status of its own, so a client reads the outcome back from the status"):
    val statuses = Outcome.values.toVector.map(Answers.status)
    assertEquals(statuses.distinct.length, Outcome.values.length)
    assertEquals(Answers.status(Outcome.Usage), StatusCode.BadRequest)
    assertEquals(Answers.status(Outcome.Unknown), StatusCode.GatewayTimeout)

  test("the wire outcome has the domain outcome's name"):
    assertEquals(Outcome.values.toVector.map(Answers.wire(_).toString), Outcome.values.toVector.map(_.toString))
    assertEquals(Answers.wire(Outcome.Refused), WireOutcome.Refused)

  test("the most severe outcome among the problems decides the answer"):
    assertEquals(Answers.outcome(NonEmptyVector.one(Probe.Missing)), Outcome.NotFound)
    assertEquals(Answers.outcome(NonEmptyVector.of(Probe.Missing, Probe.Taken)), Outcome.Conflict)
    assertEquals(Answers.outcome(NonEmptyVector.of(Probe.Taken, Probe.Broken, Probe.Missing)), Outcome.Fault)

  test("an error keeps every problem, in order"):
    val (status, error) = answers.error(NonEmptyVector.of(Probe.Taken, Probe.Missing))
    assertEquals(status, StatusCode.Conflict)
    assertEquals(error.outcome, WireOutcome.Conflict)
    assertEquals(error.problems.toVector.map(_.`case`), Vector(WireProblem.Case("Taken"), WireProblem.Case("Missing")))
