package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.maintenance.Permit
import util.database.{SharedState, SharedTransactor}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.caps.SharedCapability

trait ImportService extends SharedCapability:
  def importFile(
      input: Bundle.Input^,
      resolutions: MergePlans.Resolutions,
      settings: MergeSettings,
      preview: Report.Preview,
      creator: Creator
  )(using Granted.SettingsWrite): Either[Problems, ImportService.Result]

object ImportService:
  final case class Result(plan: MergePlanner.Result, applied: Report.Status, preview: Report.Preview)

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
      permit: Permit
  ): ImportService^ =
    new Implementation[W](Transactions.Database(transactor, shared), snapshots, reader, staging, writers, permit)

  final private class Implementation[W^](
      transactions: Transactions,
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      staging: ImportBindings.Staging,
      writers: Vector[ImportBindings.Writer^{W}],
      permit: Permit
  ) extends ImportService:
    def importFile(
        input: Bundle.Input^,
        resolutions: MergePlans.Resolutions,
        settings: MergeSettings,
        preview: Report.Preview,
        creator: Creator
    )(using Granted.SettingsWrite): Either[Problems, Result] = permit(Permit.Operation.Bundle) {
      reader.read(input) { opened =>
        val initial = MergePlanner.Request(
          opened.manifest,
          opened.entries,
          resolutions.answers,
          resolutions.editions,
          settings,
          problems = opened.problems
        )
        for
          needed <- snapshots.texts(initial)
          bodies <- opened.texts(needed)
          request = initial.modify(_.bodies).setTo(bodies)
          before <- transactions.snapshot(snapshots.detached(request))
          input <- snapshots.materialized(request, before)
          plan <- MergePlanner.decide(input, resolutions.answers, resolutions.editions)
          status <-
            if preview == Report.Preview.Preview || plan.problems.nonEmpty || plan.issues.errors.nonEmpty ||
              plan.issues.issues.exists(issue =>
                issue.issue.severity == PlanQuestions.Severity.Blocking && issue.condition.isEmpty && issue.decision.isEmpty
              ) ||
              plan.needsApply.nonEmpty
            then Right(Report.Status.Skipped)
            else
              staging.staged(plan, creator, opened) { prepared =>
                transactions.commit {
                  for
                    current <- snapshots.detached(request)
                    _ <-
                      if before == current then Right(())
                      else Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
                    _ <- prepared.write[W](writers, creator)
                  yield Report.Status.Applied
                }
              }
        yield Result(plan, status, preview)
      }
    }

  final class InMemory[W^](
      state: SharedState[Unit],
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      staging: ImportBindings.Staging,
      writers: Vector[ImportBindings.Writer^{W}],
      permit: Permit
  ) extends ImportService:
    private val service: ImportService^ =
      new Implementation[W](Transactions.Memory(state), snapshots, reader, staging, writers, permit)
    def importFile(
        input: Bundle.Input^,
        resolutions: MergePlans.Resolutions,
        settings: MergeSettings,
        preview: Report.Preview,
        creator: Creator
    )(using Granted.SettingsWrite): Either[Problems, Result] =
      service.importFile(input, resolutions, settings, preview, creator)
