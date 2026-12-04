package com.histmersion.domain.personal

import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.problem.Problems
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait SeenService:
  def marks(): Either[Problems, Map[Seen.Board, Personal.Time]]
  def mark(board: Seen.Board, at: Option[Personal.Time]): Either[Problems, Personal.Time]

object SeenService:
  def apply(transactor: Transactor, repository: Seen.Repository, clock: Clock): SeenService =
    Implementation(transactor = transactor, repository = repository, clock = clock)

  final private class Implementation(transactor: Transactor, repository: Seen.Repository, clock: Clock)
      extends SeenService:
    def marks(): Either[Problems, Map[Seen.Board, Personal.Time]] = transactor.read(repository.marks())

    def mark(board: Seen.Board, at: Option[Personal.Time]): Either[Problems, Personal.Time] =
      val asked = at.getOrElse(Personal.Time.of(clock))
      transactor.write(repository.mark(board, asked))

  final class InMemory(state: AtomicReference[Map[Seen.Board, Personal.Time]], clock: Clock) extends SeenService:
    def marks(): Either[Problems, Map[Seen.Board, Personal.Time]] = Right(state.get())

    def mark(board: Seen.Board, at: Option[Personal.Time]): Either[Problems, Personal.Time] =
      val asked = at.getOrElse(Personal.Time.of(clock))
      Right(state.updateAndGet(marks => marks.updated(board, Seen.later(marks.get(board), asked)))(board))
