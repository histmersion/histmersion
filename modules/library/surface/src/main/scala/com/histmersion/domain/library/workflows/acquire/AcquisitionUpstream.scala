package com.histmersion
package domain.library.workflows.acquire

import domain.automation.agents.RunService
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{Discovery, Recheck, Scholarly, Sweeping, Work, Worklist}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import util.jobs.RunJobs
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

final class AcquisitionUpstream(
    sweep: Option[Sweeping],
    discovery: Discovery,
    authorizer: Authorizer,
    answers: Answers,
    settings: Live[AcquisitionSweep.Settings]
) extends AcquisitionSweep.Upstream:
  def discover(run: RunService.Record, loaded: AcquisitionSweep.Loaded): Either[Problems, AcquisitionSweep.Search] =
    authorizer.lend(Grant.LibraryWrite, run.row.starter.getOrElse(Principal.Anonymous)) {
      sweep match
        case None            => live(loaded)
        case Some(connected) =>
          connected
            .prepared(
              Worklist.Goal.lift.carried(run.row.target),
              if run.row.dry == RunJobs.Dry.Yes then Recheck.Mode.DryRun else Recheck.Mode.Apply,
              AcquisitionSweep.creator
            )
            .fold(_ => live(loaded), AcquisitionSweep.Search.Stored(_))
    }

  private def live(loaded: AcquisitionSweep.Loaded): AcquisitionSweep.Search =
    val limit = settings.current.perQuery
    val found = loaded.queries.map(query =>
      query -> discovery.search(
        Discovery.Asked(
          Work.Written.lift.carried(query),
          None,
          Scholarly.Sort.Relevance,
          Some(limit),
          Discovery.Held.All
        )
      )
    )
    AcquisitionSweep.Search.Live(
      found.flatMap((query, result) =>
        result.toOption.toVector.flatMap(_.works.map(work => AcquisitionSweep.Found(query, work.work)))
      ),
      found.collect { case (query, Left(problems)) => AcquisitionUpstream.Text.failed(query, problems, answers) }
    )

object AcquisitionUpstream:
  private object Text extends Newtype[String, Pure]:
    def failed(query: AcquisitionSweep.Text, problems: Problems, answers: Answers): AcquisitionSweep.Text =
      AcquisitionSweep.Text.lift.carried(
        carry(
          s"discover '${query.shown}': ${problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")}"
        )
      )
