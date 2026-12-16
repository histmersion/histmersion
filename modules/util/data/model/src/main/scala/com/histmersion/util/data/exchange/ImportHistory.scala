package com.histmersion
package util.data.exchange

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

trait ImportHistory extends SharedCapability:
  def record(plan: MergePlanner.Result, digest: Bundle.Digest, blobs: Report.Count, creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Option[Id[History.Merge]]]

object ImportHistory:
  private[data] enum Purpose derives CanEqual:
    case Import, Apply

  final private[exchange] case class Pending(merge: History.Merge, entries: Vector[History.Entry])

  private[exchange] def pending(
      plan: MergePlanner.Result,
      existing: MergeHistory.State,
      digest: Bundle.Digest,
      blobs: Report.Count,
      site: Carried.Site,
      purpose: Purpose = Purpose.Import
  ): Either[Problems, Option[Pending]] =
    val rows =
      if plan.manifest.instance.id == plan.here.id then Vector.empty
      else
        plan.rows.flatMap { row =>
          row.decision
            .ledger(foreign = row.line.foreignRev, localized = row.line.rev, row.localRev, row.line.presence)
            .filterNot(next => existing.ledger.get(row.line.foreign).exists(_.revision == next))
            .map(row -> _)
        }
    if plan.problems.nonEmpty || plan.issues.errors.nonEmpty || purpose == Purpose.Import && plan.needsApply.nonEmpty ||
      plan.issues.issues.exists(value =>
        value.issue.severity == PlanQuestions.Severity.Blocking && value.condition.isEmpty && value.decision.isEmpty
      )
    then Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
    else if purpose == Purpose.Import && rows.isEmpty && !plan.rows.exists(
        _.decision.effect == BundlePlan.Effect.WriteRow
      )
    then Right(None)
    else
      val id = site.ids.next[History.Merge]()
      val at = Bundle.Time.now(site.clock)
      val header = History.Header(id, plan.manifest.bundleId, digest, plan.manifest.instance, at, None, None)
      val entries = rows.map { (row, next) =>
        History.Entry(
          foreignUid = row.line.foreign,
          row.line.kind,
          id,
          next.foreign,
          localUid = row.line.uid,
          next.after,
          row.decision,
          at
        )
      }
      Right(Some(Pending(History.Merge(header, reported(plan, blobs), None), entries)))

  def reported(plan: MergePlanner.Result, blobs: Report.Count): Report =
    import BundlePlan.Decision
    val counts = Kind.values.toVector.flatMap { kind =>
      val decisions = plan.rows.filter(_.line.kind == kind).map(_.decision)
      Option.when(decisions.nonEmpty)(
        Report.Counts(
          kind,
          inserted = Report.Count.of(decisions.count(_ == Decision.Insert)),
          updated = Report.Count.of(decisions.count(_ == Decision.FastForward)),
          unchanged =
            Report.Count.of(decisions.count(value => value == Decision.Unchanged || value == Decision.RecordTombstone)),
          keptLocal = Report.Count.of(
            decisions.count(value => value == Decision.KeepLocal || value == Decision.Kept || value == Decision.Skip)
          ),
          conflicts = Report.Count.of(decisions.count(_ == Decision.Conflict)),
          deleted = Report.Count.of(decisions.count(_ == Decision.Delete)),
          skippedDeleted = Report.Count.of(decisions.count(_ == Decision.SkipDeleted)),
          held = Report.Count.of(decisions.count(_ == Decision.Held))
        )
      )
    }
    Report(
      plan.manifest.bundleId,
      plan.manifest.instance,
      Report.Status.Applied,
      counts,
      Vector.empty,
      plan.merge.notes,
      None,
      Some(plan.issues.issues.map { value =>
        val issue = value.issue
        Report.Question(
          issue.id,
          issue.kind,
          issue.severity,
          issue.entity,
          issue.title,
          left = issue.left,
          right = issue.right,
          issue.rationale,
          issue.options,
          issue.suggested,
          value.condition,
          value.decision,
          issue.detail
        )
      }),
      Report.Mode.Imported(
        Report.Preview.Apply,
        blobs,
        plan.issues.issues
          .filter(value =>
            value.issue.kind == PlanQuestions.Kind.ChangedBothSides || value.issue.kind == PlanQuestions.Kind.DeletedThereChangedHere
          )
          .map(Text.conflict),
        Some(plan.hash)
      )
    )

  final class InMemory(state: SharedState[History.State], previous: SharedState[MergeHistory.State], site: Carried.Site)
      extends ImportHistory:
    def record(plan: MergePlanner.Result, digest: Bundle.Digest, blobs: Report.Count, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Option[Id[History.Merge]]] = state.joined {
      val _ = creator
      previous.joined {
        pending(plan, previous.get(), digest, blobs, site).flatMap {
          case None        => Right(None)
          case Some(value) =>
            val before = state.get()
            val replaced = value.entries.map(_.foreignUid).toSet
            History.State
              .of(
                before.merges :+ value.merge,
                before.decisions,
                before.entries.filterNot(row => replaced(row.foreignUid)) ++ value.entries
              )
              .map { next =>
                state.set(next)
                val ledger = value.entries
                  .map(row =>
                    row.foreignUid -> MergePlanner
                      .LedgerEntry(row.localUid, BundlePlan.Ledger(row.foreignRev, row.localRevAfter))
                  )
                  .toMap
                val _ = previous.updateAndGet(_.modify(_.ledger).using(_ ++ ledger))
                Some(value.merge.header.id)
              }
        }
      }
    }

  private object Text extends Newtype[String, Pure]:
    def conflict(value: PlanQuestions.Resolved): PlanQuestions.Text =
      val issue = value.issue
      val label = issue.right.orElse(issue.left).map(_.label).map(value => unwrap(lift.carried(value)))
      val decision = value.decision.fold(" — open")(value => " — decided " + unwrap(lift.carried(value.choice.wire)))
      PlanQuestions.Text.lift.carried(
        carry(
          (Vector(unwrap(lift.carried(issue.id)), unwrap(lift.carried(issue.entity.record))) ++ label)
            .mkString(" ") + " — " +
            unwrap(lift.carried(issue.title)) + decision
        )
      )
