package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.time.LocalDate
import java.util.Locale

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
  object Abstract extends Newtype[String, Pure]
  type Arxiv = Arxiv.T
  object Arxiv extends Newtype[String, Pure]
  type FoundBy = FoundBy.T
  object FoundBy extends Newtype[String, Pure]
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
  object Subject extends Newtype[String, Pure]
  type Index = Index.T
  object Index extends Newtype[String, Pure]

  final case class WatchKey(goal: Worklist.Goal, kind: WatchKind, subject: Subject, index: Index) derives CanEqual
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
      .setTo((current.foundBy ++ incoming.foundBy).distinct.sorted)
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
      .setTo(incoming.foundBy.distinct.sorted)
