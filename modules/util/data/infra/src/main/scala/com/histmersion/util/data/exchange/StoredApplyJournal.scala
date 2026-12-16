package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import util.data.backup.Backup
import util.data.stored.exchange.{ReportRow, ResolutionRow}
import util.database.Sql.written
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure

final class StoredApplyJournal(site: Carried.Site) extends MergeApply.Journal:
  def record(
      plan: MergePlanner.Result,
      digest: Bundle.Digest,
      resolutions: Resolution,
      backup: Backup.File,
      creator: Creator
  )(using WriteTx, Granted.SettingsWrite): Either[Problems, Id[History.Merge]] =
    val _ = creator
    for
      existing <- StoredPlans().snapshot
      pending <- ImportHistory.pending(plan, existing, digest, Report.Count(0), site, ImportHistory.Purpose.Apply)
      value <- pending.toRight(NonEmptyVector.one(History.Refused.InvalidState))
      report <- ReportRow.imported(value.merge.report)
    yield
      val header = value.merge.header
      val json = ReportRow.Json.encoded(report)
      val resolution = ResolutionRow.Json.of(resolutions)
      val hash = plan.hash
      val _ = sql"""INSERT INTO merges(id, bundle_id, bundle_sha256, from_instance, from_label, applied_at,
        report, plan_hash, backup, resolutions)
        VALUES (${header.id}, ${header.bundleId}, ${header.bundleSha256}, ${header.from.id}, ${header.from.label},
          ${header.appliedAt}, $json::jsonb, $hash, $backup, $resolution::jsonb)""".update.written
      value.entries.foreach { row =>
        val kind = row.kind.record
        val decision = StoredApplyJournal.Word.of(row.decision)
        val _ = sql"""INSERT INTO merge_ledger(foreign_uid, kind, merge_id, foreign_rev, local_uid,
          local_rev_after, decision, recorded_at)
          VALUES (${row.foreignUid}, $kind, ${row.mergeId}, ${row.foreignRev}, ${row.localUid},
            ${row.localRevAfter}, $decision, ${row.recordedAt})
          ON CONFLICT(foreign_uid) DO UPDATE SET kind = EXCLUDED.kind, merge_id = EXCLUDED.merge_id,
            foreign_rev = EXCLUDED.foreign_rev, local_uid = EXCLUDED.local_uid,
            local_rev_after = EXCLUDED.local_rev_after, decision = EXCLUDED.decision,
            recorded_at = EXCLUDED.recorded_at""".update.written
      }
      plan.issues.remember.foreach { (issue, choice) =>
        val decision = choice.wire
        val _ = sql"""INSERT INTO merge_decisions(issue_id, decision, merge_id, decided_at)
          VALUES ($issue, $decision, ${header.id}, ${header.appliedAt})
          ON CONFLICT(issue_id) DO UPDATE SET decision = EXCLUDED.decision, merge_id = EXCLUDED.merge_id,
            decided_at = EXCLUDED.decided_at""".update.written
      }
      header.id

  def finish(report: Report, digest: Bundle.Digest, creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit] =
    val _ = creator
    report.mergeId
      .fold[Either[Problems, Unit]](Right(())) { id =>
        for
          historical <- report.forHistory
          stored <- ReportRow.applied(historical)
          json = ReportRow.Json.encoded(stored)
          count = sql"UPDATE merges SET report = $json::jsonb WHERE id = $id".update.written
          _ <- Either.cond(count == 1, (), NonEmptyVector.one(History.Refused.InvalidState))
        yield ()
      }
      .map { _ =>
        val _ = sql"DELETE FROM merge_sessions WHERE bundle = $digest".update.written
      }

object StoredApplyJournal:
  private object Word extends Newtype[String, Pure]:
    def of(value: BundlePlan.Decision): T = carry(value.toString)
