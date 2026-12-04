package com.histmersion.domain.personal

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.Origin
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final case class Bookmark(
    id: Id[Bookmark],
    owner: Personal.Owner,
    target: Target,
    label: Option[Bookmark.Label],
    shown: Option[Target.Label],
    creator: Creator,
    origin: Id[Origin],
    created: Personal.Time,
    updated: Personal.Time
)

object Bookmark:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(bookmark: Id[Bookmark])

    def outcome: Outcome = this match
      case Missing(_) => Outcome.NotFound

  trait Repository:
    def live(owner: Personal.Owner)(using ReadTx): Either[Problems, Vector[Bookmark]]
    def find(owner: Personal.Owner, bookmark: Id[Bookmark])(using ReadTx): Either[Problems, Option[Bookmark]]
    def ofItem(owner: Personal.Owner, item: Target.Item)(using ReadTx): Either[Problems, Option[Bookmark]]
    def insert(bookmark: Bookmark)(using WriteTx): Either[Problems, Bookmark]
    def relabel(bookmark: Bookmark)(using WriteTx): Either[Problems, Bookmark]
    def remove(bookmark: Bookmark, at: Personal.Time)(using WriteTx): Either[Problems, Unit]

  extension (bookmark: Bookmark)
    def relabelled(label: Option[Label], at: Personal.Time): Bookmark =
      bookmark.modify(_.label).setTo(label).modify(_.updated).setTo(at)

  def newestFirst: Ordering[Bookmark] =
    Ordering.by[Bookmark, (Personal.Time, Id[Bookmark])](bookmark => (bookmark.created, bookmark.id)).reverse
