package com.histmersion
package domain.automation.agents

import domain.automation.models.{ModelRef, Price, Usage}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import kernel.Newtype
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

final case class StepAttempt(
    run: Id[RunJobs.Row],
    checkpoint: Checkpoint,
    attempt: StepState.Attempt,
    kind: StepAttempt.Kind,
    model: Option[ModelRef.Wire],
    actualModel: Option[ModelRef.Wire],
    usage: Usage,
    cost: Price.Usd,
    error: Option[StepAttempt.Error],
    started: RunJobs.Stamp,
    finished: RunJobs.Stamp,
    wouldWrite: Option[Checkpoint.Output],
    firstCallTokens: Option[Usage.Tokens],
    turns: Option[StepAttempt.Turns],
    trace: Vector[StepAttempt.Message],
    promptHash: Option[StepAttempt.PromptHash] = None,
    errorEntries: Option[RunJobs.Entries] = None
) derives CanEqual:

  def creator(plugin: Creator.Plugin, workflow: Creator.Workflow, definition: AgentDefinition.Name): Creator =
    val named = Creator.Definition.lift.parsed(definition).toOption
    val selected = model.flatMap(ModelRef.Wire.parsed(_).toOption)
    val supplied = for
      agent <- named
      ref <- selected
      provider <- Creator.Provider.lift.parsed(ref.provider).toOption
      language <- Creator.LanguageModel.lift.parsed(ref.model).toOption
    yield Creator.Agent.Model(agent, provider, language)
    Creator.Automated(
      plugin = Creator.Part.Known(plugin),
      workflow = Creator.Part.Known(workflow),
      agent = Creator.Part.Known(supplied.getOrElse(Creator.Agent.RunModels(named))),
      surface = Creator.Part.Known(Creator.Surface.Internal)
    )

object StepAttempt:
  type PromptHash = PromptHash.T
  object PromptHash extends Newtype[String, Pure]

  enum Kind(val wire: Kind.Wire) derives CanEqual:
    case Code extends Kind(Kind.Wire("code"))
    case Model extends Kind(Kind.Wire("llm"))

  object Kind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]
    def parsed(wire: Wire): Option[Kind] = Kind.values.find(_.wire == wire)

  type Error = Error.T
  object Error extends Newtype[String, Pure]:
    def combined(errors: Vector[Error]): Error = carry(errors.map(unwrap).mkString("\n"))

  type Turns = Turns.T
  object Turns extends Newtype[Int, Pure]

  final case class Message(
      n: Message.Number,
      role: Message.Role,
      content: Option[Message.Text],
      tool: Option[ToolName],
      input: Option[Message.Text],
      result: Option[Message.Text],
      latency: Option[Message.Latency]
  ) derives CanEqual

  object Message:
    type Number = Number.T
    object Number extends Newtype[Int, Pure]:
      private[agents] def numbered(number: Int): Number = carry(number)
      given Ordering[Number] = Ordering.by(unwrap)

    type Role = Role.T
    object Role extends Newtype[String, Pure]

    type Text = Text.T
    object Text extends Newtype[String, Pure]

    type Latency = Latency.T
    object Latency extends Newtype[Int, Pure]:
      private[agents] def of(elapsed: Duration): Latency =
        if elapsed.isNegative then carry(0)
        else if elapsed.compareTo(Duration.ofMillis(Int.MaxValue.toLong)) >= 0 then carry(Int.MaxValue)
        else carry(elapsed.toMillis.toInt)

  def ordered(attempts: Vector[StepAttempt]): Vector[StepAttempt] =
    attempts.map(orderedTrace).sortBy(attempt => (attempt.checkpoint.seq, attempt.attempt))

  def orderedTrace(attempt: StepAttempt): StepAttempt =
    attempt.modify(_.trace).using(_.sortBy(_.n)).modify(_.usage.reasoning).setTo(Usage.Tokens.none)
