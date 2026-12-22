package com.histmersion
package domain.automation.models

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

import scala.annotation.tailrec

final class ToolLoop[C^, A](step: ToolLoop.Step[A], runner: ToolLoop.Runner^{C}, decider: ToolLoop.Decider):
  import ToolLoop.*

  def run(client: ModelClient): Either[Problems, Result[A]] =
    observed(client).answer

  def run(client: ModelClient, whole: ModelStep): Either[Problems, Result[A]] = observed(client, whole).answer

  def observed(client: ModelClient): Observed[A] = iterate(client, Progress.start(step.prompt))

  def observed(client: ModelClient, whole: ModelStep): Observed[A] = client match
    case runtime: StepClient =>
      stepped(runtime, whole).fold(problems => failed(Progress.start(step.prompt), problems), Observed(_, None))
    case _ => observed(client)

  private def failed(progress: Progress, problems: Problems): Observed[A] =
    Observed(
      Result.of(
        Left(problems.head),
        progress.lastWord,
        Finish.Forced(Reason("provider call failed")),
        progress,
        progress.completed
      ),
      Some(problems)
    )

  private def stepped(runtime: StepClient, whole: ModelStep): Either[Problems, Result[A]] =
    runtime
      .step(
        ModelStep.Request(
          system = step.system,
          prompt = step.prompt,
          offered = step.tools.map(_.name),
          answer = step.answer.shape,
          maxTokens = step.maxTokens,
          maxIterations = step.maxIterations,
          step = whole
        )
      )
      .map { ran =>
        val finish = ran.finish match
          case ModelStep.Finish.Answered       => Finish.Answered
          case ModelStep.Finish.TurnLimit      => Finish.IterationLimit
          case ModelStep.Finish.BudgetLimit    => Finish.Forced(Reason("budget limit"))
          case ModelStep.Finish.Failed(reason) => Finish.Forced(reason)
        val history = Message.User(step.prompt) +: ran.history
        val raw = ran.answer
          .orElse(ran.said)
          .getOrElse(Progress(history, ran.turns, Vector.empty, ran.usage, ran.calls).lastWord)
        val answer = ran.finish match
          case ModelStep.Finish.Failed(_) | ModelStep.Finish.BudgetLimit =>
            Left(
              Problem.Undecoded(
                Answer.Decoding.NotSchema,
                Some(finish),
                Option.when(!raw.excerpt(excerptChars).blank)(raw.excerpt(excerptChars))
              )
            )
          case ModelStep.Finish.Answered | ModelStep.Finish.TurnLimit => decoded(raw, finish)
        Result(
          answer,
          raw,
          finish,
          ran.turns,
          ToolLoop.ranIn(ran.history),
          ran.usage,
          ran.calls,
          history
        )
      }

  @tailrec private def iterate(client: ModelClient, progress: Progress): Observed[A] =
    if progress.completed.count >= step.maxIterations.count then Observed(finished(progress, Ending.Exhausted), None)
    else
      val iteration = progress.completed.next
      val decision = decider.decide(Spent(progress.completed, progress.usage, progress.calls))
      val lastByCount = iteration.count == step.maxIterations.count
      val forced = decision match
        case Decision.FinishNow(reason, _) => Some(Finish.Forced(reason))
        case Decision.Continue             => None
      val closingCall = lastByCount || forced.isDefined
      val sent = decision match
        case Decision.FinishNow(_, instruction) => progress.history :+ Message.User(instruction)
        case Decision.Continue                  =>
          if iteration.count > 1 && client.features.contains(ModelClient.Feature.IterationMarkers) then
            progress.history :+ Message.User(Message.Text.iteration(iteration = iteration, of = step.maxIterations))
          else progress.history
      val offered =
        if closingCall || !client.features.contains(ModelClient.Feature.Tools) then Vector.empty else step.tools
      val request = ModelTurn.Request(
        system = step.system,
        messages = sent,
        tools = offered,
        answer = step.answer.shape,
        maxTokens = step.maxTokens,
        iteration = iteration,
        maxIterations = step.maxIterations
      )
      client.turn(request) match
        case Left(problems) => failed(progress.closed(sent), problems)
        case Right(turn)    =>
          val spent = progress.spent(turn)
          val text = turn.text.getOrElse(Message.Text.empty)
          val closing = if text.blank then spent.history else spent.history :+ Message.Assistant(text, Vector.empty)
          if turn.stop == ModelTurn.Stop.MaxTokens then
            Observed(finished(spent.closed(closing), Ending.Answered(text, Finish.TokenLimit, iteration)), None)
          else if closingCall then
            val reason = if lastByCount then Finish.IterationLimit else forced.getOrElse(Finish.IterationLimit)
            val answered = if !text.blank then text else spent.lastWord
            Observed(finished(spent.closed(closing), Ending.Answered(answered, reason, iteration)), None)
          else if turn.calls.isEmpty then
            Observed(finished(spent.closed(closing), Ending.Answered(text, Finish.Answered, iteration)), None)
          else iterate(client, ran(spent.said(Message.Assistant(text, turn.calls)), turn.calls, iteration))

  private def ran(progress: Progress, calls: Vector[Message.Call], iteration: Iteration): Progress =
    @tailrec def next(before: Progress, pending: List[Message.Call]): Progress = pending match
      case Nil            => before
      case called :: rest =>
        val output =
          if step.tools.exists(_.name == called.tool) then runner.call(called)
          else Message.Text.missingTool(called.tool)
        next(before.ran(Ran(called, iteration, output)), rest)
    next(progress, calls.toList)

  private def finished(progress: Progress, ending: Ending): Result[A] =
    ending match
      case Ending.Exhausted =>
        val raw = progress.lastWord
        Result.of(decoded(raw, Finish.IterationLimit), raw, Finish.IterationLimit, progress, progress.completed)
      case Ending.Answered(raw, finish, iteration) =>
        Result.of(decoded(raw, finish), raw, finish, progress, iteration)

  private def decoded(raw: Message.Text, finish: Finish): Either[KernelProblem, A] =
    val began = Option.when(!raw.excerpt(excerptChars).blank)(raw.excerpt(excerptChars))
    finish match
      case Finish.TokenLimit => Left(Problem.Undecoded(Answer.Decoding.NotSchema, Some(finish), began))
      case Finish.Answered   => step.answer.decode(raw).left.map(Problem.Undecoded(_, None, began))
      case Finish.IterationLimit | Finish.Forced(_) =>
        step.answer.decode(raw).left.map(Problem.Undecoded(_, Some(finish), began))

