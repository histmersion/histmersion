package com.histmersion.domain.personal

import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale

object Seen:
  type Board = Board.T
  object Board extends Newtype[String, Pure]:
    extension (board: Board) def normalised: Board = carry(unwrap(board).trim.toLowerCase(Locale.ROOT))

  enum Window(val board: Board) derives CanEqual:
    case Goals extends Window(Board("goals"))
    case Tasks extends Window(Board("tasks"))
    case Approvals extends Window(Board("approvals"))
    case Acquire extends Window(Board("acquire"))
    case Log extends Window(Board("log"))

  object Window:
    def of(asked: Board): Either[Problems, Window] =
      values.find(_.board == asked.normalised).toRight(NonEmptyVector.one(Problem.UnknownBoard(asked)))

  final case class Marked(window: Window, seen: Option[Personal.Time])

  def marked(marks: Map[Board, Personal.Time]): Vector[Marked] =
    Window.values.toVector.map(window => Marked(window = window, seen = marks.get(window.board)))

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownBoard(asked: Board)

    def outcome: Outcome = Outcome.Usage

  trait Repository:
    def marks()(using ReadTx): Either[Problems, Map[Board, Personal.Time]]
    def mark(board: Board, at: Personal.Time)(using WriteTx): Either[Problems, Personal.Time]

  def later(kept: Option[Personal.Time], asked: Personal.Time): Personal.Time =
    kept.fold(asked)(seen => Ordering[Personal.Time].max(seen, asked))
