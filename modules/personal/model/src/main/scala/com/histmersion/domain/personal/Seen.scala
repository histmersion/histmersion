package com.histmersion
package domain.personal

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.annotation.tailrec

object Seen:
  type Board = Board.T
  object Board extends Newtype[String, Pure]:
    extension (board: Board) def normalised: Board = carry(unwrap(board).trim.toLowerCase(Locale.ROOT))

  enum Shown derives CanEqual:
    case Counted, Uncounted

  enum Window(val board: Board, val shown: Shown) derives CanEqual:
    case Goals extends Window(Board("goals"), Shown.Uncounted)
    case Tasks extends Window(Board("tasks"), Shown.Counted)
    case Approvals extends Window(Board("approvals"), Shown.Counted)
    case Acquire extends Window(Board("acquire"), Shown.Counted)
    case Log extends Window(Board("log"), Shown.Uncounted)

  object Window:
    def of(asked: Board): Either[Problems, Window] =
      values.find(_.board == asked.normalised).toRight(NonEmptyVector.one(Problem.UnknownBoard(asked)))

  final case class Marked(window: Window, seen: Option[Personal.Time])

  def marked(marks: Map[Board, Personal.Time]): Vector[Marked] =
    Window.values.toVector.map(window => Marked(window = window, seen = marks.get(window.board)))

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  final case class Tally(count: Count, latest: Option[Personal.Time])

  trait Tallies:
    def tally(window: Window): Either[Problems, Tally]

  enum Freshness derives CanEqual:
    case Fresh, Read

  final case class Counter(
      window: Window,
      count: Option[Count],
      latest: Option[Personal.Time],
      seen: Option[Personal.Time],
      freshness: Freshness
  )

  def counter(marked: Marked, tally: Tally): Counter =
    Counter(
      window = marked.window,
      count = Option.when(marked.window.shown == Shown.Counted)(tally.count),
      latest = tally.latest,
      seen = marked.seen,
      freshness =
        if tally.latest.exists(latest => marked.seen.forall(seen => Ordering[Personal.Time].gt(latest, seen))) then
          Freshness.Fresh
        else Freshness.Read
    )

  def counted(marks: Map[Board, Personal.Time], tallies: Tallies): Either[Problems, Vector[Counter]] =
    @tailrec def loop(rest: List[Marked], found: Vector[Counter]): Either[Problems, Vector[Counter]] = rest match
      case Nil            => Right(found)
      case marked :: more =>
        tallies.tally(marked.window) match
          case Left(problems) => Left(problems)
          case Right(tally)   => loop(more, found :+ counter(marked, tally))
    loop(marked(marks).toList, Vector.empty)

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownBoard(asked: Board)

    def outcome: Outcome = Outcome.Usage

  trait Repository:
    def marks()(using ReadTx): Either[Problems, Map[Board, Personal.Time]]
    def mark(board: Board, at: Personal.Time)(using WriteTx): Either[Problems, Personal.Time]

  def later(kept: Option[Personal.Time], asked: Personal.Time): Personal.Time =
    kept.fold(asked)(seen => Ordering[Personal.Time].max(seen, asked))
