package com.histmersion.operations.registry

import com.histmersion.api.kernel.problem.{Error, Outcome as WireOutcome, Problem as WireProblem}
import com.histmersion.domain.kernel.problem.{Outcome, Problem, Problems}
import sttp.model.StatusCode

trait Answers:
  def wire(problem: Problem): WireProblem

  final def error(problems: Problems): (StatusCode, Error) =
    val outcome = Answers.outcome(problems)
    (Answers.status(outcome), Error(Answers.wire(outcome), problems.toVector.map(wire)))

object Answers:
  private def bySeverity: Vector[Outcome] = Vector(
    Outcome.Fault,
    Outcome.Unknown,
    Outcome.Unavailable,
    Outcome.Unreachable,
    Outcome.Refused,
    Outcome.Conflict,
    Outcome.NotFound,
    Outcome.Usage
  )

  def outcome(problems: Problems): Outcome =
    val met = problems.toVector.map(_.outcome).toSet
    bySeverity.find(met.contains).getOrElse(Outcome.Fault)

  def status(outcome: Outcome): StatusCode = outcome match
    case Outcome.Usage       => StatusCode.BadRequest
    case Outcome.Refused     => StatusCode.Forbidden
    case Outcome.NotFound    => StatusCode.NotFound
    case Outcome.Conflict    => StatusCode.Conflict
    case Outcome.Fault       => StatusCode.InternalServerError
    case Outcome.Unreachable => StatusCode.BadGateway
    case Outcome.Unavailable => StatusCode.ServiceUnavailable
    case Outcome.Unknown     => StatusCode.GatewayTimeout

  def wire(outcome: Outcome): WireOutcome = outcome match
    case Outcome.Usage       => WireOutcome.Usage
    case Outcome.Refused     => WireOutcome.Refused
    case Outcome.NotFound    => WireOutcome.NotFound
    case Outcome.Conflict    => WireOutcome.Conflict
    case Outcome.Fault       => WireOutcome.Fault
    case Outcome.Unreachable => WireOutcome.Unreachable
    case Outcome.Unavailable => WireOutcome.Unavailable
    case Outcome.Unknown     => WireOutcome.Unknown
