package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import util.data.stored.exchange.ReportRow
import util.database.Sql.written

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure

final class StoredImportHistory(site: Carried.Site) extends ImportHistory:
  import StoredImportHistory.Word
  def record(plan: MergePlanner.Result, digest: Bundle.Digest, blobs: Report.Count, creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Option[Id[History.Merge]]] =
    val _ = creator
    for
      existing <- StoredPlans().snapshot
      next <- ImportHistory.pending(plan, existing, digest, blobs, site)
      recorded <- next match
        case None        => Right(None)
        case Some(value) =>
          ReportRow.imported(value.merge.report).map { report =>
            val header = value.merge.header
            val json = ReportRow.Json.encoded(report)
            val _ =
              sql"""INSERT INTO merges(id, bundle_id, bundle_sha256, from_instance, from_label, applied_at, report)
              VALUES (${header.id}, ${header.bundleId}, ${header.bundleSha256}, ${header.from.id}, ${header.from.label},
                ${header.appliedAt}, $json::jsonb)""".update.written
            value.entries.foreach { row =>
              val kind = row.kind.record
              val decision = Word.of(row.decision)
              val _ = sql"""INSERT INTO merge_ledger(foreign_uid, kind, merge_id, foreign_rev, local_uid,
                local_rev_after, decision, recorded_at)
                VALUES (${row.foreignUid}, $kind, ${row.mergeId}, ${row.foreignRev}, ${row.localUid},
                  ${row.localRevAfter}, $decision, ${row.recordedAt})
                ON CONFLICT(foreign_uid) DO UPDATE SET kind = EXCLUDED.kind, merge_id = EXCLUDED.merge_id,
                  foreign_rev = EXCLUDED.foreign_rev, local_uid = EXCLUDED.local_uid,
                  local_rev_after = EXCLUDED.local_rev_after, decision = EXCLUDED.decision,
                  recorded_at = EXCLUDED.recorded_at""".update.written
            }
            Some(header.id)
          }
    yield recorded

object StoredImportHistory:
  private object Word extends Newtype[String, Pure]:
    def of(value: BundlePlan.Decision): T = carry(value.toString)
