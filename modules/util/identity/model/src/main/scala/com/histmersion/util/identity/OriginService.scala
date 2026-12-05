package com.histmersion.util.identity

import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector

trait OriginService:
  def here(): Either[Problems, Origin]

object OriginService:
  def apply(transactor: Transactor, repository: Origin.Repository): OriginService =
    Implementation(transactor = transactor, repository = repository)

  private def set(found: Option[Origin]): Either[Problems, Origin] =
    found.toRight(NonEmptyVector.one(Origin.Problem.Unset))

  final private class Implementation(transactor: Transactor, repository: Origin.Repository) extends OriginService:
    def here(): Either[Problems, Origin] = transactor.read(repository.here()).flatMap(set)

  final class InMemory(origin: Option[Origin]) extends OriginService:
    def here(): Either[Problems, Origin] = set(origin)
