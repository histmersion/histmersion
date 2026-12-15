package com.histmersion
package util.database

import domain.kernel.problem.{Fault, Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import java.util.Locale

import scala.annotation.tailrec

type Statement = Statement.T

object Statement extends Newtype[String, Pure]:
  type Asked = Asked.T
  object Asked extends Newtype[String, Pure]:
    private[database] def of(text: String): Asked = carry(text)
    private[database] def text(asked: Asked): String = unwrap(asked)

  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    private[database] def of(text: String): Word = carry(text)
    private[database] def text(word: Word): String = unwrap(word)

  type Timeout = Timeout.T
  object Timeout extends Newtype[Int, Positive]:
    private[database] def millis(timeout: Timeout): Int = unwrap(timeout)

  type Rows = Rows.T
  object Rows extends Newtype[Int, Positive]:
    private[database] def count(rows: Rows): Int = unwrap(rows)

  type CellChars = CellChars.T
  object CellChars extends Newtype[Int, Positive]:
    private[database] def count(chars: CellChars): Int = unwrap(chars)

  final case class Limits(timeout: Timeout, rows: Rows, cellChars: CellChars)

  type Column = Column.T
  object Column extends Newtype[String, Pure]:
    private[database] def of(text: String): Column = carry(text)

  type Cell = Cell.T
  object Cell extends Newtype[String, Pure]:
    private[database] def of(text: String): Cell = carry(text)

  enum Completeness derives CanEqual:
    case Complete, Truncated

  final case class Result(columns: Vector[Column], rows: Vector[Vector[Option[Cell]]], completeness: Completeness)

  trait Reader:
    def run(statement: Statement): Either[Problems, Result]
    def relations(): Either[Problems, Vector[Schema.Relation]]

  type Sentence = Sentence.T
  object Sentence extends Newtype[String, Pure]:
    private[database] def of(text: String): Sentence = carry(text)
    private[database] def flattened(sentence: Sentence): Sentence = carry(unwrap(sentence).replace('\n', ' '))

  enum Problem extends KernelProblem derives CanEqual:
    case Empty
    case Several(count: Int)
    case Controls(word: Word)
    case Failed(fault: Fault)
    case Unrecorded

    def outcome: Outcome = this match
      case Several(_)                                   => Outcome.Refused
      case Empty | Controls(_) | Failed(_) | Unrecorded => Outcome.Usage

    def sentence: Sentence = this match
      case Empty      => Sentence.of("sql is required")
      case Several(_) => Sentence.of("a query runs exactly one statement: drop the ';'-separated batch and ask again")
      case Controls(word) =>
        Sentence.of(s"unknown query statement '${Word.text(word)}' (one of: SELECT, WITH)")
      case Failed(fault) =>
        Sentence.flattened(fault.detail.fold(Sentence.lift.carried(fault.failure))(Sentence.lift.carried(_)))
      case Unrecorded => Sentence.of("no answer is recorded for this statement")

  def single(asked: Asked): Either[Problems, Statement] =
    val text = Asked.text(asked)
    beginnings(text) match
      case Vector()      => Left(NonEmptyVector.one(Problem.Empty))
      case Vector(begin) =>
        val word = text.drop(begin).takeWhile(_.isLetter).toUpperCase(Locale.ROOT)
        if controls.contains(word) then Left(NonEmptyVector.one(Problem.Controls(Word.of(word))))
        else Right(carry(text))
      case several => Left(NonEmptyVector.one(Problem.Several(several.length)))

  private[database] def text(statement: Statement): String = unwrap(statement)

  private def controls: Set[String] =
    Set(
      "SET",
      "RESET",
      "BEGIN",
      "START",
      "COMMIT",
      "ROLLBACK",
      "ABORT",
      "END",
      "SAVEPOINT",
      "RELEASE",
      "DISCARD",
      "DO",
      "CALL",
      "PREPARE",
      "EXECUTE",
      "DEALLOCATE",
      "LISTEN",
      "NOTIFY",
      "UNLISTEN",
      "LOCK",
      "VACUUM",
      "CHECKPOINT"
    )

  private enum Mode:
    case Plain
    case Line
    case Block(depth: Int)
    case Quoted(quote: Char)
    case Dollar(tag: String)

  private def beginnings(text: String): Vector[Int] = scan(text, at = 0, Mode.Plain, began = None, found = Vector.empty)

  @tailrec private def scan(text: String, at: Int, mode: Mode, began: Option[Int], found: Vector[Int]): Vector[Int] =
    if at >= text.length then found ++ began
    else
      val char = text.charAt(at)
      val following = if at + 1 < text.length then text.charAt(at + 1) else ' '
      def opened = began.orElse(Some(at))
      mode match
        case Mode.Plain =>
          if char == '-' && following == '-' then scan(text, at + 2, Mode.Line, began, found)
          else if char == '/' && following == '*' then scan(text, at + 2, Mode.Block(1), began, found)
          else if char == '\'' || char == '"' then scan(text, at + 1, Mode.Quoted(char), opened, found)
          else if char == '$' then
            dollarTag(text, at) match
              case Some(tag) => scan(text, at + tag.length, Mode.Dollar(tag), opened, found)
              case None      => scan(text, at + 1, Mode.Plain, opened, found)
          else if char == ';' then scan(text, at + 1, Mode.Plain, began = None, found ++ began)
          else if char.isWhitespace then scan(text, at + 1, Mode.Plain, began, found)
          else scan(text, at + 1, Mode.Plain, opened, found)
        case Mode.Line =>
          scan(text, at + 1, if char == '\n' then Mode.Plain else Mode.Line, began, found)
        case Mode.Block(depth) =>
          if char == '*' && following == '/' then
            scan(text, at + 2, if depth == 1 then Mode.Plain else Mode.Block(depth - 1), began, found)
          else if char == '/' && following == '*' then scan(text, at + 2, Mode.Block(depth + 1), began, found)
          else scan(text, at + 1, mode, began, found)
        case Mode.Quoted(quote) =>
          if char == quote && following == quote then scan(text, at + 2, mode, began, found)
          else if char == quote then scan(text, at + 1, Mode.Plain, began, found)
          else scan(text, at + 1, mode, began, found)
        case Mode.Dollar(tag) =>
          if text.startsWith(tag, at) then scan(text, at + tag.length, Mode.Plain, began, found)
          else scan(text, at + 1, mode, began, found)

  private def dollarTag(text: String, at: Int): Option[String] =
    val close = text.indexOf('$', at + 1)
    Option
      .when(close > at)(text.substring(at + 1, close))
      .filter(tag =>
        tag.isEmpty || (tag.head.isLetter || tag.head == '_') && tag.forall(c => c.isLetterOrDigit || c == '_')
      )
      .map(tag => s"$$$tag$$")
