package com.histmersion.domain.personal

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.Origin
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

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
  type Body = Body.T
  object Body extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(note: Id[Note])
    case Changed(note: Id[Note], now: Personal.Time)
    case Unattached(target: Target)

    def outcome: Outcome = this match
      case Missing(_)    => Outcome.NotFound
      case Changed(_, _) => Outcome.Conflict
      case Unattached(_) => Outcome.Usage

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
