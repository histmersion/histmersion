package com.histmersion.domain.kernel.problem

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Fault(failure: Fault.Failure, detail: Option[Fault.Detail]) extends Problem derives CanEqual:
  def outcome: Outcome = Outcome.Fault

object Fault:
  type Failure = Failure.T
  object Failure extends Newtype[String, Pure]

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]
