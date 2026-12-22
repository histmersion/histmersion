package com.histmersion
package domain.automation.agents

import domain.automation.models.{
  Answer,
  Billing,
  Message,
  ModelClients,
  ModelRef,
  ModelStep,
  ModelTurn,
  ModelWording,
  ReservingClients,
  ToolLoop
}
import domain.automation.subjects.AgentRun
import domain.automation.workflows.Contributions
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.{Newtype, Secret}
import kernel.boundary.text.Show.shown
import operations.grant.Authorizer
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.caps.SharedCapability

final class RunModels[C^](
    record: RunService.Record,
    steps: RunSteps,
    starter: Principal,
    contributed: Contributions[C],
    authorizer: Authorizer,
    tokens: StepTokens,
    clients: ModelClients,
    spending: ReservingClients.Settings,
    whole: RunModels.Whole
) extends RunProgram.Models:
  def model[Ts <: Tuple, A](
      definition: AgentDefinition[Ts],
      name: Checkpoint.Name,
      ref: ModelRef,
      question: ToolLoop.Step[A],
      codec: RunSteps.Codec[A],
      retries: StepState.MaxRetries,
      limit: Duration,
      allowed: Vector[ToolName]
  )(validate: A -> Either[RunSteps.Feedback, A]): Either[RunSteps.Halt, A] =
    val identity = AgentRun.Step(
      StepTokens.run(record.row.id),
      AgentRun.Step.Name.lift.carried(name)
    )
    steps.model(name, codec, retries) { feedback =>
      for
        settings <- spending.spending.left.map(RunSteps.Halt.Pause(_))
        billing <- settings.billing(ref).left.map(RunSteps.Halt.Pause(_))
        client <- clients.client(ref).left.map(RunSteps.Halt.Pause(_))
        answered <- tokens.scoped(starter, definition.name, identity, limit, steps.authority) { token =>
          Toolbox.lent(
            definition,
            contributed.tools.filter(tool => allowed.contains(tool.name)),
            LentTools.readable(authorizer, starter),
            identity
          ) {
            val toolbox = summon[Toolbox[AgentTool.All[Ts]]]
            val offered = contributed.tools
              .filter(tool => toolbox.names.contains(tool.name))
              .map(tool => ModelTurn.Offered(tool.name, tool.description, tool.inputSchema))
            val runner: ToolLoop.Runner^{toolbox} = (called: Message.Call) =>
              toolbox
                .call(called.tool, AgentTool.Contribution.Arguments.lift.carried(called.input))
                .fold(RunModels.failed, answer => Message.Text.lift.carried(answer))
            val asked = question
              .modify(_.tools)
              .setTo(offered)
              .modify(_.prompt)
              .setTo(
                RunModels.prompt(question.prompt, feedback)
              )
            val observed = ToolLoop(asked, runner, ToolLoop.Decider.never)
              .observed(
                client.observing(steps.progress),
                whole.request(
                  definition.name,
                  known = contributed.tools.map(_.name),
                  offered = toolbox.names,
                  token = token
                )
              )
            val result = observed.result
            val checked = result.answer.left
              .map(problem => RunSteps.Feedback.lift.carried(ModelWording.line(problem)))
              .flatMap(validate)
            Right(
              RunSteps.Answered(
                checked,
                RunModels.details(ref, billing, result, question.system),
                halt = observed.failure
                  .map(RunSteps.Halt.Pause(_))
                  .orElse(
                    Option.when(result.finish == ToolLoop.Finish.TokenLimit)(
                      RunSteps.Halt.Pause(
                        NonEmptyVector.one(
                          ToolLoop.Problem.Undecoded(
                            Answer.Decoding.NotSchema,
                            Some(ToolLoop.Finish.TokenLimit),
                            None
                          )
                        )
                      )
                    )
                  ),
                rejectedOutput = Option.when(checked.isLeft)(result.answer.toOption.map(codec.write)).flatten
              )
            )
          }
        }
      yield answered
    }

object RunModels:
  trait Whole extends SharedCapability:
    def request(
        definition: AgentDefinition.Name,
        known: Vector[ToolName],
        offered: Vector[ToolName],
        token: Secret[RunToken.Text]
    ): ModelStep

  private object Words extends Newtype[String, Pure]:
    private[RunModels] def of(text: String): T = carry(text)

  private def prompt(original: Message.Text, feedback: RunSteps.Feedback): Message.Text =
    if feedback == RunSteps.Feedback.empty then original
    else
      Message.Text.lift.carried(
        Words.of(
          s"${original.shown}\n\nYour previous answer was rejected by validation:\n${feedback.shown}\nAnswer again, fixing every point."
        )
      )

  private def failed(problems: Problems): Message.Text =
    Message.Text.lift.carried(
      Words.of(problems.toVector.map(problem => ModelWording.line(problem).shown).mkString("; "))
    )

  private def details[A](
      ref: ModelRef,
      billing: Billing,
      result: ToolLoop.Result[A],
      system: ToolLoop.System
  ): RunSteps.Details =
    val trace = result.history
      .flatMap {
        case Message.User(text) =>
          Vector(message("user", content = Some(text), tool = None, input = None, result = None))
        case Message.Assistant(text, calls) =>
          Vector(message("assistant", content = Some(text), tool = None, input = None, result = None)) ++ calls.map(
            call =>
              message(
                "tool-call",
                content = None,
                tool = Some(call.tool),
                input = Some(Message.Text.lift.carried(call.input)),
                result = None
              )
          )
        case Message.ToolResult(_, tool, output) =>
          Vector(message("tool", content = None, tool = Some(tool), input = None, result = Some(output)))
      }
      .zipWithIndex
      .map((message, index) => message.modify(_.n).setTo(StepAttempt.Message.Number.numbered(index + 1)))
    RunSteps.Details(
      model = Some(ref.wire),
      actualModel =
        result.servedBy.headOption.map(served => ModelRef(ref.provider, ModelRef.Model.lift.carried(served)).wire),
      usage = result.usage,
      cost = billing.cost(result.usage),
      firstCallTokens = result.calls.headOption.map(_.usage.input),
      turns = Some(StepAttempt.Turns.lift.carried(result.iterations)),
      trace = trace,
      promptHash = Some(StepAttempt.PromptHash.lift.carried(ToolLoop.System.hash(system)))
    )

  private def message(
      role: String,
      content: Option[Message.Text],
      tool: Option[ToolName],
      input: Option[Message.Text],
      result: Option[Message.Text]
  ): StepAttempt.Message =
    StepAttempt.Message(
      StepAttempt.Message.Number(1),
      StepAttempt.Message.Role.lift.carried(Words.of(role)),
      content = content.map(StepAttempt.Message.Text.lift.carried(_)),
      tool = tool,
      input = input.map(StepAttempt.Message.Text.lift.carried(_)),
      result = result.map(StepAttempt.Message.Text.lift.carried(_)),
      latency = None
    )
