package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import kernel.Newtype
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.time.temporal.ChronoUnit
import java.util.Locale

import scala.util.Try

object Worklist:
  type Id = Id.T
  object Id extends Newtype[Int, Pure]:
    private[acquisition] def following(ids: Vector[Id]): Id = carry(
      ids.map(id => unwrap(id)).maxOption.getOrElse(0) + 1
    )

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def browser(work: Work, doi: Work.Doi, citekey: Citekey): Text =
      def written[A, C](value: A)(using lift: Newtype.Lift[A, String, C]): String =
        Work.Written.lift.carried(value).text
      val who =
        work.authors.headOption.map(author => written(author) + (if work.authors.size > 1 then " et al." else ""))
      val head = (who.toVector ++ work.year.map(year => s"(${year.rawValue.toString})")).mkString(" ")
      val title = work.title.map(written(_).trim).filter(_.nonEmpty).getOrElse(written(doi))
      val oa = work.oaStatus
        .map(written(_).trim.toLowerCase(Locale.ROOT))
        .filter(_.nonEmpty)
        .fold("open access")(status => s"$status open access")
      val at = work.oaUrl
        .map(written(_).trim)
        .filter(url => url.nonEmpty && !url.toLowerCase(Locale.ROOT).contains(written(doi)))
        .fold("")(url => s" at $url")
      carry(
        s"${if head.isEmpty then "" else s"$head. "}$title. https://doi.org/${written(doi)} — $oa$at, but no script may download it: download it in the browser, then histmersion ingest <file> --citekey ${written(citekey)}"
      )

    def identifier(text: Text): Verdict.Identifier =
      val named = "(?i)(10\\.\\d{4,9}/[^\\s<>]+|arxiv[:/ ]+(?:\\d{4}\\.\\d{4,5}|[a-z-]+/\\d{7}))".r
      if named.findFirstIn(unwrap(text)).isDefined then Verdict.Identifier.Named else Verdict.Identifier.Missing

    def checked(text: Text): Either[Problems, Text] =
      Either.cond(unwrap(text).trim.nonEmpty, text, NonEmptyVector.one(Problem.BlankText))

  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]:
    def normalized(topic: Topic): Option[Topic] = Option(unwrap(topic).trim).filter(_.nonEmpty).map(carry)

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]:
    def normalized(reason: Reason): Option[Reason] = Option(unwrap(reason).trim).filter(_.nonEmpty).map(carry)

  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]:
    def normalized(goal: Goal): Option[Goal] = Option(unwrap(goal).trim).filter(_.nonEmpty).map(carry)

  type Job = Job.T
  object Job extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))
    def parsed(text: Written): Option[Time] =
      Try(Instant.parse(Written.text(text))).toOption.map(at => carry(at.truncatedTo(ChronoUnit.MICROS)))
    type Written = Written.T
    object Written extends Newtype[String, Pure]:
      private[Time] def text(value: Written): String = unwrap(value)

    private[acquisition] def plus(at: Time, duration: Duration): Time = carry(unwrap(at).plus(duration))
    private[acquisition] def due(at: Time, now: Time): Boolean = !unwrap(at).isAfter(unwrap(now))
    private[acquisition] def dayStart(at: Time): Time = carry(
      unwrap(at).atZone(ZoneOffset.UTC).toLocalDate.atStartOfDay(ZoneOffset.UTC).toInstant
    )

  enum Status(val wire: Status.Wire) derives CanEqual:
    case Open extends Status(Status.Wire("open"))
    case Done extends Status(Status.Wire("done"))
    case Note extends Status(Status.Wire("note"))

  object Status:
    def parse(word: Wire): Option[Status] = values.find(_.wire == Wire.normalized(word))
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[Status] def normalized(word: Wire): Wire = carry(unwrap(word).trim.toLowerCase(Locale.ROOT))

  enum Actor(val wire: Actor.Wire) derives CanEqual:
    case Person extends Actor(Actor.Wire("person"))
    case Agents extends Actor(Actor.Wire("agents"))

  object Actor:
    def parse(word: Wire): Option[Actor] = values.find(_.wire == word)
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  enum Scope derives CanEqual:
    case Open, All

  final case class Window(scope: Scope, size: Paging.Size, before: Option[Id])

  final case class Page(items: Vector[Item], older: Option[Id])

  object Page:
    def of(window: Window, items: Vector[Item]): Page =
      val newestFirst = items
        .filter(item => window.scope == Scope.All || item.status == Status.Open)
        .filter(item => window.before.forall(before => Ordering[Id].lt(item.id, before)))
        .sortBy(_.id)(using Ordering[Id].reverse)
      val kept = window.size.first(newestFirst)
      Page(kept.sortBy(_.id), Option.when(newestFirst.size > kept.size)(kept.lastOption.map(_.id)).flatten)

  enum Field derives CanEqual:
    case Status, Actor, CandidateState, Who, Kind

  enum Problem extends KernelProblem derives CanEqual:
    case Unknown(field: Field)
    case BlankText
    case MissingDoi(doi: Work.Doi)
    case Missing(id: Id)
    case NotOpen(id: Id)
    case Unavailable
    case IncompleteState

    def outcome: Outcome = this match
      case Unknown(_)                    => Outcome.Usage
      case BlankText                     => Outcome.Usage
      case MissingDoi(_)                 => Outcome.Usage
      case Missing(_)                    => Outcome.NotFound
      case NotOpen(_)                    => Outcome.Conflict
      case Unavailable | IncompleteState => Outcome.Unavailable

  final case class Item(
      id: Id,
      text: Text,
      topic: Option[Topic],
      status: Status,
      reason: Option[Reason],
      created: Time,
      done: Option[Time],
      goal: Option[Goal],
      createdBy: Option[Job],
      closedBy: Option[Job],
      creator: Creator,
      actor: Option[Actor]
  ) derives CanEqual

  final case class Added(
      text: Text,
      topic: Option[Topic],
      status: Status,
      reason: Option[Reason],
      created: Option[Time],
      goal: Option[Goal],
      job: Option[Job],
      creator: Creator
  )

  enum Arrival derives CanEqual:
    case Added, Existing

  final case class Acquired(item: Item, arrival: Arrival) derives CanEqual

  def naming(items: Vector[Item], doi: Work.Doi): Option[Item] =
    items
      .filter(_.status != Status.Note)
      .sortBy(_.id)
      .find(item => Work.Doi.within(Work.Written.lift.carried(item.text)).contains(doi))

  def acquiring(doi: Work.Doi, added: Added): Either[Problems, Added] =
    checked(added).flatMap(value =>
      Either.cond(
        value.status != Status.Note && Work.Doi.within(Work.Written.lift.carried(value.text)).contains(doi),
        value,
        NonEmptyVector.one(Problem.MissingDoi(doi))
      )
    )

  final case class Edit(
      status: Option[Status],
      text: Option[Text],
      topic: Option[Topic],
      reason: Option[Reason],
      goal: Option[Goal],
      closedBy: Option[Job],
      actor: Option[Actor]
  )

  trait Repository:
    def acquiring(doi: Work.Doi)(using WriteTx): Either[Problems, Unit]
    def list(scope: Scope)(using ReadTx): Either[Problems, Vector[Item]]
    def page(window: Window)(using ReadTx): Either[Problems, Page]
    def find(id: Id)(using ReadTx): Either[Problems, Option[Item]]
    def locked(id: Id)(using WriteTx): Either[Problems, Option[Item]]
    def insert(added: Added, at: Time)(using WriteTx): Either[Problems, Item]
    def transition(item: Item)(using WriteTx): Either[Problems, Item]
    def remove(id: Id)(using WriteTx): Either[Problems, Unit]

  def missing(id: Id): Problems = NonEmptyVector.one(Problem.Missing(id))

  def queuedBy(requested: Creator): Creator = requested match
    case Creator.Unattributed(surface) => Creator.Manual(Creator.Part.Known(surface))
    case Creator.Manual(_) | Creator.Automated(_, _, _, _) | Creator.Unknown(_) => requested

  def checked(added: Added): Either[Problems, Added] =
    Text
      .checked(added.text)
      .map(_ =>
        added
          .modify(_.topic)
          .setTo(added.topic.flatMap(Topic.normalized))
          .modify(_.goal)
          .setTo(added.goal.flatMap(Goal.normalized))
      )

  def made(id: Id, added: Added, at: Time): Item = Item(
    id = id,
    text = added.text,
    topic = added.topic,
    status = added.status,
    reason = added.reason,
    created = added.created.getOrElse(at),
    done = Option.when(added.status == Status.Done)(at),
    goal = added.goal,
    createdBy = added.job,
    closedBy = None,
    creator = added.creator,
    actor = Some(added.creator match
      case Creator.Manual(_) | Creator.Unknown(_) | Creator.Unattributed(_) => Actor.Person
      case Creator.Automated(_, _, _, _)                                    => Actor.Agents)
  )

  def edited(item: Item, edit: Edit, at: Time): Either[Problems, Item] =
    edit.text.fold[Either[Problems, Text]](Right(item.text))(Text.checked).map { text =>
      val status = edit.status.getOrElse(item.status)
      item
        .modify(_.text)
        .setTo(text)
        .modify(_.status)
        .setTo(status)
        .modify(_.topic)
        .setTo(edit.topic.fold(item.topic)(Topic.normalized))
        .modify(_.reason)
        .setTo(edit.reason.fold(item.reason)(Reason.normalized))
        .modify(_.goal)
        .setTo(edit.goal.fold(item.goal)(Goal.normalized))
        .modify(_.done)
        .setTo(Option.when(status == Status.Done)(item.done.getOrElse(at)))
        .modify(_.closedBy)
        .setTo(if status == Status.Done then edit.closedBy.orElse(item.closedBy) else None)
        .modify(_.actor)
        .setTo(edit.actor.orElse(item.actor))
    }
