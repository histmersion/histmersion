package com.histmersion
package util.identity

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Origin(id: Id[Origin], label: Option[Origin.Label], created: Record.Time) derives CanEqual

object Origin:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Unset, ConcurrentLabel

    def outcome: Outcome = this match
      case Unset           => Outcome.Fault
      case ConcurrentLabel => Outcome.Conflict

  trait Repository:
    def here()(using ReadTx): Either[Problems, Option[Origin]]
    def label(expected: Option[Label], label: Option[Label])(using WriteTx): Either[Problems, Option[Origin]]
