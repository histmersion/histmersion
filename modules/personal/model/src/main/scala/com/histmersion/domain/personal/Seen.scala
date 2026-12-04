package com.histmersion.domain.personal

import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

object Seen:
  type Board = Board.T
  object Board extends Newtype[String, Pure]

  trait Repository:
    def marks()(using ReadTx): Either[Problems, Map[Board, Personal.Time]]
    def mark(board: Board, at: Personal.Time)(using WriteTx): Either[Problems, Personal.Time]

  def later(kept: Option[Personal.Time], asked: Personal.Time): Personal.Time =
    kept.fold(asked)(seen => Ordering[Personal.Time].max(seen, asked))
