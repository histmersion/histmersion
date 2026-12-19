package com.histmersion
package plugins.aicli

import plugin.api.AiRuntime

import java.util.Locale

import scala.language.experimental.captureChecking

final case class CliAnswer(text: String):
  def unfenced: String =
    val trimmed = text.trim
    if trimmed.startsWith("```") then
      trimmed.dropWhile(_ != '\n').drop(1).reverse.dropWhile(_ != '`').dropWhile(_ == '`').reverse.trim
    else trimmed

  def answer: Option[AiRuntime.Ran.Answer] = Option(unfenced).filter(_.nonEmpty).map(AiRuntime.Ran.Answer.of)

  def saysLimit: Boolean =
    val low = text.toLowerCase(Locale.ROOT)
    Vector("usage limit", "rate limit reached", "rate_limit_reached", "hit your limit", "quota exceeded")
      .exists(low.contains)
