package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.backup.Backup
import util.data.maintenance.Permit
import util.database.{SharedState, SharedTransactor}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.caps.SharedCapability

trait ImportedBundles extends SharedCapability:
  def importFile(
      input: Bundle.Input^,
      resolutions: MergePlans.Resolutions,
      settings: MergeSettings,
      preview: Report.Preview,
      creator: Creator
  )(using Granted.SettingsWrite): Either[Problems, ImportedBundles.Result]

object ImportedBundles:
  final case class Result(
      plan: MergePlanner.Result,
      applied: Report.Status,
      preview: Report.Preview,
      digest: Bundle.Digest,
      blobs: Report.Count,
      mergeId: Option[Id[History.Merge]],
      backup: Option[Backup.File]
  )

  def backedUp(imports: ImportedBundles^, backups: MergeApply.Backups): ImportedBundles^ =
    new ImportedBundles:
      def importFile(
          input: Bundle.Input^,
          resolutions: MergePlans.Resolutions,
          settings: MergeSettings,
          preview: Report.Preview,
          creator: Creator
      )(using Granted.SettingsWrite): Either[Problems, Result] =
        preview match
          case Report.Preview.Preview => imports.importFile(input, resolutions, settings, preview, creator)
          case Report.Preview.Apply   =>
            backups
              .create(creator)
              .flatMap(file =>
                imports
                  .importFile(input, resolutions, settings, preview, creator)
                  .map(_.modify(_.backup).setTo(Some(file)))
              )

  private trait Transactions extends SharedCapability:
    def snapshot[A](work: => Either[Problems, A]): Either[Problems, A]
    def commit[A](work: (WriteTx ?-> Either[Problems, A])^): Either[Problems, A]

  private object Transactions:
    final class Database(transactor: Transactor, shared: SharedTransactor) extends Transactions:
      def snapshot[A](work: => Either[Problems, A]): Either[Problems, A] = shared.readOnly(work)
      def commit[A](work: (WriteTx ?-> Either[Problems, A])^): Either[Problems, A] =
        shared.atomically(transactor.write(work))

    final class Memory(state: SharedState[Unit]) extends Transactions:
      def snapshot[A](work: => Either[Problems, A]): Either[Problems, A] = state.readOnly(work)
      def commit[A](work: (WriteTx ?-> Either[Problems, A])^): Either[Problems, A] =
        state.atomically(work(using new WriteTx {}))

  def apply[W^](
      transactor: Transactor,
      shared: SharedTransactor,
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      staging: ImportBindings.Staging,
      writers: Vector[ImportBindings.Writer^{W}],
      modes: ImportBindings.Modes,
      history: ImportHistory,
      permit: Permit
  ): ImportedBundles^ =
    new Implementation[W](
      Transactions.Database(transactor, shared),
      snapshots,
      reader,
      staging,
      writers,
      modes,
      history,
      permit
    )

  final private class Implementation[W^](
      transactions: Transactions,
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      staging: ImportBindings.Staging,
      writers: Vector[ImportBindings.Writer^{W}],
      modes: ImportBindings.Modes,
      history: ImportHistory,
      permit: Permit
  ) extends ImportedBundles:
    def importFile(
        input: Bundle.Input^,
        resolutions: MergePlans.Resolutions,
        settings: MergeSettings,
        preview: Report.Preview,
        creator: Creator
    )(using Granted.SettingsWrite): Either[Problems, Result] = permit(Permit.Operation.Bundle) {
      reader.read(input) { opened =>
        val digest = opened.digest
        val initial = MergePlanner.Request(
          opened.manifest,
          opened.entries,
          resolutions.answers,
          resolutions.editions,
          settings,
          problems = opened.problems,
          notes = opened.notes
        )
        for
          _ <- resolutions.checked(opened.manifest.bundleId)
          needed <- snapshots.texts(initial)
          bodies <- opened.texts(needed)
          request = initial.modify(_.bodies).setTo(bodies)
          before <- transactions.snapshot(snapshots.detached(request))
          input <- snapshots.materialized(request, before)
          plan <- MergePlanner.decide(input, resolutions.answers, resolutions.editions)
          result <-
            if preview == Report.Preview.Preview || plan.problems.nonEmpty || plan.issues.errors.nonEmpty ||
              plan.issues.issues.exists(issue =>
                issue.issue.severity == PlanQuestions.Severity.Blocking && issue.condition.isEmpty && issue.decision.isEmpty
              ) ||
              plan.needsApply.nonEmpty
            then Right(Result(plan, Report.Status.Skipped, preview, digest, Report.Count.of(0), None, None))
            else
              staging.staged(plan, creator, opened) { prepared =>
                transactions.commit {
                  for
                    current <- snapshots.detached(request)
                    _ <-
                      if before == current then Right(())
                      else Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
                    _ <- prepared.write[W](writers, creator, modes)
                    merge <- history.record(plan, digest, prepared.blobs, creator)
                  yield Result(plan, Report.Status.Applied, preview, digest, prepared.blobs, merge, None)
                }
              }
        yield result
      }
    }

  final class InMemory[W^](
      state: SharedState[Unit],
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      staging: ImportBindings.Staging,
      writers: Vector[ImportBindings.Writer^{W}],
      history: ImportHistory,
      permit: Permit
  ) extends ImportedBundles:
    private val service: ImportedBundles^ =
      new Implementation[W](
        Transactions.Memory(state),
        snapshots,
        reader,
        staging,
        writers,
        ImportBindings.Modes.InMemory(),
        history,
        permit
      )
    def importFile(
        input: Bundle.Input^,
        resolutions: MergePlans.Resolutions,
        settings: MergeSettings,
        preview: Report.Preview,
        creator: Creator
    )(using Granted.SettingsWrite): Either[Problems, Result] =
      service.importFile(input, resolutions, settings, preview, creator)
