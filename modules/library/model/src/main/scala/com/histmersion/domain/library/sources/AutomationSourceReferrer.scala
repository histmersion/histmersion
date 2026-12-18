package com.histmersion
package domain.library.sources

import domain.automation.goals.GoalService
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.library.Citekey

import java.time.Clock

sealed trait AutomationSourceReferrer extends Source.Referrer

object AutomationSourceReferrer:
  def apply(goals: GoalService.References, worklog: QueueService.Worklog, clock: Clock): AutomationSourceReferrer =
    Implementation(goals, worklog, clock)

  final private class Implementation(goals: GoalService.References, worklog: QueueService.Worklog, clock: Clock)
      extends AutomationSourceReferrer:
    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] = Right(Source.Referrer.Renamed.none)

    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] =
      for
        links <- goals.linking(Goal.Link.Kind.Source, keys.map(Subject.lift.carried(_)))
        mentioning <- worklog.mentioning(keys.map(QueueItem.Needle.lift.carried(_)))
      yield Deletion.Report(
        blockers = Vector.empty,
        counts = Deletion.Count.present(Vector(Deletion.Count(Deletion.Part.GoalLinks, Deletion.Rows.of(links.size)))),
        coverage = Vector.empty,
        mentions = mentioning.filter(linking(keys.toSet)).map(item => Deletion.Mention.lift.carried(item.id))
      )

    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      goals.unlinked(Goal.Link.Kind.Source, keys.map(Subject.lift.carried(_))).map(_ => ())

    override def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
      worklog
        .logged(
          text = QueueItem.Text.lift.carried(deletion.logLine),
          topic = QueueItem.Topic.day(clock),
          creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
        )
        .map(item => Some(Deletion.LogEntry.lift.carried(item.id)))

  private def linking(keys: Set[Citekey])(item: QueueItem): Boolean =
    val texts = Rename.Text.lift.carried(item.text) +: item.reason.map(Rename.Text.lift.carried(_)).toVector
    texts.exists(text => text.retargeted(key => Option.when(keys(key))(key)).links != Rename.Count.zero)

  final class Held(
      goals: GoalService.References.InMemory,
      queues: QueueService.InMemory,
      clock: Clock
  ) extends AutomationSourceReferrer,
        Source.Referrer.Held:
    private val plain = AutomationSourceReferrer(goals, queues.worklog, clock)

    def renamed(rename: Rename, shorts: Set[Citekey], creator: Creator)(using
        WriteTx
    ): Either[Problems, Source.Referrer.Renamed] = plain.renamed(rename, shorts, creator)

    def report(source: Source, keys: Vector[Citekey], shorts: Set[Citekey])(using
        ReadTx
    ): Either[Problems, Deletion.Report] = plain.report(source, keys, shorts)

    def deleting(source: Source, keys: Vector[Citekey])(using WriteTx): Either[Problems, Unit] =
      plain.deleting(source, keys)

    override def recorded(deletion: Deletion)(using WriteTx): Either[Problems, Option[Deletion.LogEntry]] =
      plain.recorded(deletion)

    def saved: Source.Referrer.Saved =
      val goalsKept = goals.kept
      val queuesKept = queues.kept
      () =>
        goalsKept.restore()
        queuesKept.restore()
