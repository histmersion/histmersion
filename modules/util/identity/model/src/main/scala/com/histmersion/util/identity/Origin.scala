package com.histmersion.util.identity

import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Origin(id: Id[Origin], label: Option[Origin.Label], created: Record.Time) derives CanEqual

object Origin:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Unset

    def outcome: Outcome = this match
      case Unset => Outcome.Fault

  trait Repository:
    def here()(using ReadTx): Either[Problems, Option[Origin]]
