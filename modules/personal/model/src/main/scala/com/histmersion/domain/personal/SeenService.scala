package com.histmersion
package domain.personal

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.database.SharedState

import java.time.Clock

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

  final class InMemory(state: SharedState[Map[Seen.Board, Personal.Time]], clock: Clock) extends SeenService:
    def marks(): Either[Problems, Map[Seen.Board, Personal.Time]] =
      Right(state.get())

    def mark(board: Seen.Board, at: Option[Personal.Time]): Either[Problems, Personal.Time] =
      state.joined {
        val asked = at.getOrElse(Personal.Time.of(clock))
        Right(state.updateAndGet(marks => marks.updated(board, Seen.later(marks.get(board), asked)))(board))
      }
