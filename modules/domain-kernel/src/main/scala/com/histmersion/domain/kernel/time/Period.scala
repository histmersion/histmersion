package com.histmersion.domain.kernel.time

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.util.nonempty.NonEmptyVector

final case class Period private (start: Year, end: Year) derives CanEqual

object Period:
  def from(start: Year, end: Year): Either[Problems, Period] =
    if start.follows(end) then Left(NonEmptyVector.one(Problem.EndsBeforeStart(start = start, end = end)))
    else Right(new Period(start = start, end = end))

  enum Problem extends KernelProblem derives CanEqual:
    case EndsBeforeStart(start: Year, end: Year)

    def outcome: Outcome = this match
      case EndsBeforeStart(_, _) => Outcome.Usage
