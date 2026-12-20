package com.histmersion
package plugins.aicli

import plugin.api.{AiFailure, AiRuntime, AiTurn, Json}

import scala.language.experimental.captureChecking

final case class CodexRateLimits(result: Json):
  import CodexRateLimits.*

  def plan: AiRuntime.Plan =
    val byLimit = ClaudeStream.field(result, "rateLimitsByLimitId").flatMap(_.asObject).toVector.flatMap(_.fields)
    val buckets =
      if byLimit.nonEmpty then byLimit.map(_._2)
      else ClaudeStream.field(result, "rateLimits").filterNot(_.isNull).toVector
    AiRuntime.Plan(
      buckets.flatMap(windows),
      ClaudeStream
        .field(result, "ordinaryUsageAllowed")
        .flatMap(_.asBoolean)
        .filter(allowed => !allowed)
        .map(_ => AiRuntime.Plan.Refusal(ordinaryUseRefused, None)),
      buckets.flatMap(bucket => ClaudeStream.text(bucket, "planType")).headOption.map(AiRuntime.Plan.Kind.of)
    )

object CodexRateLimits:
  def codex: String = "codex"

  def ordinaryUseRefused: AiFailure.Reason =
    AiFailure.Reason("The ChatGPT plan does not allow ordinary use now (ordinaryUsageAllowed: false).")

  def requests: Vector[String] =
    Vector(
      """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"clientInfo":{"name":"histmersion","title":"Histmersion","version":"1"}}}""",
      """{"jsonrpc":"2.0","method":"initialized"}""",
      """{"jsonrpc":"2.0","id":2,"method":"account/rateLimits/read"}"""
    )

  private def windows(bucket: Json): Vector[AiRuntime.Plan.Window] =
    val limit = ClaudeStream.text(bucket, "limitId").getOrElse(codex)
    val reached = ClaudeStream.field(bucket, "rateLimitReachedType").exists(found => !found.isNull)
    val model = ClaudeStream.text(bucket, "normalModelSlug").filter(_ => limit != codex)
    Vector("primary", "secondary")
      .flatMap(name => ClaudeStream.field(bucket, name).filterNot(_.isNull))
      .flatMap(window =>
        for
          used <- ClaudeStream.field(window, "usedPercent").flatMap(_.asDecimal)
          minutes <- ClaudeStream.field(window, "windowDurationMins").flatMap(_.asLong)
        yield AiRuntime.Plan.Window(
          AiRuntime.Plan.Window.Limit.of(limit),
          AiRuntime.Plan.Window.Kind.of(s"${minutes}m"),
          model.map(AiTurn.Request.Model.of),
          AiRuntime.Plan.Window.Used.of(used.toDouble),
          ClaudeStream.field(window, "resetsAt").flatMap(_.asLong).map(AiFailure.EpochSeconds.of),
          if reached then AiRuntime.Plan.Window.State.Refused else AiRuntime.Plan.Window.State.Allowed
        )
      )

  def answer(lines: Vector[String]): Option[Json] =
    lines.flatMap(answering).headOption

  def answers(line: String): Boolean = answering(line).isDefined

  private def answering(line: String): Option[Json] =
    Option(line.trim)
      .filter(_.startsWith("{"))
      .flatMap(text => Json.parse(text).toOption)
      .filter(message => ClaudeStream.field(message, "id").flatMap(_.asInt).contains(2))
