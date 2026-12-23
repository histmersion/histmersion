package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunService
import domain.automation.managers.Manager
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.ingest.Ingest
import domain.library.sources.SourceService
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.jobs.RunJobs
import util.runtime.{Live, Serial}

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class AutoEnrichment(
    sources: SourceService,
    runs: RunService,
    dispatch: AutoEnrichment.Dispatch,
    settings: Live[AutoEnrich.Settings],
    answers: Answers,
    serial: Serial
) extends Ingest.Enrichment:
  def stored(citekey: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Option[Ingest.Note]] =
    serial {
      val policy = settings.current
      if policy.agents == AutoEnrich.Switch.Off || policy.autoEnrich == AutoEnrich.Switch.Off then Right(None)
      else
        val result = for
          source <- sources.get(citekey)
          findings <- sources.findings(source.citekey)
          previous <- runs.previous(RunJobs.Pipeline("enrich-source"), RunJobs.Target.lift.carried(source.citekey))
          facts = AutoEnrich.Facts(
            Finding.Count.of(findings),
            source.notes,
            previous.toVector
              .map(run => AutoEnrich.PriorRun(run.row.id, run.state, run.row.dry))
          )
          note <- AutoEnrich.decide(policy, facts) match
            case AutoEnrich.Off           => Right(None)
            case AutoEnrich.Enriched(why) => Right(Some(AutoEnrichment.Text.skipped(why)))
            case AutoEnrich.Ready         =>
              dispatch
                .ready()
                .flatMap(_ => dispatch.start(source.citekey, creator))
                .map(id => Some(AutoEnrichment.Text.queued(id)))
        yield note
        Right(result.fold(problems => Some(AutoEnrichment.Text.failed(problems, answers)), identity))
    }

object AutoEnrichment:
  trait Dispatch extends SharedCapability:
    def ready(): Either[Problems, Unit]
    def start(citekey: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Queued]

  enum Queued derives CanEqual:
    case Run(id: Id[RunJobs.Row])
    case Item(id: Manager.Item.Id, manager: Manager.State)

  private object Text extends Newtype[String, Pure]:
    def queued(found: Queued): Ingest.Note = found match
      case Queued.Run(id)           => Ingest.Note.lift.carried(carry(s"enrichment queued: run ${id.shown}"))
      case Queued.Item(id, manager) =>
        Ingest.Note.lift.carried(
          carry(s"enrichment queued: item ${id.shown} of the enrich manager (${manager.wire.shown})")
        )
    def failed(problems: Problems, answers: Answers): Ingest.Note = Ingest.Note.lift.carried(
      carry(
        "enrichment not queued: " + problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")
      )
    )
    def skipped(why: AutoEnrich.Rationale): Ingest.Note =
      val reason = why match
        case AutoEnrich.Rationale.Findings(count) =>
          s"it already has ${count.shown} finding${if count == Finding.Count(1) then "" else "s"}"
        case AutoEnrich.Rationale.Notes        => "it already has notes"
        case AutoEnrich.Rationale.RunLive(run) => s"enrich-source run ${run.id.shown} is ${run.state.wire.shown}"
      Ingest.Note.lift.carried(carry(s"enrichment not queued: $reason"))