object ToolLoop:
  private def excerptChars: Int = 300

  private def ranIn(history: Vector[Message]): Vector[Ran] =
    @tailrec def next(
        rest: List[Message],
        iteration: Iteration,
        calls: Map[Message.Call.Id, Message.Call],
        done: Vector[Ran]
    ): Vector[Ran] = rest match
      case Nil                                   => done
      case Message.Assistant(_, called) :: later =>
        next(later, iteration.next, calls ++ called.map(call => call.id -> call), done)
      case Message.ToolResult(id, _, output) :: later =>
        next(
          later,
          iteration,
          calls,
          done ++ calls
            .get(id)
            .map(call => Ran(call, if iteration.count < 1 then iteration.next else iteration, output))
        )
      case Message.User(_) :: later => next(later, iteration, calls, done)
    next(history.toList, Iteration.none, Map.empty, Vector.empty)

  type System = System.T
  object System extends Newtype[String, Pure]:
    def hash(system: System): Hash =
      Hash.encoded(
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(unwrap(system).getBytes(UTF_8)))
      )

    type Hash = Hash.T
    object Hash extends Newtype[String, Pure]:
      private[System] def encoded(text: String): Hash = carry(text)

  type MaxTokens = MaxTokens.T
  object MaxTokens extends Newtype[Int, Pure]:
    private[models] def tokens(maxTokens: MaxTokens): Long = unwrap(maxTokens).toLong.max(0L)
    private[models] def of(count: Int): MaxTokens = carry(count)

  type Iteration = Iteration.T
  object Iteration extends Newtype[Int, Pure]:
    def none: Iteration = Iteration(0)
    private[models] def atMost(iteration: Iteration, most: Int): Iteration = carry(unwrap(iteration).min(most).max(0))
    extension (iteration: Iteration)
      private[models] def count: Int = unwrap(iteration)
      def next: Iteration = carry(unwrap(iteration) + 1)

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  final case class Step[A](
      system: System,
      prompt: Message.Text,
      tools: Vector[ModelTurn.Offered],
      answer: Answer[A],
      maxIterations: Iteration,
      maxTokens: MaxTokens
  )

  trait Runner:
    def call(called: Message.Call): Message.Text

  trait Decider:
    def decide(spent: Spent): Decision

  object Decider:
    def never: Decider = (_: Spent) => Decision.Continue

  final case class Spent(completed: Iteration, usage: Usage, calls: Vector[Call]) derives CanEqual

  enum Decision derives CanEqual:
    case Continue
    case FinishNow(reason: Reason, instruction: Message.Text)

  enum Finish derives CanEqual:
    case Answered, IterationLimit, TokenLimit
    case Forced(reason: Reason)

  final case class Call(servedBy: ModelTurn.ServedBy, usage: Usage) derives CanEqual

  final case class Ran(call: Message.Call, iteration: Iteration, output: Message.Text) derives CanEqual

  final case class Observed[A] private[ToolLoop] (result: Result[A], failure: Option[Problems]):
    def answer: Either[Problems, Result[A]] = failure.toLeft(result)

  final case class Result[A](
      answer: Either[KernelProblem, A],
      raw: Message.Text,
      finish: Finish,
      iterations: Iteration,
      ran: Vector[Ran],
      usage: Usage,
      calls: Vector[Call],
      history: Vector[Message]
  ):
    def servedBy: Vector[ModelTurn.ServedBy] =
      calls
        .groupMapReduce(_.servedBy)(_.usage.output.count)(_ + _)
        .toVector
        .sortBy((served, output) => (-output, served))
        .map(_._1)

  object Result:
    private[ToolLoop] def of[A](
        answer: Either[KernelProblem, A],
        raw: Message.Text,
        finish: Finish,
        progress: Progress,
        iterations: Iteration
    ): Result[A] =
      Result(answer, raw, finish, iterations, progress.ran, progress.usage, progress.calls, progress.history)

  enum Problem extends KernelProblem derives CanEqual:
    case Undecoded(decoding: Answer.Decoding, finish: Option[Finish], began: Option[Message.Text])

    def outcome: Outcome = Outcome.Fault

  private enum Ending:
    case Exhausted
    case Answered(raw: Message.Text, finish: Finish, iteration: Iteration)

  final private case class Progress(
      history: Vector[Message],
      completed: Iteration,
      ran: Vector[Ran],
      usage: Usage,
      calls: Vector[Call]
  ):
    def spent(turn: ModelTurn): Progress =
      val used = turn.usage.getOrElse(Usage.none)
      Progress(history, completed.next, ran, usage + used, calls :+ Call(turn.servedBy, used))

    def said(message: Message): Progress = Progress(history :+ message, completed, ran, usage, calls)

    def ran(record: Ran): Progress =
      Progress(
        history :+ Message.ToolResult(record.call.id, record.call.tool, record.output),
        completed,
        ran :+ record,
        usage,
        calls
      )

    def closed(messages: Vector[Message]): Progress = Progress(messages, completed, ran, usage, calls)

    def lastWord: Message.Text =
      history.reverseIterator
        .collectFirst {
          case Message.Assistant(text, _) if !text.blank => text
          case Message.ToolResult(_, _, output)          => output
        }
        .getOrElse(Message.Text("No answer available"))

  private object Progress:
    def start(prompt: Message.Text): Progress =
      Progress(Vector(Message.User(prompt)), Iteration.none, Vector.empty, Usage.none, Vector.empty)
