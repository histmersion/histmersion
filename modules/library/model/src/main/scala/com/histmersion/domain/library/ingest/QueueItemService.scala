package com.histmersion
package domain.library.ingest

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.problem.Problems
import util.database.SharedState
import util.nonempty.NonEmptyVector

private[histmersion] trait QueueItemService:
  def check(item: Ingest.Item): Either[Problems, Unit]

object QueueItemService:
  final case class Entry(list: Ingest.State, status: Ingest.State)

  trait Repository:
    def find(item: Ingest.Item)(using ReadTx): Either[Problems, Option[Entry]]

  def apply(transactor: Transactor, repository: Repository): QueueItemService = Implementation(transactor, repository)

  private def checked(item: Ingest.Item, entry: Option[Entry]): Either[Problems, Unit] = entry match
    case Some(found) if found.list != Ingest.State("acquire") =>
      Left(NonEmptyVector.one(Ingest.Problem.WrongItem(item, state = found.list, wanted = Ingest.State("acquire"))))
    case Some(found) if found.status != Ingest.State("open") =>
      Left(NonEmptyVector.one(Ingest.Problem.WrongItem(item, state = found.status, wanted = Ingest.State("open"))))
    case Some(_) => Right(())
    case None    => Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item)))

  final private class Implementation(transactor: Transactor, repository: Repository) extends QueueItemService:
    def check(item: Ingest.Item): Either[Problems, Unit] =
      transactor.read(repository.find(item)).flatMap(checked(item, _))

  final class InMemory(state: SharedState[Map[Ingest.Item, Entry]]) extends QueueItemService:
    def check(item: Ingest.Item): Either[Problems, Unit] =
      checked(item, state.get().get(item))
