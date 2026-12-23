package com.histmersion
package domain.automation.agents

import domain.automation.models.{
  Billing,
  Chain,
  Message,
  ModelClient,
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
import util.database.SharedState
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.annotation.tailrec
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
    whole: RunModels.Whole,
    limits: Live[ModelStep.Limits],
    selection: RunSelection.Attempts
) extends RunProgram.Models:
  private val warned = SharedState(Set.empty[Chain.Passed])

  private def warnings(role: AgentRole, chosen: RunSelection.Chosen): Either[Problems, Unit] =
    @tailrec def next(remaining: List[Chain.Passed]): Either[Problems, Unit] = remaining match
      case Nil            => Right(())
      case passed :: rest =>
        if warned.get().contains(passed) then next(rest)
        else
          steps.observations.warning(RunWording.skipped(role, passed, chosen.model)) match
            case Left(problems) => Left(problems)
            case Right(_)       =>
              val _ = warned.updateAndGet(_ + passed)
              next(rest)
    next(chosen.passed.toList)

  def checked[Ts <: Tuple, A, B](
      definition: AgentDefinition[Ts],
      name: Checkpoint.Name,
      ref: ModelRef,
      question: ToolLoop.Step[A],
      raw: RunSteps.Codec[A],
      codec: RunSteps.Codec[B],
      retries: StepState.MaxRetries,
      limit: Duration,
      allowed: Vector[ToolName]
  )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): Either[RunSteps.Halt, B] =
    checkedFor(definition, definition.role, name, ref, question, raw = raw, codec = codec, retries, limit, allowed)(
      validate
    )

  override def checkedFor[Ts <: Tuple, A, B](
      definition: AgentDefinition[Ts],
      role: AgentRole,
      name: Checkpoint.Name,
      ref: ModelRef,
      question: ToolLoop.Step[A],
      raw: RunSteps.Codec[A],
      codec: RunSteps.Codec[B],
      retries: StepState.MaxRetries,
      limit: Duration,
      allowed: Vector[ToolName]
  )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): Either[RunSteps.Halt, B] =
    diagnosedFor(definition, role, name, ref, question, raw = raw, codec = codec, retries, limit, allowed)(
      (answer, round) => validate(answer, round).left.map(RunSteps.Rejection.plain)
    )

  def diagnosedFor[Ts <: Tuple, A, B](
      definition: AgentDefinition[Ts],
      role: AgentRole,
      name: Checkpoint.Name,
      ref: ModelRef,
      question: ToolLoop.Step[A],
      raw: RunSteps.Codec[A],
      codec: RunSteps.Codec[B],
      retries: StepState.MaxRetries,
      limit: Duration,
      allowed: Vector[ToolName]
  )(validate: (A, RunSteps.Round) -> Either[RunSteps.Rejection, B]): Either[RunSteps.Halt, B] =
    steps.modelWithFallback(name, codec, retries)(
      answering(definition, role, name, ref, question, raw, limit, allowed)(validate)
    )

  def branch[Ts <: Tuple, A, B](
      definition: AgentDefinition[Ts],
      name: Checkpoint.Name,
      ref: ModelRef,
      question: ToolLoop.Step[A],
      raw: RunSteps.Codec[A],
      codec: RunSteps.Codec[B],
      retries: StepState.MaxRetries,
      limit: Duration,
      allowed: Vector[ToolName]
  )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): RunSteps.Branch[B]^ =
    steps.modelBranchWithFallback(name, codec, retries)(
      answering(definition, definition.role, name, ref, question, raw, limit, allowed)((answer, round) =>
        validate(answer, round).left.map(RunSteps.Rejection.plain)
      )
    )

  private def answering[Ts <: Tuple, A, B](
      definition: AgentDefinition[Ts],
      role: AgentRole,
      name: Checkpoint.Name,
      ref: ModelRef,
      question: ToolLoop.Step[A],
      raw: RunSteps.Codec[A],
      limit: Duration,
      allowed: Vector[ToolName]
  )(
      validate: (A, RunSteps.Round) -> Either[RunSteps.Rejection, B]
  ): (RunSteps.Feedback, RunSteps.Round) => Either[RunSteps.Halt, RunSteps.ModelAnswer[B]] =
    val identity = AgentRun.Step(
      StepTokens.run(record.row.id),
      AgentRun.Step.Name.lift.carried(name)
    )
    var blocked = Map.empty[ModelRef, Chain.Standing.Exhausted]
    var previous = Option.empty[Message.Text]
    (feedback, round) =>
      for
        picked <- selection.next(record, role, original = ref, blocked)
        _ <- warnings(role, picked).left.map(RunSteps.Halt.Pause(_))
        used = picked.model
        settings <- spending.spending.left.map(RunSteps.Halt.Pause(_))
        billing <- settings.billing(used).left.map(RunSteps.Halt.Pause(_))
        client <- clients.client(used).left.map(RunSteps.Halt.Pause(_))
        answered <- tokens.scoped(
          starter,
          definition.name,
          identity,
          limit,
          steps.authority,
          RunToken.Tools.Offered(allowed)
        ) { token =>
          Toolbox.lent(
            definition,
            contributed.tools.filter(tool => allowed.contains(tool.name)),
            LentTools.readable(authorizer, starter),
            identity
          ) {
            val toolbox = summon[Toolbox[AgentTool.All[Ts]]]
            val offered = RunModels.offered(contributed.tools, allowed = allowed, available = toolbox.names)
            val runner: ToolLoop.Runner^{toolbox} = (called: Message.Call) =>
              toolbox
                .call(called.tool, AgentTool.Contribution.Arguments.lift.carried(called.input))
                .fold(RunModels.failed, answer => Message.Text.lift.carried(answer))
            val asked = question
              .modify(_.tools)
              .setTo(offered)
              .modify(_.prompt)
              .setTo(
                RunSteps.Feedback.retried(question.prompt, feedback, previous, limits.current.retry)
              )
            val progress = steps.progress
            val observed = ToolLoop(asked, runner, ToolLoop.Decider.never)
              .observed(
                client.observing(progress),
                whole.request(
                  definition.name,
                  known = contributed.tools.map(_.name),
                  offered = offered.map(_.name),
                  token = token
                )
              )
            val result = observed.result
            val checked = result.answer.left
              .map(problem => RunSteps.Rejection.plain(RunSteps.Feedback.lift.carried(ModelWording.line(problem))))
              .flatMap(answer => validate(answer, round))
            val rejectedOutput = Option.when(checked.isLeft)(result.answer.toOption.map(raw.write)).flatten
            if checked.isLeft && observed.failure.isEmpty then
              previous = rejectedOutput
                .map(Message.Text.lift.carried(_))
                .orElse(
                  result.history.reverseIterator.collectFirst { case Message.Assistant(text, _) => text }
                )
            val answered = RunSteps.Answered(
              checked.left.map(_.feedback),
              RunModels.details(used, billing, result, question.system, progress.spans),
              halt = observed.failure
                .map(RunSteps.Halt.Pause(_))
                .orElse(
                  result.finish match
                    case ToolLoop.Finish.TokenLimit | ToolLoop.Finish.Forced(_) =>
                      result.answer.left.toOption.map(problem => RunSteps.Halt.Pause(NonEmptyVector.one(problem)))
                    case ToolLoop.Finish.Answered | ToolLoop.Finish.IterationLimit => None
                ),
              rejectedOutput = rejectedOutput,
              problems = checked.left.toOption.flatMap(rejection =>
                rejection.problems.map(problems =>
                  NonEmptyVector.one(RunSteps.Refused.Declined(name, rejection.feedback, problems))
                )
              )
            )
            observed.failure match
              case None           => Right(RunSteps.ModelAnswer.Judged(answered))
              case Some(problems) =>
                selection.limited(used, problems) match
                  case Right(Some(exhausted)) =>
                    blocked = blocked.updated(used, exhausted)
                    Right(RunSteps.ModelAnswer.Limited(answered.details, problems))
                  case Right(None)   => Right(RunSteps.ModelAnswer.Judged(answered))
                  case Left(refused) =>
                    Right(
                      RunSteps.ModelAnswer.Judged(
                        answered.modify(_.halt).setTo(Some(RunSteps.Halt.Pause(problems.concat(refused))))
                      )
                    )
          }
        }
      yield answered

