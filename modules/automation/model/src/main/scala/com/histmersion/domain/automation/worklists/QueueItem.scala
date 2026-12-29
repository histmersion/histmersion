package com.histmersion
package domain.automation.worklists

import domain.automation.subjects.Goal
import domain.kernel.creator.Creator
import domain.kernel.paging.Paging
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Fingerprint}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, LocalDate, ZoneOffset}
import java.util.Locale

import scala.util.Try

final case class QueueItem(
    id: QueueItem.Id,
    mark: Carried.Mark,
    list: QueueItem.List,
    text: QueueItem.Text,
    topic: Option[QueueItem.Topic],
    status: QueueItem.Status,
    reason: Option[QueueItem.Reason],
    createdAt: Bundle.Time,
    doneAt: Option[Bundle.Time],
    actor: Option[QueueItem.Actor],
    goal: Option[Goal.Slug],
    createdJob: Option[QueueItem.Job],
    closedJob: Option[QueueItem.Job]
)

object QueueItem:
  final case class Tally(open: Tally.Open, latest: Option[Bundle.Time]) derives CanEqual

  object Tally:
    type Open = Open.T
    object Open extends Newtype[Int, Pure]:
      private[worklists] def counted(items: Int): Open = carry(items)

    def of(items: Vector[QueueItem]): Tally =
      Tally(
        open = Open.counted(items.count(_.status == Status.Open)),
        latest = items.filter(_.status != Status.Note).map(_.mark.updated).maxOption
      )

  def folded(local: QueueItem, incoming: QueueItem): QueueItem = local
    .modify(_.status)
    .using(status => if incoming.status == Status.Done then Status.Done else status)
    .modify(_.doneAt)
    .using(done =>
      if local.status == Status.Done then done else if incoming.status == Status.Done then incoming.doneAt else done
    )
    .modify(_.topic)
    .using(_.orElse(incoming.topic))
    .modify(_.reason)
    .using(_.orElse(incoming.reason))

  def matching(incoming: QueueItem, local: Vector[QueueItem]): Option[QueueItem] =
    if incoming.list == List.Log then None
    else
      local
        .filter(row => row.list == incoming.list && Text.key(row.text) == Text.key(incoming.text))
        .sortWith((a, b) => a.mark.uid.precedes(b.mark.uid))
        .headOption

  type Id = Id.T
  object Id extends Newtype[Int, Pure]:
    def next(rows: Vector[QueueItem]): Id = carry(rows.map(row => unwrap(row.id)).maxOption.getOrElse(0) + 1)
    private[worklists] def advance(value: Id): Id = carry(unwrap(value) + 1)
    def fromReference(ref: Text): Option[Id] = Try(Text.written(ref).toInt).toOption.map(carry)
    def written(id: Id): Text = Text.of(unwrap(id).toString)
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[QueueItem] def written(value: Text): String = unwrap(value)
    private[QueueItem] def of(value: String): Text = carry(value)
    private[QueueItem] def key(value: Text): Text = carry(
      unwrap(lift.carried(Fingerprint.Text.folded(Fingerprint.Text.lift.carried(value)))).trim.replaceAll("\\s+", " ")
    )
    private[worklists] def blank(value: Text): Boolean = unwrap(value).trim.isEmpty
  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]:
    def day(clock: Clock): Topic = carry(LocalDate.now(clock.withZone(ZoneOffset.UTC)).toString)
    def stated(topic: Topic): Option[Topic] = Option(unwrap(topic).trim).filter(_.nonEmpty).map(carry)
  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]:
    def stated(reason: Reason): Option[Reason] = Option(unwrap(reason).trim).filter(_.nonEmpty).map(carry)
  type Job = Job.T
  object Job extends Newtype[String, Pure]:
    def stated(job: Job): Option[Job] = Option(unwrap(job).trim).filter(_.nonEmpty).map(carry)
  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    def spoken(word: Word): Option[Word] =
      Option(unwrap(word).trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).map(carry)
  type Needle = Needle.T
  object Needle extends Newtype[String, Pure]:
    private[worklists] def in(item: QueueItem)(needle: Needle): Boolean =
      val reason = item.reason.fold("")(found => unwrap(lift.carried(found)))
      (unwrap(lift.carried(item.text)) + " " + reason)
        .toLowerCase(Locale.ROOT)
        .contains(unwrap(needle).toLowerCase(Locale.ROOT))

  enum List(val wire: Word) derives CanEqual:
    case Acquire extends List(Word("acquire"))
    case Tasks extends List(Word("tasks"))
    case Log extends List(Word("log"))
  object List:
    def read(wire: Word): Option[List] = values.find(_.wire == wire)

  enum Status(val wire: Word) derives CanEqual:
    case Open extends Status(Word("open"))
    case Done extends Status(Word("done"))
    case Note extends Status(Word("note"))
  object Status:
    def read(wire: Word): Option[Status] = values.find(_.wire == wire)

  enum Actor(val wire: Word) derives CanEqual:
    case Person extends Actor(Word("person"))
    case Agents extends Actor(Word("agents"))
  object Actor:
    def read(wire: Word): Option[Actor] = values.find(_.wire == wire)

  final case class Add(list: List, text: Text, topic: Option[Topic], reason: Option[Reason])

  final case class Addition(
      list: List,
      text: Text,
      topic: Option[Topic],
      status: Status,
      reason: Option[Reason],
      createdAt: Option[Bundle.Time],
      goal: Option[Goal.Slug],
      job: Option[Job]
  )

  final case class Patch(
      status: Option[Status],
      text: Option[Text],
      topic: Option[Option[Topic]],
      reason: Option[Option[Reason]],
      goal: Option[Option[Goal.Slug]],
      closedJob: Option[Option[Job]],
      actor: Option[Actor]
  )

  enum Breadth derives CanEqual:
    case Open, All

  final case class Page(breadth: Breadth, size: Paging.Size, before: Option[Id])

  final case class Paged(items: Vector[QueueItem], older: Option[Id])

  object Paged:
    def chronological: Ordering[QueueItem] =
      Ordering.by[QueueItem, Bundle.Time](_.createdAt).orElse(Ordering.by[QueueItem, Id](_.id))

    def of(newestFirst: Vector[QueueItem], notes: Vector[QueueItem], size: Paging.Size): Paged =
      val kept = size.first(newestFirst)
      Paged(
        items = (kept ++ notes).sorted(using chronological),
        older = Option.when(newestFirst.size > kept.size)(kept.lastOption.map(_.id)).flatten
      )

    private[worklists] def listed(items: Vector[QueueItem], list: List, page: Page): Paged =
      val logged = items.filter(item => item.list == list)
      val log = logged.filter(Scope.holds(Scope.Listed(page.breadth)))
      val entries = log.filter(_.status != Status.Note).sorted(using chronological.reverse)
      val cursor = page.before.map(id => logged.find(item => item.id == id && item.status != Status.Note))
      val older = cursor match
        case None              => entries
        case Some(None)        => Vector.empty
        case Some(Some(found)) => entries.filter(item => chronological.lt(item, found))
      val notes = if page.before.isEmpty then log.filter(_.status == Status.Note) else Vector.empty
      of(newestFirst = older, notes = notes, size = page.size)

  enum Scope derives CanEqual:
    case Listed(breadth: Breadth)
    case ForGoal(goal: Goal.Slug, linked: Vector[Text], breadth: Breadth)
    case ForJob(job: Job)

  object Scope:
    private[worklists] def holds(scope: Scope)(item: QueueItem): Boolean = scope match
      case Listed(Breadth.All)            => true
      case Listed(Breadth.Open)           => item.status == Status.Open
      case ForGoal(goal, linked, breadth) =>
        item.status != Status.Note && (breadth == Breadth.All || item.status == Status.Open) &&
        (item.goal.contains(goal) || linked.contains(Id.written(item.id)))
      case ForJob(job) =>
        item.status != Status.Note && (item.createdJob.contains(job) || item.closedJob.contains(job))

  enum Refused extends Problem derives CanEqual:
    case Missing(id: Id)
    case BlankText

    def outcome: Outcome = this match
      case Missing(_) => Outcome.NotFound
      case BlankText  => Outcome.Usage

  def actorOf(creator: Creator): Actor = creator match
    case Creator.Automated(_, _, _, _)                                    => Actor.Agents
    case Creator.Manual(_) | Creator.Unattributed(_) | Creator.Unknown(_) => Actor.Person

  def queuedBy(requested: Creator): Creator = requested match
    case Creator.Unattributed(surface) => Creator.Manual(Creator.Part.Known(surface))
    case Creator.Manual(_) | Creator.Automated(_, _, _, _) | Creator.Unknown(_) => requested

  def added(id: Id, mark: Carried.Mark, addition: Addition, clock: Clock): Either[Problems, QueueItem] =
    if Text.blank(addition.text) then Left(NonEmptyVector.one(Refused.BlankText))
    else
      val topic = addition.topic.flatMap(Topic.stated) match
        case None if addition.list == List.Log => Some(Topic.day(clock))
        case stated                            => stated
      Right(
        QueueItem(
          id = id,
          mark = mark,
          list = addition.list,
          text = addition.text,
          topic = topic,
          status = addition.status,
          reason = addition.reason,
          createdAt = addition.createdAt.getOrElse(mark.updated),
          doneAt = Option.when(addition.status == Status.Done)(mark.updated),
          actor = Some(actorOf(mark.creator)),
          goal = addition.goal.flatMap(Goal.Slug.stated),
          createdJob = addition.job.flatMap(Job.stated),
          closedJob = None
        )
      )

  def patched(item: QueueItem, patch: Patch, at: Bundle.Time): Either[Problems, QueueItem] =
    if patch.text.exists(Text.blank) then Left(NonEmptyVector.one(Refused.BlankText))
    else
      val status = patch.status.getOrElse(item.status)
      val closed =
        if status != Status.Done then None
        else patch.closedJob.getOrElse(Option.when(item.status == Status.Done)(item.closedJob).flatten)
      Right(
        item
          .modify(_.status)
          .setTo(status)
          .modify(_.text)
          .setTo(patch.text.getOrElse(item.text))
          .modify(_.topic)
          .setTo(patch.topic.getOrElse(item.topic))
          .modify(_.reason)
          .setTo(patch.reason.getOrElse(item.reason))
          .modify(_.goal)
          .setTo(patch.goal.getOrElse(item.goal))
          .modify(_.closedJob)
          .setTo(closed)
          .modify(_.actor)
          .setTo(patch.actor.orElse(item.actor))
          .modify(_.doneAt)
          .setTo(if status == Status.Done then item.doneAt.orElse(Some(at)) else None)
          .modify(_.mark.updated)
          .setTo(Bundle.Time.advanced(at, Some(item.mark.updated)))
      )
