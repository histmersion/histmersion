package com.histmersion
package domain.automation.worklists

import domain.automation.subjects.Goal
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Fingerprint}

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
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[QueueItem] def written(value: Text): String = unwrap(value)
    private[QueueItem] def key(value: Text): Text = carry(
      unwrap(lift.carried(Fingerprint.Text.folded(Fingerprint.Text.lift.carried(value)))).trim.replaceAll("\\s+", " ")
    )
  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]:
    def day(clock: Clock): Topic = carry(LocalDate.now(clock.withZone(ZoneOffset.UTC)).toString)
  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]
  type Job = Job.T
  object Job extends Newtype[String, Pure]
  type Word = Word.T
  object Word extends Newtype[String, Pure]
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
