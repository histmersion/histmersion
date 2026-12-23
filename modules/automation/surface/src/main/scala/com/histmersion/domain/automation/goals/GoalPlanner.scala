package com.histmersion
package domain.automation.goals

import api.automation.goals.{Goal as WireGoal, PlanAnswer}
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
import domain.automation.models.{Answer, Message, ModelRef, ToolLoop}
import domain.automation.subjects.{OpenWork, Subject}
import domain.kernel.principal.Principal
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.ToolInput
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class GoalPlanner(
    goals: GoalService,
    identifiers: PlanGoal.Identifiers,
    canonical: Canonical.Source,
    answer: Answer[PlanGoal.Answer],
    codecs: GoalPlanning.Codecs,
    settings: Live[GoalPlanning.Settings],
    selection: GoalPlanner.Selection,
    authorizer: Authorizer
) extends GoalPlanning.Planner:
  def propose(
      record: RunService.Record,
      loaded: GoalPlanning.Loaded,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, PlanGoal.Proposed] =
    for
      state <- authorizer
        .lend(Grant.ResearchRead, record.row.starter.getOrElse(Principal.Anonymous))(goals.snapshot)
        .flatten
        .left
        .map(RunSteps.Halt.Fail(_))
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      definition <- current.definitions
        .find(_.name == AgentDefinition.GoalPlanner.name)
        .toRight(
          RunSteps.Halt.Fail(
            NonEmptyVector
              .one(Definition.Refused(Definition.File("agents/goal-planner.md"), Definition.Flaw.Unreadable))
          )
        )
      selected <- selection.forRun(record, definition.role)
      system <- current.system(definition, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      config = settings.current
      caps = config.caps.modify(_.subGoals).setTo(PlanGoal.Limit.capped(selected.subGoals, config.caps.subGoals))
      proposed <- models.checkedFor(
        AgentDefinition.GoalPlanner,
        definition.role,
        Checkpoint.Name("propose"),
        selected.model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = GoalPlanner.Text.input(loaded, caps, selected.notes),
          tools = Vector.empty,
          answer = answer,
          maxIterations = ToolLoop.Iteration.lift.carried(definition.maxTurns),
          maxTokens = config.steps.maxTokens
        ),
        raw = codecs.answer,
        codec = codecs.proposed,
        retries = StepState.MaxRetries.lift.carried(config.steps.retries),
        limit = config.limit,
        allowed = definition.tools.filter(AgentDefinition.GoalPlanner.tools.contains)
      )((answer, round) =>
        PlanGoal.check(
          answer,
          loaded.slug,
          state.goals.map(_.goal.slug).toSet ++ state.aliases.map(_.alias),
          loaded.queries.toSet,
          caps,
          identifiers,
          round
        )
      )
    yield proposed

object GoalPlanner:
  private given Transformer[WireGoal.Slug, Subject] = Subject.lift.carried(_)
  private given Transformer[WireGoal.Plan.Text, Subject] = Subject.lift.carried(_)

  def shape: Answer.Shape =
    Answer.Shape(Answer.Schema.lift.carried(ToolInput.named(summon[KindlingsSchema[PlanAnswer]].schema)), None)

  def answer(wire: Answer[PlanAnswer]): Answer[PlanGoal.Answer] = new Answer[PlanGoal.Answer]:
    def shape: Answer.Shape = wire.shape
    def decode(text: Message.Text): Either[Answer.Decoding, PlanGoal.Answer] =
      wire.decode(text).map(_.transformInto[PlanGoal.Answer])

  final case class Selected(model: ModelRef, subGoals: Option[PlanGoal.Limit], notes: Vector[OpenWork.Text])

  trait Selection extends SharedCapability:
    def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, Selected]

  object Selection:
    def apply(selection: RunSelection): Selection = new Selection:
      def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, Selected] =
        selection
          .forRun(record, role)
          .map(found =>
            Selected(
              model = found.model,
              subGoals = found.options.subGoals.map(PlanGoal.Limit.lift.carried(_)),
              notes = found.options.notes.map(OpenWork.Text.lift.carried(_))
            )
          )

  private object Text extends Newtype[String, Pure]:
    def input(loaded: GoalPlanning.Loaded, caps: PlanGoal.Caps, notes: Vector[OpenWork.Text]): Message.Text =
      val period = loaded.periodStart
        .zip(loaded.periodEnd)
        .headOption
        .fold("not given")((start, end) => s"${start.shown} to ${end.shown} (signed years, BCE negative)")
      val goal =
        s"slug: ${loaded.slug.shown}\ntitle: ${loaded.title.shown}\nnotes: ${loaded.notes.fold("none")(_.shown)}\n" +
          s"tags: ${loaded.tags.map(_.shown).mkString(", ")}\nregions: ${loaded.regions.map(_.shown).mkString(", ")}\nperiod: $period"
      val count = if caps.subGoals == PlanGoal.Limit(0) then
        "Propose NO sub-goals: this goal is split far enough; give queries and works. "
      else ""
      val kept = notes.map(_.shown.trim).filter(_.nonEmpty)
      val hints = if kept.isEmpty then ""
      else
        "\n\nNotes from the person who runs this library (follow them unless they contradict the record):\n" +
          "<operator-notes>\n" + kept
            .map(note => s"- $note")
            .mkString("\n")
            .replace("</operator-notes>", "</ operator-notes>") + "\n</operator-notes>"
      Message.Text.lift.carried(
        carry(
          s"Plan the research of this goal.\n\n${data(goal)}\n\n" +
            s"Its sub-goals: ${list(loaded.children)}\n\nIts queries: ${list(loaded.queries)}\n\nLinked to it: ${list(loaded.linked)}\n\n" +
            s"The corpus's most used topics: ${loaded.topics.map(_.shown).mkString(", ")}\nIts most used tags: ${loaded.tags0.map(_.shown).mkString(", ")}\n\n" +
            count + s"Limits: at most ${caps.subGoals.shown} sub-goals, ${caps.queries.shown} queries, ${caps.works.shown} works; a query is at most ${caps.queryChars.shown} characters." + hints
        )
      )
    private def data(goal: String): String = "<goal>\n" + goal.replace("</goal>", "</ goal>") + "\n</goal>"
    private def list(values: Vector[OpenWork.Text]): String =
      if values.isEmpty then "none" else values.map(value => s"- ${value.shown}").mkString("\n", "\n", "")
