package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.data.backup.Backup
import util.data.maintenance.Permit
import util.database.{SharedState, SharedTransactor}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.caps.SharedCapability

trait MergeApply extends SharedCapability:
  def applyFile(
      input: Bundle.Input^,
      digest: Bundle.Digest,
      expected: MergePlanner.Hash,
      resolutions: Resolution,
      settings: MergeSettings,
      creator: Creator
  )(using Granted.SettingsWrite): Either[Problems, Report]

object MergeApply:
  trait Backups extends SharedCapability:
    def create(creator: Creator)(using Granted.SettingsWrite): Either[Problems, Backup.File]

  trait Journal extends SharedCapability:
    def record(
        plan: MergePlanner.Result,
        digest: Bundle.Digest,
        resolutions: Resolution,
        backup: Backup.File,
        creator: Creator
    )(using WriteTx, Granted.SettingsWrite): Either[Problems, Id[History.Merge]]
    def finish(report: Report, digest: Bundle.Digest, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit]

  object Journal:
    final class InMemory(
        state: SharedState[History.State],
        previous: SharedState[MergeHistory.State],
        sessions: SharedState[Map[Bundle.Digest, Session]],
        site: Carried.Site
    ) extends Journal:
      def record(
          plan: MergePlanner.Result,
          digest: Bundle.Digest,
          resolutions: Resolution,
          backup: Backup.File,
          creator: Creator
      )(using WriteTx, Granted.SettingsWrite): Either[Problems, Id[History.Merge]] = state.joined {
        val _ = creator
        for
          pending <- ImportHistory.pending(
            plan,
            previous.get(),
            digest,
            Report.Count(0),
            site,
            ImportHistory.Purpose.Apply
          )
          value <- pending.toRight(NonEmptyVector.one(History.Refused.InvalidState))
          before = state.get()
          merge = value.merge
            .modify(_.header.planHash)
            .setTo(Some(plan.hash))
            .modify(_.header.backup)
            .setTo(Some(backup))
            .modify(_.resolutions)
            .setTo(Some(resolutions))
          replaced = value.entries.map(_.foreignUid).toSet
          decisions = plan.issues.remember
            .map((issue, choice) => issue -> History.Remembered(merge.header.id, choice))
            .toMap
          next <- History.State.of(
            before.merges :+ merge,
            before.decisions ++ decisions,
            before.entries.filterNot(row => replaced(row.foreignUid)) ++ value.entries
          )
        yield
          state.set(next)
          previous.set(
            MergeHistory.State(
              previous.get().ledger ++ value.entries.map(row =>
                row.foreignUid -> MergePlanner
                  .LedgerEntry(row.localUid, BundlePlan.Ledger(row.foreignRev, row.localRevAfter))
              ),
              previous.get().remembered ++ plan.issues.remember
            )
          )
          merge.header.id
      }

      def finish(report: Report, digest: Bundle.Digest, creator: Creator)(using
          WriteTx,
          Granted.SettingsWrite
      ): Either[Problems, Unit] = state.joined {
        val _ = creator
        val before = state.get()
        report.mergeId
          .fold[Either[Problems, History.State]](Right(before)) { id =>
            for
              _ <- Either.cond(
                before.merges.exists(_.header.id == id),
                (),
                NonEmptyVector.one(History.Refused.InvalidState)
              )
              historical <- report.forHistory
              next <- History.State.of(
                before.merges
                  .map(merge => if merge.header.id == id then merge.modify(_.report).setTo(historical) else merge),
                before.decisions,
                before.entries
              )
            yield next
          }
          .map { next =>
            state.set(next)
            sessions.set(sessions.get() - digest)
          }
      }

  final case class Followed(reviews: Vector[PlanQuestions.Text], log: Report.LogEntry) derives CanEqual

  trait FollowUps extends SharedCapability:
    def record(plan: MergePlanner.Result, merge: Id[History.Merge], backup: Backup.File, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Followed]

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
      backups: Backups,
      journal: Journal,
      followUps: FollowUps,
      permit: Permit
  ): MergeApply^ =
    new Implementation[W](
      Transactions.Database(transactor, shared),
      snapshots,
      reader,
      staging,
      writers,
      modes,
      backups,
      journal,
      followUps,
      permit
    )

  final private class Implementation[W^](
      transactions: Transactions,
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      staging: ImportBindings.Staging,
      writers: Vector[ImportBindings.Writer^{W}],
      modes: ImportBindings.Modes,
      backups: Backups,
      journal: Journal,
      followUps: FollowUps,
      permit: Permit
  ) extends MergeApply:
    def applyFile(
        input: Bundle.Input^,
        digest: Bundle.Digest,
        expected: MergePlanner.Hash,
        resolutions: Resolution,
        settings: MergeSettings,
        creator: Creator
    )(using Granted.SettingsWrite): Either[Problems, Report] = permit(Permit.Operation.Bundle) {
      reader.read(input) { opened =>
        val initial = MergePlanner.Request(
          opened.manifest,
          opened.entries,
          resolutions.resolve,
          resolutions.editions,
          settings,
          problems = opened.problems
        )
        for
          _ <- Either.cond(opened.digest == digest, (), NonEmptyVector.one(Refused.BundleChanged(digest)))
          _ <- resolutions.forBundle(opened.manifest.bundleId)
          needed <- snapshots.texts(initial)
          bodies <- opened.texts(needed)
          request = initial.modify(_.bodies).setTo(bodies)
          before <- transactions.snapshot(snapshots.detached(request))
          materialized <- snapshots.materialized(request, before)
          plan <- MergePlanner.decide(materialized, resolutions.resolve, resolutions.editions)
          _ <- checked(plan, expected)
          result <-
            if plan.changes == MergePlanner.Changes(0) then
              val report = reported(plan, None, None, None, Some(Report.Count(0)))
              transactions.commit {
                unchanged(request, before).flatMap(_ => journal.finish(report, digest, creator)).map(_ => report)
              }
            else
              for
                backup <- backups.create(creator)
                _ <- transactions.snapshot(unchanged(request, before))
                committed <- staging.staged(plan, creator, opened) { prepared =>
                  transactions
                    .commit {
                      for
                        _ <- unchanged(request, before)
                        _ <- prepared.write[W](writers, creator, modes)
                        merge <- journal.record(plan, digest, resolutions, backup, creator)
                        followed <- followUps.record(plan, merge, backup, creator)
                        report = reported(plan, Some(backup), Some(merge), Some(followed), None)
                        _ <- journal.finish(report, digest, creator)
                        after <- snapshots.detached(request)
                      yield (merge, followed, after)
                    }
                }
                current <- snapshots.materialized(request, committed._3)
                again <- MergePlanner.decide(current, resolutions.resolve, resolutions.editions)
              yield reported(
                plan,
                Some(backup),
                Some(committed._1),
                Some(committed._2),
                Some(Report.Count.lift.carried(again.changes))
              )
        yield result
      }
    }

    private def unchanged(request: MergePlanner.Request, before: MergePlanner.Detached): Either[Problems, Unit] =
      snapshots.detached(request).flatMap { current =>
        Either.cond(before == current, (), NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      }

  private def checked(plan: MergePlanner.Result, expected: MergePlanner.Hash): Either[Problems, Unit] =
    if plan.hash != expected then Left(NonEmptyVector.one(Refused.PlanChanged(expected = expected, actual = plan.hash)))
    else if plan.problems.nonEmpty then Left(NonEmptyVector.from(plan.problems.flatMap(_.toVector)).get)
    else if plan.issues.errors.nonEmpty || plan.issues.issues.exists(value =>
        value.issue.severity == PlanQuestions.Severity.Blocking && value.condition.isEmpty && value.decision.isEmpty
      )
    then Left(NonEmptyVector.one(Refused.OpenQuestions))
    else Right(())

  private def reported(
      plan: MergePlanner.Result,
      backup: Option[Backup.File],
      merge: Option[Id[History.Merge]],
      followed: Option[Followed],
      changes: Option[Report.Count]
  ): Report =
    ImportHistory
      .reported(plan, Report.Count(0))
      .modify(_.mergeId)
      .setTo(merge)
      .modify(_.issues)
      .setTo(Some(Vector.empty))
      .modify(_.mode)
      .setTo(
        Report.Mode.Applied(
          plan.hash,
          backup,
          plan.merge.effects.tally
            .groupMapReduce(identity)(_ => 1)(_ + _)
            .map((kind, count) => kind -> Report.Count.of(count)),
          followed.map(_.reviews),
          followed.map(_.log),
          changes
        )
      )

  final class InMemory[W^](
      state: SharedState[Unit],
      snapshots: MergePlanner.Snapshots,
      reader: MergePlans.Reader,
      staging: ImportBindings.Staging,
      writers: Vector[ImportBindings.Writer^{W}],
      backups: Backups,
      journal: Journal,
      followUps: FollowUps,
      permit: Permit
  ) extends MergeApply:
    private val service: MergeApply^ = new Implementation[W](
      Transactions.Memory(state),
      snapshots,
      reader,
      staging,
      writers,
      ImportBindings.Modes.InMemory(),
      backups,
      journal,
      followUps,
      permit
    )
    def applyFile(
        input: Bundle.Input^,
        digest: Bundle.Digest,
        expected: MergePlanner.Hash,
        resolutions: Resolution,
        settings: MergeSettings,
        creator: Creator
    )(using Granted.SettingsWrite): Either[Problems, Report] =
      service.applyFile(input, digest, expected, resolutions, settings, creator)

  enum Refused extends Problem derives CanEqual:
    case BundleChanged(expected: Bundle.Digest)
    case PlanChanged(expected: MergePlanner.Hash, actual: MergePlanner.Hash)
    case OpenQuestions
    def outcome: Outcome = Outcome.Conflict
