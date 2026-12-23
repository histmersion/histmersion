package com.histmersion
package domain.library.workflows.enrich

import api.library.agents.EnrichmentAnswer
import domain.automation.agents.{
  AgentDefinition,
  Checkpoint,
  RunOptions,
  RunProgram,
  RunSelection,
  RunService,
  RunSteps,
  StepState
}
import domain.automation.agents.generation.{Canonical, Definition, ToolStyle}
import domain.automation.models.{Answer, Message, ToolLoop}
import domain.kernel.problem.Problems
import domain.library.findings.Finding
import domain.library.sources.Source
import domain.library.workflows.{Enrichment, EnrichmentCheck, EnrichSource}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

final class Planner(
    canonical: Canonical.Source,
    classification: Answer[EnrichmentCheck.Classification],
    findingsAnswer: Answer[EnrichmentCheck.Findings],
    notesAnswer: Answer[Source.Notes],
    codecs: EnrichSource.Codecs,
    settings: Live[EnrichSource.Settings],
    selection: RunSelection,
    lookup: Planner.Lookup
) extends EnrichSource.Planner:
  def name(window: Enrichment.Window): Checkpoint.Name = Planner.Text.name(window)

  def classify(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, EnrichmentCheck.Checked[EnrichmentCheck.Classified]] =
    val maximum = settings.current.maximum
    ask(
      record,
      AgentDefinition.EnrichClassify,
      Checkpoint.Name("classify"),
      _ => Planner.Text.classify(loaded),
      classification,
      raw = codecs.classification,
      codec = codecs.classified,
      models
    )((answer, round) => EnrichmentCheck.classification(answer, maximum, round).left.map(RunSteps.Rejection.plain))

  def findings(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      classified: EnrichmentCheck.Classified,
      window: Enrichment.Window,
      before: Vector[EnrichmentCheck.Verified],
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, EnrichmentCheck.Checked[EnrichmentCheck.VerifiedFindings]] =
    for
      places <- lookup.places(record).left.map(RunSteps.Halt.Fail(_))
      config = settings.current
      result <- ask(
        record,
        AgentDefinition.EnrichFindings,
        name(window),
        notes => Planner.Text.findings(loaded, window, notes),
        findingsAnswer,
        raw = codecs.findings,
        codec = codecs.verified,
        models
      )((answer, round) =>
        EnrichmentCheck.checkedFindings(
          answer,
          window,
          config.minimum,
          config.maximum,
          loaded.period.orElse(classified.period),
          loaded.existingClaims.toSet ++ before.map(_.claim),
          config.guards,
          places,
          round
        )
      )
    yield result

  def notes(
      record: RunService.Record,
      loaded: EnrichSource.Loaded,
      classified: EnrichmentCheck.Classified,
      findings: Vector[EnrichmentCheck.Verified],
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, Source.Notes] =
    for
      links <- lookup.links(record).left.map(RunSteps.Halt.Fail(_))
      result <- ask(
        record,
        AgentDefinition.EnrichNotes,
        Checkpoint.Name("notes"),
        _ => Planner.Text.notes(loaded, classified, findings),
        notesAnswer,
        raw = codecs.notesAnswer,
        codec = codecs.notes,
        models
      )((answer, _) => EnrichmentCheck.notes(answer, links).left.map(RunSteps.Rejection.plain))
    yield result

  private def ask[Ts <: Tuple, A, B](
      record: RunService.Record,
      agent: AgentDefinition[Ts],
      name: Checkpoint.Name,
      prompt: Vector[RunOptions.Text] -> Message.Text,
      answer: Answer[A],
      raw: RunSteps.Codec[A],
      codec: RunSteps.Codec[B],
      models: RunProgram.Models^
  )(validate: (A, RunSteps.Round) -> Either[RunSteps.Rejection, B]): Either[RunSteps.Halt, B] =
    for
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      definition <- current.definitions
        .find(_.name == agent.name)
        .toRight(
          RunSteps.Halt.Fail(
            NonEmptyVector.one(Definition.Refused(Definition.File.lift.carried(agent.name), Definition.Flaw.Unreadable))
          )
        )
      selected <- selection.forRun(record, definition.role)
      system <- current.system(definition, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      config = settings.current
      result <- models.diagnosedFor(
        agent,
        definition.role,
        name,
        selected.model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = prompt(selected.options.notes),
          tools = Vector.empty,
          answer = answer,
          maxIterations = ToolLoop.Iteration.lift.carried(definition.maxTurns),
          maxTokens = config.steps.maxTokens
        ),
        raw,
        codec,
        StepState.MaxRetries.lift.carried(config.steps.retries),
        config.limit,
        definition.tools.filter(agent.tools.contains)
      )(validate)
    yield result

