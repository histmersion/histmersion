package com.histmersion
package api.automation.activity

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant

final case class ActivityPage(
    entries: Vector[ActivityPage.Entry],
    next: Option[ActivityPage.Cursor],
    counts: ActivityPage.Counts
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object ActivityPage:
  @encodedName("ActivityEntry")
  final case class Entry(
      key: Entry.Key,
      kind: Entry.Kind,
      at: At,
      state: Option[Entry.State],
      what: Option[Entry.What],
      text: Option[Entry.Text],
      error: Option[Entry.Text],
      endedAt: Option[At],
      goal: Option[Goal],
      job: Option[Entry.Job],
      by: Option[Entry.Writer],
      citekey: Option[Entry.Citekey],
      article: Option[Entry.Article],
      queueItem: Option[Entry.QueueItem],
      queueList: Option[Entry.QueueList],
      approval: Option[Entry.Approval],
      target: Option[Entry.Target],
      targetKind: Option[Entry.TargetKind]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  object Entry:
    type Key = Key.T
    object Key extends Newtype[String, Pure]

    @encodedName("ActivityKind")
    enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("run") case Run
      @named("job") case Job
      @named("log") case Log
      @named("decision") case Decision

    type State = State.T
    object State extends Newtype[String, Pure]
    type What = What.T
    object What extends Newtype[String, Pure]
    type Text = Text.T
    object Text extends Newtype[String, Pure]
    type Job = Job.T
    object Job extends Newtype[String, Pure]
    type Writer = Writer.T
    object Writer extends Newtype[String, Pure]
    type Citekey = Citekey.T
    object Citekey extends Newtype[String, Pure]
    type Article = Article.T
    object Article extends Newtype[String, Pure]
    type QueueItem = QueueItem.T
    object QueueItem extends Newtype[Int, Pure]
    type QueueList = QueueList.T
    object QueueList extends Newtype[String, Pure]
    type Approval = Approval.T
    object Approval extends Newtype[Long, Pure]
    type Target = Target.T
    object Target extends Newtype[String, Pure]
    type TargetKind = TargetKind.T
    object TargetKind extends Newtype[String, Pure]

  @encodedName("ActivityCounts")
  final case class Counts(running: Count, problemsWeek: Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  type At = At.T
  object At extends Newtype[Instant, Pure]

  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Cursor = Cursor.T
  object Cursor extends Newtype[String, Pure]

  type Show = Show.T
  object Show extends Newtype[String, Pure]

  type Since = Since.T
  object Since extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  final case class Asked(
      show: Option[Show],
      since: Option[Since],
      goal: Option[Goal],
      limit: Option[Limit],
      before: Option[Cursor]
  ) derives CanEqual
