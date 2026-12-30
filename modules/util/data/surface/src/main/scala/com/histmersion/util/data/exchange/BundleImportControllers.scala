package com.histmersion
package util.data.exchange

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge, MergeHistory as WireHistory}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.registry.Answers
import util.database.SharedState
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Request}

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class BundleImportControllers(
    imports: ImportedBundles,
    bundles: BundleService,
    resolutions: MergeControllers,
    settings: Live[MergeSettings],
    answers: Answers
) extends SharedCapability:
  private val encoding = MergeEncoding(answers)

  def imported(asked: WireMerge.Imported.Request, creator: Creator)(using
      Granted.SettingsWrite,
      Granted.SettingsRead
  ): Either[Problems, WireMerge.Imported] =
    resolutions.resolved(asked.resolutions, asked.resolutionFile, asked.resolve, asked.editions).flatMap { selected =>
      (asked.bundle, asked.archive) match
        case (Some(digest), None) =>
          Bundle.Digest.lift
            .parsed(digest)
            .left
            .map(_ => NonEmptyVector.one(MergeControllers.Refused.InvalidDigest))
            .flatMap(value => bundles.download(value)(input => run(input, selected, asked.dryRun, creator)))
        case (None, Some(archive)) =>
          WireMerge.Imported.Archive
            .decoded(archive)
            .toRight(NonEmptyVector.one(MergeControllers.Refused.ArchiveEncoding))
            .flatMap(bytes => streamed(SharedState(Some(Bundle.Part.from(bytes))), selected, asked.dryRun, creator))
        case (None, None) | (Some(_), Some(_)) => Left(NonEmptyVector.one(MergeControllers.Refused.ImportChoice))
    }

  private def streamed(
      pending: SharedState[Option[Bundle.Part]],
      selected: Resolution,
      dryRun: Option[WireMerge.Imported.DryRun],
      creator: Creator
  )(using
      Granted.SettingsWrite
  ): Either[Problems, WireMerge.Imported] =
    val input = new Bundle.Input:
      def next(): Either[Problems, Option[Bundle.Part]] = pending.atomically(Right(pending.getAndSet(None)))
    run(input, selected, dryRun, creator)

  def direct(dryRun: Option[WireMerge.Imported.DryRun], request: Request^, creator: Creator)(using
      Granted.SettingsWrite
  ): Either[Problems, WireMerge.Imported] =
    val input = new Bundle.Input:
      def next(): Either[Problems, Option[Bundle.Part]] =
        request.next().map(_.map(Bundle.Part.from))
    run(input, Resolution.empty, dryRun, creator)

  private def run(
      input: Bundle.Input^,
      selected: Resolution,
      dryRun: Option[WireMerge.Imported.DryRun],
      creator: Creator
  )(using
      Granted.SettingsWrite
  ): Either[Problems, WireMerge.Imported] =
    val preview = BundleImportControllers.Preview.selected(dryRun)
    imports
      .importFile(
        input,
        MergePlans.Resolutions(selected.resolve, selected.editions, selected.bundle),
        settings.current,
        preview,
        creator
      )
      .map { result =>
        val plan = encoding.plan(result.plan, selected)
        val report = ImportHistory.reported(result.plan, result.blobs)
        val conflicts = report.mode match
          case Report.Mode.Imported(_, _, conflicts, _) => conflicts
          case Report.Mode.Applied(_, _, _, _, _, _) => throw IllegalStateException("an import report has apply mode")
        val open = plan.issues.filter(issue =>
          issue.severity == WireMerge.Issue.Severity.Blocking && issue.condition.isEmpty && issue.decision.isEmpty
        )
        val problems = plan.problems ++ plan.resolutionErrors ++
          result.plan.needsApply.map(reason => MergeAnswers.wire(MergeControllers.Refused.NeedsApply(reason))) ++
          open.map(issue =>
            MergeAnswers.wire(MergeControllers.Refused.OpenIssue(PlanQuestions.Text.lift.carried(issue.title)))
          )
        val notes: Vector[PlanQuestions.Text] =
          Vector.concat(report.notes, result.backup.toVector.map(file => PlanQuestions.Text.backedUp(file)))
        WireMerge.Imported(
          plan.bundleId,
          plan.from,
          dryRun = if result.preview == Report.Preview.Preview then WireBundle.Ok.passed else WireBundle.Ok.failed,
          applied = if result.applied == Report.Status.Applied then WireBundle.Ok.passed else WireBundle.Ok.failed,
          report.counts.transformInto[Vector[WireHistory.Counts]],
          result.blobs.transformInto[WireMerge.Count],
          problems,
          conflicts = conflicts.transformInto[Vector[WireMerge.Text]],
          notes.transformInto[Vector[WireMerge.Text]],
          result.mergeId.map(WireMerge.Uid.lift.carried(_)),
          if result.plan.needsApply.nonEmpty then open ++ plan.issues.filter(_.decision.nonEmpty) else open,
          Some(plan.planHash),
          ok =
            if problems.isEmpty && open.isEmpty && result.plan.needsApply.isEmpty then WireBundle.Ok.passed
            else WireBundle.Ok.failed
        )
      }

object BundleImportControllers:
  private object Preview extends Newtype[Boolean, Pure]:
    def selected(value: Option[WireMerge.Imported.DryRun]): Report.Preview =
      if value.exists(value => unwrap(lift.carried(value))) then Report.Preview.Preview else Report.Preview.Apply