object Planner:
  private given sourceSummary: Transformer[EnrichmentAnswer.Text, Source.Summary] = Source.Summary.lift.carried(_)
  private given topic: Transformer[EnrichmentAnswer.Text, Source.Topic] = Source.Topic.lift.carried(_)
  private given sourceRegion: Transformer[EnrichmentAnswer.Text, Source.Region] = Source.Region.lift.carried(_)
  private given sourceTag: Transformer[EnrichmentAnswer.Text, Source.Tag] = Source.Tag.lift.carried(_)
  private given claim: Transformer[EnrichmentAnswer.Text, Finding.Claim] = Finding.Claim.lift.carried(_)
  private given quote: Transformer[EnrichmentAnswer.Text, Enrichment.Quote] = Enrichment.Quote.lift.carried(_)
  private given findingRegion: Transformer[EnrichmentAnswer.Text, Finding.Region] = Finding.Region.lift.carried(_)
  private given periodName: Transformer[EnrichmentAnswer.Text, Finding.PeriodName] = Finding.PeriodName.lift.carried(_)
  private given findingTag: Transformer[EnrichmentAnswer.Text, Finding.Tag] = Finding.Tag.lift.carried(_)
  private given proposal: Transformer[EnrichmentAnswer.Finding, EnrichmentCheck.Proposal] =
    _.into[EnrichmentCheck.Proposal]
      .withFieldComputed(_.tags, _.tags.getOrElse(Vector.empty).transformInto[Vector[Finding.Tag]])
      .transform

  trait Lookup:
    def places(record: RunService.Record): Either[Problems, EnrichmentCheck.Places]
    def links(record: RunService.Record): Either[Problems, EnrichmentCheck.Links]

  def classificationShape: Answer.Shape = Answer.Shape(
    Answer.Schema.lift.carried(ToolInput.document(summon[KindlingsSchema[EnrichmentAnswer.Classification]].schema)),
    None
  )
  def findingsShape: Answer.Shape = Answer.Shape(
    Answer.Schema.lift.carried(ToolInput.document(summon[KindlingsSchema[EnrichmentAnswer.Findings]].schema)),
    None
  )
  def notesShape: Answer.Shape = Answer.Shape(
    Answer.Schema.lift.carried(ToolInput.document(summon[KindlingsSchema[EnrichmentAnswer.Notes]].schema)),
    None
  )
  def classification(wire: Answer[EnrichmentAnswer.Classification]): Answer[EnrichmentCheck.Classification] =
    new Answer[EnrichmentCheck.Classification]:
      def shape: Answer.Shape = wire.shape
      def decode(text: Message.Text): Either[Answer.Decoding, EnrichmentCheck.Classification] =
        wire
          .decode(text)
          .map(
            _.into[EnrichmentCheck.Classification]
              .withFieldComputed(_.topics, _.topics.getOrElse(Vector.empty).transformInto[Vector[Source.Topic]])
              .withFieldComputed(_.regions, _.regions.getOrElse(Vector.empty).transformInto[Vector[Source.Region]])
              .withFieldComputed(_.tags, _.tags.getOrElse(Vector.empty).transformInto[Vector[Source.Tag]])
              .transform
          )
  def findings(wire: Answer[EnrichmentAnswer.Findings]): Answer[EnrichmentCheck.Findings] =
    new Answer[EnrichmentCheck.Findings]:
      def shape: Answer.Shape = wire.shape
      def decode(text: Message.Text): Either[Answer.Decoding, EnrichmentCheck.Findings] =
        wire
          .decode(text)
          .map(
            _.into[EnrichmentCheck.Findings]
              .withFieldComputed(
                _.findings,
                _.findings.getOrElse(Vector.empty).transformInto[Vector[EnrichmentCheck.Proposal]]
              )
              .transform
          )
  def notes(wire: Answer[EnrichmentAnswer.Notes]): Answer[Source.Notes] = new Answer[Source.Notes]:
    def shape: Answer.Shape = wire.shape
    def decode(text: Message.Text): Either[Answer.Decoding, Source.Notes] =
      wire.decode(text).map(value => Source.Notes.lift.carried(value.notes))

  private object Text extends Newtype[String, Pure]:
    def name(window: Enrichment.Window): Checkpoint.Name =
      Checkpoint.Name.lift.carried(carry(s"findings-${window.index.shown}"))
    def classify(loaded: EnrichSource.Loaded): Message.Text =
      message(
        s"Classify this source.\n\n${meta(loaded)}\n\nThe opening of its text:\n\n${data(loaded.head.shown)}",
        Vector.empty
      )
    def findings(loaded: EnrichSource.Loaded, window: Enrichment.Window, notes: Vector[RunOptions.Text]): Message.Text =
      message(
        s"Extract the findings of this stretch of the source.\n\n${meta(loaded)}\n" +
          window.heading.fold("")(heading => s"section: ${heading.shown}\n") +
          s"stretch ${window.index.shown} of ${loaded.windows.size.toString}\n\n${data(window.text.shown)}",
        notes
      )
    def notes(
        loaded: EnrichSource.Loaded,
        classified: EnrichmentCheck.Classified,
        findings: Vector[EnrichmentCheck.Verified]
    ): Message.Text =
      message(
        s"Write the notes for [[${loaded.citekey.shown}]].\n\n${meta(loaded)}\n\nsummary: ${classified.summary.shown}\n\nverified findings:\n" +
          findings.map(finding => s"- ${finding.claim.shown} (quote: \"${finding.quote.shown}\")").mkString("\n"),
        Vector.empty
      )
    private def meta(loaded: EnrichSource.Loaded): String =
      s"citekey: ${loaded.citekey.shown}\ntitle: ${loaded.title.shown}\nauthors: ${loaded.authors.map(_.shown).mkString("; ")}\n" +
        s"year: ${loaded.year.fold("unknown")(_.shown)}\nvenue: ${loaded.venue.fold("unknown")(_.shown)}"
    private def data(text: String): String =
      "<source-text>\n" + text.replace("</source-text>", "</ source-text>") + "\n</source-text>"
    private def message(prompt: String, notes: Vector[RunOptions.Text]): Message.Text =
      val kept = notes.map(_.shown.trim).filter(_.nonEmpty)
      val hints = if kept.isEmpty then ""
      else
        "\n\nNotes from the person who runs this library (follow them unless they contradict the record):\n" +
          "<operator-notes>\n" + kept
            .map(note => s"- $note")
            .mkString("\n")
            .replace("</operator-notes>", "</ operator-notes>") + "\n</operator-notes>"
      Message.Text.lift.carried(carry(prompt + hints))