object RunModels:
  private[agents] def offered[C^](
      tools: Vector[AgentTool.Contribution^{C}],
      allowed: Vector[ToolName],
      available: Vector[ToolName]
  ): Vector[ModelTurn.Offered] =
    allowed.distinct
      .filter(available.contains)
      .flatMap(name => tools.find(_.name == name))
      .map(tool => ModelTurn.Offered(tool.name, tool.description, tool.modelSchema))

  trait Whole extends SharedCapability:
    def request(
        definition: AgentDefinition.Name,
        known: Vector[ToolName],
        offered: Vector[ToolName],
        token: Secret[RunToken.Text]
    ): ModelStep

  private object Words extends Newtype[String, Pure]:
    private[RunModels] def of(text: String): T = carry(text)

  private def failed(problems: Problems): Message.Text =
    Message.Text.lift.carried(
      Words.of(problems.toVector.map(problem => ModelWording.line(problem).shown).mkString("; "))
    )

  private def details[A](
      ref: ModelRef,
      billing: Billing,
      result: ToolLoop.Result[A],
      system: ToolLoop.System,
      spans: Vector[ModelClient.Span]
  ): RunSteps.Details =
    val assistants = result.history.zipWithIndex.collect { case (Message.Assistant(_, _), index) => index }
    val whole = spans.collect { case ModelClient.Span(ModelClient.Cycle.Step, elapsed) => elapsed }.lastOption
    val latencies = whole match
      case Some(elapsed) => assistants.lastOption.map(index => index -> StepAttempt.Message.Latency.of(elapsed)).toMap
      case None          =>
        assistants
          .zip(spans.collect { case ModelClient.Span(ModelClient.Cycle.Turn, elapsed) =>
            StepAttempt.Message.Latency.of(elapsed)
          })
          .toMap
    val trace = result.history.zipWithIndex
      .flatMap {
        case (Message.User(text), _) =>
          Vector(message("user", content = Some(text), tool = None, input = None, result = None))
        case (Message.Assistant(text, calls), index) =>
          Vector(
            message(
              "assistant",
              content = Option.when(text != Message.Text.empty)(text),
              tool = None,
              input = None,
              result = None,
              latency = latencies.get(index)
            )
          ) ++ calls.map(call =>
            message(
              "tool-call",
              content = None,
              tool = Some(call.tool),
              input = Some(Message.Text.lift.carried(call.input)),
              result = None
            )
          )
        case (Message.ToolResult(_, tool, output), _) =>
          Vector(message("tool", content = None, tool = Some(tool), input = None, result = Some(output)))
      }
      .zipWithIndex
      .map((message, index) => message.modify(_.n).setTo(StepAttempt.Message.Number.numbered(index + 1)))
    RunSteps.Details(
      model = Some(ref.wire),
      actualModel = result.servedBy.headOption.map(ModelRef.Wire.lift.carried(_)),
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
      result: Option[Message.Text],
      latency: Option[StepAttempt.Message.Latency] = None
  ): StepAttempt.Message =
    StepAttempt.Message(
      StepAttempt.Message.Number(1),
      StepAttempt.Message.Role.lift.carried(Words.of(role)),
      content = content.map(StepAttempt.Message.Text.lift.carried(_)),
      tool = tool,
      input = input.map(StepAttempt.Message.Text.lift.carried(_)),
      result = result.map(StepAttempt.Message.Text.lift.carried(_)),
      latency = latency
    )
