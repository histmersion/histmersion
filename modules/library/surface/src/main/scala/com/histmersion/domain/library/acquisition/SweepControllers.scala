package com.histmersion
package domain.library.acquisition

import api.library.acquisition.{Candidate as WireCandidate, Rechecked, Swept, Worklist as WireWorklist}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class SweepControllers(sweeping: Sweeping) extends SharedCapability:
  def run(input: Swept.Asked, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Swept] =
    input.goal.toRight(NonEmptyVector.one(Sweeping.Problem.GoalRequired)).flatMap { goal =>
      sweeping
        .sweep(
          Worklist.Goal.lift.carried(goal),
          if input.dryRun.contains(Rechecked.DryRun(literal = true)) then Recheck.Mode.DryRun else Recheck.Mode.Apply,
          creator
        )
        .map { report =>
          Swept(
            goal = goal,
            watches = report.watches.map(AcquisitionControllers.watch),
            found = WireCandidate.Count.lift.carried(report.found),
            added = WireCandidate.Count.lift.carried(report.added),
            again = WireCandidate.Count.lift.carried(report.again),
            skipped = report.skipped
              .map((why, count) =>
                (why match
                  case Sweeping.Skipped.NoDoi     => Swept.Reason("no DOI")
                  case Sweeping.Skipped.Retracted => Swept.Reason("retracted")
                  case Sweeping.Skipped.Known     => Swept.Reason("in the corpus or queued")
                ) -> WireCandidate.Count.lift.carried(count)
              )
              .toMap,
            unseen = WireCandidate.Count.lift.carried(report.unseen),
            dryRun = if report.mode == Recheck.Mode.DryRun then Rechecked.DryRun(literal = true)
            else Rechecked.DryRun(literal = false),
            notes = SweepControllers.notes(report)
          )
        }
    }

object SweepControllers:
  private def notes(report: Sweeping.Report): Vector[WireWorklist.Label] =
    val failed: Vector[Candidate.Index] = report.watches.filter(_.lastError.isDefined).map(_.key.index).distinct.sorted
    failed.map(index =>
      Note.of(
        index,
        Candidate.Count.ofSize(report.watches.filter(watch => watch.key.index == index && watch.lastError.isDefined))
      )
    )
  private object Note extends Newtype[String, Pure]:
    def of(index: Candidate.Index, count: Candidate.Count): WireWorklist.Label =
      val text: T = carry(
        s"$index not asked this sweep: $count watch(es) keep their watermarks and are read next sweep"
      )
      WireWorklist.Label.lift.carried(text)
