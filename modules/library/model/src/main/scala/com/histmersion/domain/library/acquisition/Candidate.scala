package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.LocalDate
import java.util.Locale

import scala.annotation.tailrec

final case class Candidate(
    id: Candidate.Id,
    goal: Worklist.Goal,
    doi: Candidate.Doi,
    title: Candidate.Title,
    year: Option[Year],
    authors: Vector[Candidate.Author],
    venue: Option[Candidate.Venue],
    abstractText: Option[Candidate.Abstract],
    isOa: Candidate.OpenAccess,
    arxivId: Option[Candidate.Arxiv],
    foundBy: Vector[Candidate.FoundBy],
    state: Candidate.State,
    firstSeen: Worklist.Time,
    lastSeen: Worklist.Time,
    creator: Creator
) derives CanEqual

object Candidate:
  type Id = Id.T
  object Id extends Newtype[Long, Pure]:
    private[acquisition] def following(ids: Vector[Id]): Id = carry(
      ids.map(id => unwrap(id)).maxOption.getOrElse(0L) + 1L
    )

  type Doi = Doi.T
  object Doi extends Newtype[String, Pure]:
    def normalized(doi: Doi): Doi = carry(unwrap(doi).trim.toLowerCase(Locale.ROOT))

  type Title = Title.T
  object Title extends Newtype[String, Pure]
  type Author = Author.T
  object Author extends Newtype[String, Pure]
  type Venue = Venue.T
  object Venue extends Newtype[String, Pure]
  type Abstract = Abstract.T
  object Abstract extends Newtype[String, Pure]:
    def shortened(text: Work.Abstract, chars: Chars): Abstract = carry(unwrap(lift.carried(text)).take(chars.count))
    type Chars = Chars.T
    object Chars extends Newtype[Int, Pure]:
      extension (chars: Chars) private[Abstract] def count: Int = unwrap(chars).max(0)
  type Arxiv = Arxiv.T
  object Arxiv extends Newtype[String, Pure]
  type FoundBy = FoundBy.T
  object FoundBy extends Newtype[String, Pure]:
    def watch(key: WatchKey): FoundBy = carry(key.kind match
      case WatchKind.Query  => s"${key.index} query \"${key.subject}\""
      case WatchKind.Citing => s"${key.index} citing ${key.subject}"
      case WatchKind.Author => s"${key.index} author ${key.subject}")
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def ofSize[A](values: Vector[A]): Count = carry(values.size)

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]:
    def start: Offset = carry(0)
    def normalized(from: Offset): Offset = carry(unwrap(from).max(0))
    def after[A](from: Offset, all: Vector[A]): Vector[A] = all.drop(unwrap(from).max(0))
    def advanced[A](from: Offset, selected: Vector[A]): Offset = carry(unwrap(from).max(0) + selected.size)

  enum OpenAccess derives CanEqual:
    case Open, Closed

  enum State(val wire: State.Wire) derives CanEqual:
    case New extends State(State.Wire("new"))
    case Seen extends State(State.Wire("seen"))
    case Queued extends State(State.Wire("queued"))
    case Dismissed extends State(State.Wire("dismissed"))

  object State:
    def parse(word: Wire): Option[State] = values.find(_.wire == word)
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  enum WatchKind(val wire: WatchKind.Wire) derives CanEqual:
    case Query extends WatchKind(WatchKind.Wire("query"))
    case Citing extends WatchKind(WatchKind.Wire("citing"))
    case Author extends WatchKind(WatchKind.Wire("author"))

  object WatchKind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]:
    def listed: Ordering[Subject] =
      Ordering.fromLessThan((one, other) => before(one = unwrap(one), other = unwrap(other)))

    private def before(one: String, other: String): Boolean =
      @tailrec
      def from(at: Int): Boolean =
        if at >= one.length || at >= other.length then one.length < other.length
        else if one.charAt(at) == other.charAt(at) then from(at + 1)
        else one.codePointAt(at) < other.codePointAt(at)
      from(0)
  type Index = Index.T
  object Index extends Newtype[String, Pure]

  final case class WatchKey(goal: Worklist.Goal, kind: WatchKind, subject: Subject, index: Index) derives CanEqual
  object WatchKey:
    def listed: Ordering[WatchKey] = Ordering.by((key: WatchKey) =>
      (Subject.lift.carried(key.kind.wire), key.subject, Subject.lift.carried(key.index))
    )(using Ordering.Tuple3(using Subject.listed, Subject.listed, Subject.listed))
  final case class Watch(
      key: WatchKey,
      watermark: Option[LocalDate],
      lastRun: Option[Worklist.Time],
      lastError: Option[NonEmptyVector[AcquisitionIssue]],
      lastFound: Count,
      creator: Creator
  ) derives CanEqual

  trait Repository:
    def all(goal: Option[Worklist.Goal])(using ReadTx): Either[Problems, Vector[Candidate]]
    def upsert(candidate: Candidate)(using WriteTx): Either[Problems, Candidate]
    def transition(ids: Vector[Id], state: State)(using WriteTx): Either[Problems, Count]
    def watches(goal: Worklist.Goal)(using ReadTx): Either[Problems, Vector[Watch]]
    def record(watch: Watch)(using WriteTx): Either[Problems, Watch]

  def refreshed(current: Candidate, incoming: Candidate): Candidate =
    current
      .modify(_.lastSeen)
      .setTo(incoming.lastSeen)
      .modify(_.foundBy)
      .setTo((current.foundBy ++ incoming.foundBy).distinct.sortBy(Subject.lift.carried(_))(using Subject.listed))
      .modify(_.abstractText)
      .setTo(current.abstractText.orElse(incoming.abstractText))
      .modify(_.isOa)
      .setTo(if current.isOa == OpenAccess.Open || incoming.isOa == OpenAccess.Open then OpenAccess.Open
      else OpenAccess.Closed)

  def fresh(incoming: Candidate, id: Id, at: Worklist.Time): Candidate =
    incoming
      .modify(_.id)
      .setTo(id)
      .modify(_.doi)
      .setTo(Doi.normalized(incoming.doi))
      .modify(_.state)
      .setTo(State.New)
      .modify(_.firstSeen)
      .setTo(at)
      .modify(_.lastSeen)
      .setTo(at)
      .modify(_.foundBy)
      .setTo(incoming.foundBy.distinct)
