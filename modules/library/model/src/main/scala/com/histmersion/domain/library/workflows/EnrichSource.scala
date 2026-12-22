package com.histmersion
package domain.library.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunProgram, RunService, RunSteps}
import domain.automation.models.ModelStep
import domain.automation.workflows.WorkflowDefinition
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.acquisition.{Assessment, Deposited, Work}
import domain.library.findings.Finding
import domain.library.sources.{Body, Source}
import util.jobs.RunJobs

import java.time.Duration

import scala.caps.SharedCapability

final class EnrichSource(
    owner: EnrichSource.Owner,
    planner: EnrichSource.Planner,
    upstream: EnrichSource.Upstream,
    codecs: EnrichSource.Codecs
) extends RunProgram:
  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(EnrichSource.definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(EnrichSource.definition.version)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    val attribution = EnrichSource.creator
    for
      loaded <- steps.code(Checkpoint.Name("load"), codecs.loaded)(_ => owner.load(record))
      _ <- steps.fetched(Checkpoint.Name("metadata"), codecs.metadata)(_ => Right(upstream.metadata(record, loaded))) {
        (read, _) => owner.metadata(record, loaded, read, steps.observations)
      }
      classified <- steps.restored(Checkpoint.Name("classify"), codecs.classified)(
        planner.classify(record, loaded, models)
      )
      _ <- warnings(classified.warnings, steps)
      verified <- loaded.windows.foldLeft[Either[RunSteps.Halt, Vector[EnrichmentCheck.Verified]]](Right(Vector.empty)) {
        (before, window) =>
          for
            found <- before
            checked <- steps.restored(planner.name(window), codecs.verified)(
              planner.findings(record, loaded, classified.value, window, found, models)
            )
            _ <- warnings(checked.warnings, steps)
          yield found ++ checked.value.findings
      }
      geocoded <- steps.code(Checkpoint.Name("geocode"), codecs.geocoded)(_ =>
        owner.geocode(record, verified, steps.observations)
      )
      notes <- steps.restored(Checkpoint.Name("notes"), codecs.notes)(
        planner.notes(record, loaded, classified.value, verified, models)
      )
      patched <- steps.code(Checkpoint.Name("patch"), codecs.patched)(writes =>
        owner.patch(record, loaded, classified.value, geocoded, notes, writes)(using attribution)
      )
      _ <- steps.fetched(Checkpoint.Name("refs"), codecs.upstreamed)(_ => Right(upstream.references(record, loaded))) {
        (read, writes) => owner.references(record, loaded, read, writes, steps.observations)(using attribution)
      }
      assessed <- steps.fetched(Checkpoint.Name("assess"), codecs.upstreamed)(_ =>
        Right(upstream.assess(record, loaded))
      ) { (read, writes) =>
        owner.assess(record, loaded, read, writes, steps.observations)(using attribution)
      }
      routed <- steps.code(Checkpoint.Name("status"), codecs.status)(writes =>
        owner.status(record, loaded, classified.value, patched, assessed, writes, steps.observations)(using attribution)
      )
      _ <- steps.code(Checkpoint.Name("close"), codecs.closed)(writes =>
        owner.close(record, loaded, patched, routed, writes, steps.observations)(using attribution)
      )
    yield ()

  private def warnings(values: Vector[EnrichmentCheck.Text], steps: RunSteps): Either[RunSteps.Halt, Unit] =
    values.foldLeft[Either[RunSteps.Halt, Unit]](Right(()))((before, warning) =>
      before.flatMap(_ =>
        steps.observations.warning(RunJobs.Warning.lift.carried(warning)).left.map(RunSteps.Halt.Fail(_))
      )
    )

object EnrichSource:
  final case class Settings(
      head: Body.Length,
      windowChars: Enrichment.Window.Chars,
      maxWindows: Enrichment.Window.Count,
      minimum: Enrichment.Minimum,
      maximum: EnrichmentCheck.MaximumYear,
      guards: EnrichmentCheck.Guards,
      steps: ModelStep.Limits,
      limit: Duration,
      upstream: Network
  )

  enum Network derives CanEqual:
    case Enabled, Disabled

  enum Refused extends Problem derives CanEqual:
    case NoText(citekey: Citekey)
    def outcome: Outcome = Outcome.Usage

  def creator: Creator = Creator.Automated(
    plugin = Creator.Part.Known(Creator.Plugin("library")),
    workflow = Creator.Part.Known(Creator.Workflow("enrich-source")),
    agent = Creator.Part.Known(Creator.Agent.RunModels(None)),
    surface = Creator.Part.Known(Creator.Surface.Internal)
  )

  def definition: WorkflowDefinition = Definition()

  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("enrich-source")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(2)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Source
    def roles: Vector[AgentRole] = Vector(AgentRole.Extractor)
    def definitions: Vector[AgentDefinition[?]] =
      Vector(AgentDefinition.EnrichClassify, AgentDefinition.EnrichFindings, AgentDefinition.EnrichNotes)
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "read one source and propose its summary, classification, period, findings (each with a verbatim quote) and notes; code verifies and patches"
    )

  enum Filled derives CanEqual:
    case Yes, No
  enum Ran derives CanEqual:
    case Yes, No
  enum Retracted derives CanEqual:
    case Yes, No

  final case class Loaded(
      citekey: Citekey,
      title: Source.Title,
      authors: Vector[Source.Author],
      year: Option[Year],
      venue: Option[Source.Venue],
      status: Source.Status,
      hasSummary: Filled,
      hasNotes: Filled,
      hasPeriod: Filled,
      period: Option[Period],
      topics: Vector[Source.Topic],
      regions: Vector[Source.Region],
      existingClaims: Vector[Finding.Claim],
      updatedAt: Source.Time,
      head: Body.Text,
      windows: Vector[Enrichment.Window],
      tags: Vector[Source.Tag],
      doi: Option[Work.Doi]
  ) derives CanEqual

  final case class Metadata(checked: Ran, differences: Vector[EnrichmentCheck.Text], note: Option[EnrichmentCheck.Text])
  final case class Choice(
      claim: Finding.Claim,
      asked: Finding.Region,
      placeId: Option[Place.Id],
      label: Option[Place.Label],
      approximate: Option[EnrichmentCheck.Text]
  )
  final case class Geocoded(findings: Vector[Finding.Input], choices: Vector[Choice])
  final case class Patched(
      findingsAdded: EnrichmentCheck.Count,
      fieldsSet: Vector[EnrichmentCheck.Text],
      statusProposal: Option[EnrichmentCheck.Text]
  )
  final case class Upstreamed(ran: Ran, summary: EnrichmentCheck.Text, retracted: Retracted)
  final case class Routed(
      applied: Option[EnrichmentCheck.Text],
      approval: Option[EnrichmentCheck.Text],
      note: EnrichmentCheck.Text
  )
  final case class Closed(
      line: RunJobs.Progress,
      lint: Vector[EnrichmentCheck.Text],
      acquire: Option[EnrichmentCheck.Text]
  )

  enum Read[+A]:
    case Skipped(why: EnrichmentCheck.Text)
    case Failed(problems: Problems)
    case Found(value: A)

  trait Planner extends SharedCapability:
    def name(window: Enrichment.Window): Checkpoint.Name
    def classify(
        record: RunService.Record,
        loaded: Loaded,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, EnrichmentCheck.Checked[EnrichmentCheck.Classified]]
    def findings(
        record: RunService.Record,
        loaded: Loaded,
        classified: EnrichmentCheck.Classified,
        window: Enrichment.Window,
        before: Vector[EnrichmentCheck.Verified],
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, EnrichmentCheck.Checked[EnrichmentCheck.VerifiedFindings]]
    def notes(
        record: RunService.Record,
        loaded: Loaded,
        classified: EnrichmentCheck.Classified,
        findings: Vector[EnrichmentCheck.Verified],
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, Source.Notes]

  trait Upstream extends SharedCapability:
    def metadata(record: RunService.Record, loaded: Loaded): Read[Work]
    def references(record: RunService.Record, loaded: Loaded): Read[Deposited.Listed]
    def assess(record: RunService.Record, loaded: Loaded): Read[Assessment]

  trait Owner:
    def load(record: RunService.Record): Either[Problems, Loaded]
    def metadata(
        record: RunService.Record,
        loaded: Loaded,
        read: Read[Work],
        observations: RunSteps.Observations
    ): Either[Problems, Metadata]
    def geocode(
        record: RunService.Record,
        findings: Vector[EnrichmentCheck.Verified],
        observations: RunSteps.Observations
    ): Either[Problems, Geocoded]
    def patch(
        record: RunService.Record,
        loaded: Loaded,
        classified: EnrichmentCheck.Classified,
        geocoded: Geocoded,
        notes: Source.Notes,
        writes: RunSteps.Writes
    )(using Creator): Either[Problems, Patched]
    def references(
        record: RunService.Record,
        loaded: Loaded,
        read: Read[Deposited.Listed],
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Upstreamed]
    def assess(
        record: RunService.Record,
        loaded: Loaded,
        read: Read[Assessment],
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Upstreamed]
    def status(
        record: RunService.Record,
        loaded: Loaded,
        classified: EnrichmentCheck.Classified,
        patched: Patched,
        assessed: Upstreamed,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Routed]
    def close(
        record: RunService.Record,
        loaded: Loaded,
        patched: Patched,
        routed: Routed,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Closed]

  trait Codecs:
    def classification: RunSteps.Codec[EnrichmentCheck.Classification]
    def findings: RunSteps.Codec[EnrichmentCheck.Findings]
    def notesAnswer: RunSteps.Codec[Source.Notes]
    def loaded: RunSteps.Codec[Loaded]
    def metadata: RunSteps.Codec[Metadata]
    def classified: RunSteps.Codec[EnrichmentCheck.Checked[EnrichmentCheck.Classified]]
    def verified: RunSteps.Codec[EnrichmentCheck.Checked[EnrichmentCheck.VerifiedFindings]]
    def geocoded: RunSteps.Codec[Geocoded]
    def notes: RunSteps.Codec[Source.Notes]
    def patched: RunSteps.Codec[Patched]
    def upstreamed: RunSteps.Codec[Upstreamed]
    def status: RunSteps.Codec[Routed]
    def closed: RunSteps.Codec[Closed]
