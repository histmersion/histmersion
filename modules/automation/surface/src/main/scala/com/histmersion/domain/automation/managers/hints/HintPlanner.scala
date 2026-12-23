package com.histmersion
package domain.automation.managers.hints

import api.automation.managers.HintAnswer
import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  RunProgram,
  RunSelection,
  RunService,
  RunSteps,
  StepState
}
import domain.automation.agents.generation.{Canonical, Definition, ToolStyle}
import domain.automation.models.{Answer, Message, ModelStep, ToolLoop}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.{Answers, ToolInput}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.Duration

final class HintPlanner(
    kinds: Vector[ManagerKindDefinition],
    canonical: Canonical.Source,
    answer: Answer[HintProposals.Answer],
    codecs: HintReading.Codecs,
    settings: Live[HintPlanner.Settings],
    selection: RunSelection,
    answers: Answers
) extends HintReading.Planner:
  def propose(
      record: RunService.Record,
      loaded: HintReading.Loaded,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, HintProposals.Proposed] =
    for
      selected <- selection.forRun(record, AgentRole.Planner)
      kind <- kinds
        .find(_.kind == loaded.kind)
        .toRight(RunSteps.Halt.Fail(NonEmptyVector.one(HintBook.Refused.Unknown(loaded.manager, loaded.kind))))
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      definition <- current.definitions
        .find(_.name == AgentDefinition.HintReader.name)
        .toRight(
          RunSteps.Halt.Fail(
            NonEmptyVector
              .one(Definition.Refused(Definition.File("agents/hint-reader.md"), Definition.Flaw.Unreadable))
          )
        )
      system <- current.system(definition, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      config = settings.current
      known = loaded.known.toSet
      proposed <- models.checked(
        AgentDefinition.HintReader,
        Checkpoint.Name("propose"),
        selected.model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = HintPlanner.Text.input(loaded, kind),
          tools = Vector.empty,
          answer = answer,
          maxIterations = ToolLoop.Iteration.lift.carried(definition.maxTurns),
          maxTokens = config.steps.maxTokens
        ),
        raw = codecs.answer,
        codec = codecs.proposed,
        retries = StepState.MaxRetries.lift.carried(config.steps.retries),
        limit = config.limit,
        allowed = AgentDefinition.HintReader.tools
      )((found, round) =>
        HintProposals.check(found, kind, known, loaded.item, round, problems => HintPlanner.Text.why(problems, answers))
      )
    yield proposed

object HintPlanner:
  final case class Settings(steps: ModelStep.Limits, limit: Duration)

  def shape: Answer.Shape =
    Answer.Shape(Answer.Schema.lift.carried(ToolInput.named(summon[KindlingsSchema[HintAnswer]].schema)), None)

  def answer(wire: Answer[HintAnswer]): Answer[HintProposals.Answer] = new Answer[HintProposals.Answer]:
    def shape: Answer.Shape = wire.shape
    def decode(text: Message.Text): Either[Answer.Decoding, HintProposals.Answer] =
      wire.decode(text).map(_.transformInto[HintProposals.Answer])

  private object Text extends Newtype[String, Pure]:
    def why(problems: Problems, answers: Answers): HintProposals.Why =
      HintProposals.Why.lift.carried(
        carry(problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; "))
      )

    def input(loaded: HintReading.Loaded, kind: ManagerKindDefinition): Message.Text =
      val manager =
        s"id: ${loaded.manager.shown}\nkind: ${loaded.kind.shown}\nresearch area: ${loaded.goal.fold("none (library-wide)")(_.shown)}\n" +
          s"its settings now: ${loaded.settings.shown}" +
          loaded.item.fold("")(target => s"\nthe hint is about the item: ${target.shown}")
      val items = if loaded.items.isEmpty then "none" else loaded.items.map(line => s"- ${line.shown}").mkString("\n")
      Message.Text.lift.carried(
        carry(
          s"Propose the action this hint asks the manager to take, if any.\n\n" +
            s"${data(tag = "hint", body = loaded.text.shown)}\n\n" +
            s"${data(tag = "manager", body = manager)}\n\n${data(tag = "items", body = items)}\n\n" +
            s"Settings a `config` action may change (key=value): ${kind.settingsKeys.map(_.shown).mkString(", ")}"
        )
      )

    private def data(tag: String, body: String): String =
      s"<$tag>\n${body.replace(s"</$tag>", s"</ $tag>")}\n</$tag>"
