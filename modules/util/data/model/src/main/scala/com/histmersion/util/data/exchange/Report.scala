package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.backup.Backup
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

final case class Report(
    bundleId: Id[Bundle],
    from: Bundle.Instance,
    applied: Report.Status,
    counts: Vector[Report.Counts],
    problems: Vector[Report.Notice],
    notes: Vector[PlanQuestions.Text],
    mergeId: Option[Id[History.Merge]],
    issues: Option[Vector[Report.Question]],
    mode: Report.Mode
) derives CanEqual:
  def forHistory: Either[Problems, Report] = mode match
    case Report.Mode.Applied(hash, backup, tally, _, _, _) =>
      Right(
        this
          .modify(_.mergeId)
          .setTo(None)
          .modify(_.mode)
          .setTo(Report.Mode.Applied(hash, backup, tally, Some(Vector.empty), None, None))
      )
    case Report.Mode.Imported(_, _, _, _) => Left(NonEmptyVector.one(History.Refused.InvalidState))

object Report:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[data] def of(value: Int): Count = carry(value)

  type LogEntry = LogEntry.T
  object LogEntry extends Newtype[Int, Positive]

  enum Status derives CanEqual:
    case Applied, Skipped

  enum Preview derives CanEqual:
    case Preview, Apply

  enum Mode derives CanEqual:
    case Imported(
        preview: Preview,
        blobs: Count,
        conflicts: Vector[PlanQuestions.Text],
        planHash: Option[MergePlanner.Hash]
    )
    case Applied(
        planHash: MergePlanner.Hash,
        backup: Option[Backup.File],
        tally: Map[PlanMerge.Count, Count],
        reviews: Option[Vector[PlanQuestions.Text]],
        logEntry: Option[LogEntry],
        replanChanges: Option[Count]
    )

  final case class Counts(
      kind: Kind,
      inserted: Count,
      updated: Count,
      unchanged: Count,
      keptLocal: Count,
      conflicts: Count,
      deleted: Count,
      skippedDeleted: Count,
      held: Count
  ) derives CanEqual

  final case class Notice(
      group: PlanQuestions.Text,
      kind: PlanQuestions.Text,
      data: Bundle.Payload,
      text: PlanQuestions.Text
  ) derives CanEqual

  final case class Question(
      id: PlanQuestions.Id,
      kind: PlanQuestions.Kind,
      severity: PlanQuestions.Severity,
      entity: Kind,
      title: PlanQuestions.Text,
      left: Option[PlanQuestions.Side],
      right: Option[PlanQuestions.Side],
      rationale: Vector[PlanQuestions.Text],
      options: Vector[PlanQuestions.Alternative],
      suggested: Option[PlanQuestions.Choice],
      condition: Option[PlanQuestions.Condition],
      decision: Option[PlanQuestions.Decision],
      detail: Option[PlanQuestions.Detail]
  ) derives CanEqual
