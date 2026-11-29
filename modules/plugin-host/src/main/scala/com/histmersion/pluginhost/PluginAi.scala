package com.histmersion
package pluginhost

import com.histmersion.util.problem.Problem
import com.histmersion.plugin.*

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Spi, "calls a plugin's AI provider, turning its failures into host errors")
object PluginAi:
  type ModelName = ModelName.T
  object ModelName extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def check(provider: AiProvider, model: ModelName): Either[Problem, Unit] =
    try
      Option(provider.check(AiProvider.CheckModel(model.value)))
        .getOrElse(Left(PluginMedia.answeredNothing))
    catch
      case e: InterruptedException => throw e
      case NonFatal(e)             => Left(PluginMedia.threw(e))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def turn(provider: AiProvider, request: AiTurn.Request, http: AiHttp): Either[Problem, AiTurn] =
    val answer =
      try
        Option(provider.turn(request, http))
          .getOrElse(Left(PluginMedia.answeredNothing))
      catch
        case e: InterruptedException => throw e
        case NonFatal(e)             => Left(PluginMedia.threw(e))
    answer.flatMap(t => Option(t).toRight(PluginMedia.answeredNothing))
