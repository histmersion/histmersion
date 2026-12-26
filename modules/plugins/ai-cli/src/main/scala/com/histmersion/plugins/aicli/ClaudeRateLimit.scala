package com.histmersion
package plugins.aicli

import plugin.api.{AiFailure, AiRuntime, Json}

import scala.language.experimental.captureChecking

final case class ClaudeRateLimit(info: Json):
  import ClaudeRateLimit.*

  def windows: Vector[AiRuntime.Plan.Window] =
    val status = ClaudeStream.text(info, "status")
    val named = ClaudeStream.text(info, "rateLimitType")
    val unified = ClaudeStream.field(info, "unifiedWindows").flatMap(_.asObject).toVector.flatMap(_.fields)
    val fromUnified = unified.flatMap((kind, window) =>
      utilization(window).map(used =>
        AiRuntime.Plan.Window(
          claude,
          AiRuntime.Plan.Window.Kind.of(kind),
          None,
          used,
          resetsAt(window),
          if status.contains(rejected) && named.contains(kind) then AiRuntime.Plan.Window.State.Refused
          else AiRuntime.Plan.Window.State.Allowed
        )
      )
    )
    if fromUnified.nonEmpty then fromUnified
    else
      named.toVector.flatMap(kind =>
        if status.contains(rejected) then
          Vector(
            AiRuntime.Plan.Window(
              claude,
              AiRuntime.Plan.Window.Kind.of(kind),
              None,
              utilization(info).getOrElse(AiRuntime.Plan.Window.Used(100.0)),
              resetsAt(info),
              AiRuntime.Plan.Window.State.Refused
            )
          )
        else
          utilization(info).toVector.map(used =>
            AiRuntime.Plan.Window(
              claude,
              AiRuntime.Plan.Window.Kind.of(kind),
              None,
              used,
              resetsAt(info),
              AiRuntime.Plan.Window.State.Allowed
            )
          )
      )

object ClaudeRateLimit:
  def claude: AiRuntime.Plan.Window.Limit = AiRuntime.Plan.Window.Limit("claude")

  def usageLimit: AiRuntime.Plan.Window.Kind = AiRuntime.Plan.Window.Kind("usage_limit")

  private def rejected: String = "rejected"

  def event: String = "rate_limit_event"

  def of(event: Json): Option[ClaudeRateLimit] =
    Option
      .when(ClaudeStream.text(event, "type").contains(ClaudeRateLimit.event))(
        ClaudeStream.field(event, "rate_limit_info")
      )
      .flatten
      .map(ClaudeRateLimit(_))

  private def utilization(window: Json): Option[AiRuntime.Plan.Window.Used] =
    ClaudeStream
      .field(window, "utilization")
      .flatMap(_.asDecimal)
      .map(fraction => AiRuntime.Plan.Window.Used.of((fraction * 100).toDouble))

  private def resetsAt(window: Json): Option[AiFailure.EpochSeconds] =
    ClaudeStream.field(window, "resetsAt").flatMap(_.asLong).map(AiFailure.EpochSeconds.of)

  def reached(limit: AiFailure): Option[AiRuntime.Plan.Window] = limit match
    case AiFailure.LimitedUntil(resetsAt) => Some(spent(Some(resetsAt)))
    case AiFailure.Limited(_)             => Some(spent(None))
    case AiFailure.Unset(_) | AiFailure.Unusable(_, _) | AiFailure.Unsupported(_) | AiFailure.Answered(_, _, _) |
        AiFailure.Unreadable(_, _) | AiFailure.Unreachable(_, _) | AiFailure.Ungranted(_) |
        AiFailure.UngrantedCommand(_) | AiFailure.Unlaunched(_, _) | AiFailure.Overran(_, _) |
        AiFailure.Charged(_, _) =>
      None

  private def spent(resetsAt: Option[AiFailure.EpochSeconds]): AiRuntime.Plan.Window =
    AiRuntime.Plan.Window(
      claude,
      usageLimit,
      None,
      AiRuntime.Plan.Window.Used(100.0),
      resetsAt,
      AiRuntime.Plan.Window.State.Refused
    )
