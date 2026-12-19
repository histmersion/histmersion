package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import plugin.api.{AiCapabilities, AiCheck, AiFailure, AiHttp, AiProvider, AiTurn, Plugin}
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

object AiCall:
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
