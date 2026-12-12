package com.histmersion.domain.automation.subjects

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Approval(id: Approval.Id, kind: Approval.Kind, subject: Subject, state: Approval.State)
    derives CanEqual

object Approval:
  type Id = Id.T
  object Id extends Newtype[Long, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type State = State.T
  object State extends Newtype[String, Pure]:
    def open: State = State("open")

  def waiting(approvals: Vector[Approval]): Map[Subject, Vector[Approval]] =
    approvals
      .filter(_.state == State.open)
      .sortBy(_.id)
      .groupBy(_.subject)
