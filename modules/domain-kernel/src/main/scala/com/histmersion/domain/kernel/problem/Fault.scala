package com.histmersion
package domain.kernel.problem

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Fault(failure: Fault.Failure, detail: Option[Fault.Detail], trace: Fault.Trace = Fault.Trace.none)
    extends Problem derives CanEqual:
  def outcome: Outcome = Outcome.Fault

object Fault:
  type Failure = Failure.T
  object Failure extends Newtype[String, Pure]

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]

  type Trace = Trace.T
  object Trace extends Newtype[String, Pure]:
    def none: Trace = Trace("")
