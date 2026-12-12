package com.histmersion.domain.personal

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.Origin
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive
import io.github.iltotore.iron.constraint.string.Match

final case class Note(
    id: Id[Note],
    owner: Personal.Owner,
    target: Target,
    body: Note.Body,
    shown: Option[Target.Label],
    creator: Creator,
    origin: Id[Origin],
    created: Personal.Time,
    updated: Personal.Time
)

object Note:
  type BodyRule = Match["(?s).*\\S"]

  type Body = Body.T
  object Body extends Newtype[String, BodyRule]

  type Length = Length.T
  object Length extends Newtype[Int, Positive]:
    extension (longest: Length) private[personal] def admits(characters: Int): Boolean = characters <= unwrap(longest)

  type Written = Written.T
  object Written extends Newtype[String, Pure]:
    extension (written: Written)
      def tidied(longest: Length): Either[Problems, Body] =
        val text = unwrap(written).replace("\r\n", "\n").stripTrailing
        if text.trim.isEmpty then Left(NonEmptyVector.one(Problem.Blank))
        else if !longest.admits(text.length) then Left(NonEmptyVector.one(Problem.TooLong(longest)))
        else Body.lift.parsed(carry(text)).left.map(_ => NonEmptyVector.one(Problem.Blank))

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(note: Id[Note])
    case Changed(note: Id[Note], now: Personal.Time)
    case Unattached(shape: Target.Shape)
    case Blank
    case TooLong(longest: Length)

    def outcome: Outcome = this match
      case Missing(_)    => Outcome.NotFound
      case Changed(_, _) => Outcome.Conflict
      case Unattached(_) => Outcome.Usage
      case Blank         => Outcome.Usage
      case TooLong(_)    => Outcome.Usage

  trait Repository:
    def live(owner: Personal.Owner)(using ReadTx): Either[Problems, Vector[Note]]
    def find(owner: Personal.Owner, note: Id[Note])(using ReadTx): Either[Problems, Option[Note]]
    def insert(note: Note)(using WriteTx): Either[Problems, Note]
    def edit(note: Note, read: Personal.Time)(using WriteTx): Either[Problems, Note]
    def remove(note: Note, at: Personal.Time)(using WriteTx): Either[Problems, Unit]

  extension (note: Note)
    def edited(body: Body, at: Personal.Time): Note = note.modify(_.body).setTo(body).modify(_.updated).setTo(at)

  def latestFirst: Ordering[Note] =
    Ordering.by[Note, (Personal.Time, Id[Note])](note => (note.updated, note.id)).reverse
