package com.histmersion
package domain.library.managers

import api.library.acquisition.{
  BacklogRepaired,
  Candidate as WireCandidate,
  Rechecked,
  Worklist as WireWorklist
}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class BacklogControllers(repair: BacklogRepair) extends SharedCapability:
  def repairAcquire(input: BacklogRepaired.Asked, creator: Creator)(using
      Granted.LibraryWrite
  ): Either[Problems, BacklogRepaired] =
    val mode =
      if input.dryRun.contains(Rechecked.DryRun(literal = true)) then IngestBacklog.Repair.Mode.DryRun
      else IngestBacklog.Repair.Mode.Apply
    repair
      .repair(mode, IngestBacklog.Repair.By.named(input.by.map(IngestBacklog.Repair.By.lift.carried(_))))(using creator)
      .map(BacklogControllers.wire)

object BacklogControllers:
  private def wire(report: IngestBacklog.Repair.Report): BacklogRepaired =
    BacklogRepaired(
      dryRun = report.mode match
        case IngestBacklog.Repair.Mode.DryRun => Rechecked.DryRun(literal = true)
        case IngestBacklog.Repair.Mode.Apply  => Rechecked.DryRun(literal = false),
      moved = WireCandidate.Count.lift.carried(report.moved),
      removed = WireCandidate.Count.lift.carried(report.removed),
      kept = WireCandidate.Count.lift.carried(report.kept),
      untouched = WireCandidate.Count.lift.carried(report.untouched),
      rows = report.rows.map(row =>
        BacklogRepaired.Row(
          item = WireWorklist.Id.lift.carried(row.item),
          doi = WireCandidate.Doi.lift.carried(row.doi),
          goal = row.goal.map(WireWorklist.Goal.lift.carried(_)),
          watcher = WireWorklist.Label.lift.carried(row.watcher),
          action = Words.action(row.action),
          detail = Words.detail(row.action),
          backlogItem = row.action match
            case IngestBacklog.Repair.Action.Move(entry) => entry.map(BacklogRepaired.Entry.lift.carried(_))
            case IngestBacklog.Repair.Action.Remove(_) | IngestBacklog.Repair.Action.Keep(_) => None
        )
      ),
      backlog = WireCandidate.Count.lift.carried(report.backlog)
    )

  private object Words extends Newtype[String, Pure]:
    private def label(text: String): WireWorklist.Label = WireWorklist.Label.lift.carried(carry(text))
    def action(action: IngestBacklog.Repair.Action): WireWorklist.Label = action match
      case IngestBacklog.Repair.Action.Move(_)   => WireWorklist.Label("move")
      case IngestBacklog.Repair.Action.Remove(_) => WireWorklist.Label("remove")
      case IngestBacklog.Repair.Action.Keep(_)   => WireWorklist.Label("keep")
    def detail(action: IngestBacklog.Repair.Action): WireWorklist.Label = action match
      case IngestBacklog.Repair.Action.Move(_)         => WireWorklist.Label("legal open access")
      case IngestBacklog.Repair.Action.Remove(citekey) => label(s"in the corpus already: [[${citekey.shown}]]")
      case IngestBacklog.Repair.Action.Keep(why)       =>
        why match
          case IngestBacklog.Repair.Kept.NoLegalCopyKnown =>
            WireWorklist.Label("no legal open-access copy known: it stays on the acquisition list")
          case IngestBacklog.Repair.Kept.WatcherGone(watcher) =>
            label(s"its watcher ${watcher.shown} no longer exists")
          case IngestBacklog.Repair.Kept.WatcherManual(watcher) =>
            label(s"its watcher ${watcher.shown} does not auto-ingest")
          case IngestBacklog.Repair.Kept.SettledBefore(entry) =>
            label(s"its watcher settled backlog entry #${entry.shown} for this work before (a person skipped it)")
