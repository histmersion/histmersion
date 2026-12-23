package com.histmersion
package api.automation.worklists

import api.kernel.Markdown
import api.kernel.creator.Creation
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant

final case class QueueItem(
    id: QueueItem.Id,
    list: QueueImported.List,
    text: QueueItem.Text,
    topic: Option[QueueItem.Topic],
    status: QueueItem.Status,
    reason: Option[QueueItem.Reason],
    createdAt: Option[QueueItem.At],
    doneAt: Option[QueueItem.At],
    goal: Option[QueueItem.Goal],
    createdBy: Option[QueueItem.Job],
    closedBy: Option[QueueItem.Job],
    creator: Option[Creation],
    actor: Option[QueueItem.Actor]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object QueueItem:
  type Id = Id.T
  object Id extends Newtype[Int, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[String, Pure]

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]

  type Job = Job.T
  object Job extends Newtype[String, Pure]

  type Actor = Actor.T
  object Actor extends Newtype[String, Pure]

  type All = All.T
  object All extends Newtype[Boolean, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Tries = Tries.T
  object Tries extends Newtype[Int, Pure]

  def added(item: QueueItem): Markdown =
    val topic = item.topic.fold("")(found => s" · ${found.shown}")
    Markdown.lines(Vector(s"added **#${item.id.shown}** to ${item.list.shown}$topic: ${item.text.shown}"))

  def changed(item: QueueItem): Markdown =
    val verb = if item.status.shown == "done" then "done" else "changed"
    Markdown.lines(Vector(s"$verb **#${item.id.shown}**: ${item.text.shown}"))

  def removed(item: QueueItem): Markdown =
    Markdown.lines(Vector(s"removed **#${item.id.shown}**: ${item.text.shown}"))

  @encodedName("QueueListing")
  final case class Listing(
      list: QueueImported.List,
      items: Vector[QueueItem],
      checks: Vector[Check],
      goals: Vector[ItemGoals],
      older: Option[Id]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Listing:
    def markdown(listing: Listing): Markdown =
      val shown = listing.items.filterNot(_.status.shown == "note").sortBy(_.id)
      if shown.isEmpty then Markdown.lines(Vector(s"_${listing.list.shown}: nothing queued._"))
      else
        val groups = shown
          .map(_.topic.map(_.shown))
          .distinct
          .flatMap(topic =>
            Vector("", s"**${topic.fold("(no topic)")(heading)}**") ++
              shown.filter(_.topic.map(_.shown) == topic).map(line)
          )
        val older = listing.older.toVector.map(id => s"_older entries: before=${id.shown}_")
        Markdown.lines(Vector(s"### ${listing.list.shown} (${shown.size.toString} item(s))") ++ groups ++ older)

    private def line(item: QueueItem): String =
      val box = item.status.shown match
        case "done" => "[x] "
        case _      => "[ ] "
      val shown = if item.list.shown == "log" then "" else box
      val why = item.reason.fold("")(said => s" — _${said.shown}_")
      s"- $shown${item.text.shown.linesIterator.mkString(" ")}$why  `#${item.id.shown}`"

    private def heading(topic: String): String =
      topic
        .split(" > ", -1)
        .filter(_.nonEmpty)
        .map(segment =>
          if segment.startsWith("**") && segment.endsWith("**") then segment.drop(2).dropRight(2) else segment
        )
        .mkString(" > ")

  @encodedName("QueueCheck")
  final case class Check(item: Id, checkedAt: At, outcome: Status, reason: Reason, checks: Tries)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("QueueItemGoals")
  final case class ItemGoals(item: Id, goals: Vector[GoalRef]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("QueueGoalRef")
  final case class GoalRef(slug: Goal, title: Title) derives KindlingsJsonValueCodec, KindlingsSchema

  export Asked.{Add, Patch}

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("QueueAdd")
    final case class Add(
        text: Text,
        topic: Option[Topic],
        status: Option[Status],
        reason: Option[Reason],
        createdAt: Option[At],
        goal: Option[Goal],
        job: Option[Job],
        createdBy: Option[Creation.By],
        via: Option[Creation.Via]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("QueuePatch")
    final case class Patch(
        status: Option[Status],
        text: Option[Text],
        topic: Option[Topic],
        reason: Option[Reason],
        goal: Option[Goal],
        closedBy: Option[Job],
        actor: Option[Actor]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema
