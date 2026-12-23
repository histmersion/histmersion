package com.histmersion
package domain.library.workflows.acquire

import api.library.agents.AcquisitionAnswer
import domain.automation.agents.{AgentDefinition, Checkpoint, RunProgram, RunSelection, RunService, RunSteps, StepState}
import domain.automation.agents.generation.{Canonical, Definition, ToolStyle}
import domain.automation.models.{Answer, Message, ToolLoop}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

final class AcquisitionPlanner(
    canonical: Canonical.Source,
    answer: Answer[AcquisitionSweep.Ranking],
    codecs: AcquisitionSweep.Codecs,
    settings: Live[AcquisitionSweep.Settings],
    selection: RunSelection
) extends AcquisitionSweep.Planner:
  def rank(
      record: RunService.Record,
      discovered: AcquisitionSweep.Discovery,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, AcquisitionSweep.Checked] =
    for
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      definition <- current.definitions
        .find(_.name == AgentDefinition.AcquisitionRanker.name)
        .toRight(
          RunSteps.Halt.Fail(
            NonEmptyVector.one(
              Definition.Refused(
                Definition.File.lift.carried(AgentDefinition.AcquisitionRanker.name),
                Definition.Flaw.Unreadable
              )
            )
          )
        )
      selected <- selection.forRun(record, definition.role)
      system <- current.system(definition, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      config = settings.current
      ranked <- models.checkedFor(
        AgentDefinition.AcquisitionRanker,
        definition.role,
        Checkpoint.Name("rank"),
        selected.model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = AcquisitionPlanner.Text.prompt(record, discovered),
          tools = Vector.empty,
          answer = answer,
          maxIterations = ToolLoop.Iteration.lift.carried(definition.maxTurns),
          maxTokens = config.steps.maxTokens
        ),
        codecs.ranking,
        codecs.ranked,
        StepState.MaxRetries.lift.carried(config.steps.retries),
        config.limit,
        definition.tools.filter(AgentDefinition.AcquisitionRanker.tools.contains)
      )((answer, round) => AcquisitionSweep.check(answer, discovered.offered, round))
    yield ranked

object AcquisitionPlanner:
  private given text: Transformer[AcquisitionAnswer.Text, AcquisitionSweep.Text] = AcquisitionSweep.Text.lift.carried(_)

  def shape: Answer.Shape = Answer.Shape(
    Answer.Schema.lift.carried(ToolInput.named(summon[KindlingsSchema[AcquisitionAnswer.Ranking]].schema)),
    None
  )

  def ranked(wire: Answer[AcquisitionAnswer.Ranking]): Answer[AcquisitionSweep.Ranking] =
    new Answer[AcquisitionSweep.Ranking]:
      def shape: Answer.Shape = wire.shape
      def decode(text: Message.Text): Either[Answer.Decoding, AcquisitionSweep.Ranking] =
        wire.decode(text).map(_.transformInto[AcquisitionSweep.Ranking])

  private object Text extends Newtype[String, Pure]:
    def prompt(run: RunService.Record, found: AcquisitionSweep.Discovery): Message.Text =
      val candidates = found.offered
        .map { candidate =>
          val who = candidate.authors.headOption.fold("")(author =>
            s"${author.shown}${if candidate.authors.size > 1 then " et al." else ""}, "
          )
          s"- doi ${candidate.doi.shown} — ${candidate.title.shown} ($who${candidate.year.fold("n.d.")(_.shown)}${candidate.venue
              .fold("")(venue => s", ${venue.shown}")})" +
            s" · found by \"${candidate.query.shown}\"" + candidate.summary.fold("")(summary =>
              s"\n  abstract: ${summary.shown}"
            )
        }
        .mkString("\n")
      Message.Text.lift.carried(
        carry(
          "Pick the candidates worth acquiring for this goal.\n\n" +
            data(
              label = "goal",
              value =
                s"slug: ${run.row.target.shown}\ntitle: ${found.loaded.title.shown}\nnotes: ${found.loaded.notes.fold("none")(_.shown)}"
            ) +
            "\n\n" + data(label = "candidates", value = candidates)
        )
      )

    private def data(label: String, value: String): String =
      s"<$label>\n${value.replace(s"</$label>", s"</ $label>")}\n</$label>"
