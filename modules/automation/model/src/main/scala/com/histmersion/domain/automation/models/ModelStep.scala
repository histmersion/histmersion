package com.histmersion
package domain.automation.models

import domain.automation.agents.ToolName
import kernel.{Newtype, Secret}

import io.github.iltotore.iron.constraint.any.Pure

final case class ModelStep(
    role: Option[ModelStep.Role],
    known: Vector[ToolName],
    builtins: Vector[ModelStep.Builtin],
    grant: Option[ModelStep.Grant],
    quota: Option[ModelStep.Url]
) derives CanEqual

object ModelStep:
  type Role = Role.T
  object Role extends Newtype[String, Pure]

  type Builtin = Builtin.T
  object Builtin extends Newtype[String, Pure]

  type Url = Url.T
  object Url extends Newtype[String, Pure]

  type Server = Server.T
  object Server extends Newtype[String, Pure]

  type Token = Token.T
  object Token extends Newtype[String, Pure]

  final case class Grant(server: Server, url: Url, token: Secret[Token]) derives CanEqual

  type Retries = Retries.T
  object Retries extends Newtype[Int, Pure]

  type Chars = Chars.T
  object Chars extends Newtype[Int, Pure]:
    def retained(limit: Chars, value: Message.Text): Option[Message.Text] =
      Option.when(Message.Text.written(value).length <= unwrap(limit).max(0))(value)

  type Points = Points.T
  object Points extends Newtype[Int, Pure]:
    def retained(limit: Points, values: Vector[Message.Text]): Vector[Message.Text] = values.take(unwrap(limit).max(0))

  final case class Retry(previousAnswerChars: Chars, points: Points) derives CanEqual

  final case class Limits(
      maxIterations: ToolLoop.Iteration,
      maxTokens: ToolLoop.MaxTokens,
      retries: Retries,
      answerChars: Chars,
      retry: Retry
  ) derives CanEqual:
    def probe: Limits =
      Limits(
        ToolLoop.Iteration.atMost(maxIterations, 3),
        ToolLoop.MaxTokens.of(ToolLoop.MaxTokens.tokens(maxTokens).min(512L).toInt),
        retries,
        answerChars,
        retry
      )

  final case class Request(
      system: ToolLoop.System,
      prompt: Message.Text,
      offered: Vector[ToolName],
      answer: Answer.Shape,
      maxTokens: ToolLoop.MaxTokens,
      maxIterations: ToolLoop.Iteration,
      step: ModelStep
  ) derives CanEqual

  enum Finish derives CanEqual:
    case Answered, TurnLimit, BudgetLimit
    case Failed(reason: ToolLoop.Reason)

  final case class Ran(
      history: Vector[Message],
      answer: Option[Message.Text],
      said: Option[Message.Text],
      finish: Finish,
      turns: ToolLoop.Iteration,
      calls: Vector[ToolLoop.Call],
      usage: Usage
  ) derives CanEqual
