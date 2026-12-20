package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import plugin.api.{AiCapabilities, AiCheck, AiFailure, AiHttp, AiProvider, AiRun, AiRuntime, AiTurn, Plugin}
import util.plugins.{ProviderCalled, Staged}
import util.plugins.PluginGeneration.*

final class AiCall private[guard] (provider: Staged.Contribution[AiProvider], call: PluginCall):
  def describe: Either[Problems, AiCall.Description] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Describe))(
          Right(AiCall.Description(value.title, value.description, value.capabilities))
        )
    )

  def check(model: AiTurn.Request.Model): Either[Problems, Either[AiFailure, Unit]] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Check))(Right(value.check(model)))
    )

  def models(http: AiHttp^): Either[Problems, Either[AiFailure, Vector[AiTurn.Request.Model]]] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Models))(Right(value.models(http)))
    )

  def doctor(reach: AiCheck.Reach, http: AiHttp^): Either[Problems, Vector[AiCheck]] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Doctor))(Right(value.doctor(reach, http)))
    )

  def turn(request: AiTurn.Request, http: AiHttp^): Either[Problems, Either[AiFailure, AiTurn]] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Turn))(
          AiCall.checked(value.turn(request, http))
        )
    )

  def runtime: Either[Problems, AiCall.Kind] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Describe))(
          Right(value match
            case _: AiRuntime => AiCall.Kind.CommandLine
            case _            => AiCall.Kind.Turns)
        )
    )

  def step(request: AiRuntime.Step, run: AiRun^): Either[Problems, Either[AiFailure, AiRuntime.Ran]] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Turn))(
          value match
            case runtime: AiRuntime => AiCall.ran(runtime.step(request, run))
            case _                  =>
              Right(Left(AiFailure.Unsupported(AiFailure.Reason("this provider answers single model calls"))))
        )
    )

  def plan(request: AiRuntime.Plan.Request, run: AiRun^): Either[Problems, Either[AiFailure, AiRuntime.Plan]] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Plan))(
          value match
            case runtime: AiRuntime => AiCall.read(runtime.plan(request, run))
            case _                  =>
              Right(Left(AiFailure.Unsupported(AiFailure.Reason("this provider reads no plan"))))
        )
    )

  def login(request: AiRuntime.Login.Request, run: AiRun^): Either[Problems, Either[AiFailure, AiRuntime.Login]] =
    provider.lend([C^] =>
      (value: AiProvider^{C}) =>
        call.guarded(ProviderCalled.Operation.ai(ProviderCalled.Ai.Login))(
          value match
            case runtime: AiRuntime => Right(runtime.login(request, run))
            case _                  =>
              Right(Left(AiFailure.Unsupported(AiFailure.Reason("this provider checks no login"))))
        )
    )

object AiCall:
  enum Kind derives CanEqual:
    case Turns, CommandLine

  private[guard] def read(
      answer: Either[AiFailure, AiRuntime.Plan]
  ): Either[Plugin.Failure, Either[AiFailure, AiRuntime.Plan]] =
    answer match
      case Left(failure) => Right(Left(failure))
      case Right(plan)   =>
        val counted = plan.windows.forall(window =>
          !window.used.plain.isNaN && !window.used.plain.isInfinite && window.used.plain >= 0.0
        )
        val named = plan.windows.forall(window => window.limit.plain.trim.nonEmpty && window.kind.plain.trim.nonEmpty)
        if !counted then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("windows.used")))
        else if !named then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("windows")))
        else Right(Right(plan))

  private[guard] def ran(
      answer: Either[AiFailure, AiRuntime.Ran]
  ): Either[Plugin.Failure, Either[AiFailure, AiRuntime.Ran]] =
    answer match
      case Left(failure) => Right(Left(failure))
      case Right(ran)    =>
        val usages = ran.usage +: ran.served.map(_.usage)
        val counted = usages.forall(usage =>
          Vector(usage.input, usage.output, usage.cacheRead, usage.cacheWrite, usage.reasoning).forall(_.plain >= 0L)
        )
        if !counted then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("usage")))
        else if ran.turns.plain < 0 then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("turns")))
        else Right(Right(ran))

  final case class Description(
      title: AiProvider.Title,
      description: AiProvider.Description,
      capabilities: AiCapabilities
  )

  private[guard] def checked(answer: Either[AiFailure, AiTurn]): Either[Plugin.Failure, Either[AiFailure, AiTurn]] =
    answer match
      case Left(failure) => Right(Left(failure))
      case Right(turn)   =>
        val counted = turn.usage.forall(usage =>
          Vector(usage.input, usage.output, usage.cacheRead, usage.cacheWrite, usage.reasoning).forall(_.plain >= 0L)
        )
        val named = turn.toolCalls.forall(called => called.tool.plain.trim.nonEmpty && called.id.plain.trim.nonEmpty)
        if !counted then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("usage")))
        else if !named then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("toolCalls")))
        else Right(Right(turn))
