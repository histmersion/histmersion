package com.histmersion
package domain.automation.models

import domain.automation.agents.ToolName
import kernel.Newtype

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

  final case class Grant(server: Server, url: Url, token: Token) derives CanEqual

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
