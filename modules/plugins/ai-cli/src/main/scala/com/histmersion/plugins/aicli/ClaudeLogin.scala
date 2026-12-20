package com.histmersion
package plugins.aicli

import plugin.api.{AiFailure, AiRun, AiRuntime, Json}

import scala.language.experimental.captureChecking

final case class ClaudeLogin(loggedIn: Boolean, method: String, plan: Option[String]):
  def login(useApiKey: ClaudeCodeSettings.ApiKey): AiRuntime.Login =
    if !loggedIn then AiRuntime.Login.Missing(ClaudeLogin.notLoggedIn)
    else if useApiKey == ClaudeCodeSettings.ApiKey.Removed && ClaudeLogin.keyMethods.contains(method) then
      AiRuntime.Login.Missing(
        AiFailure.Reason.of(
          s"logged in with an API key ($method), not a Claude plan — log in with your Claude account, or set use-api-key"
        )
      )
    else AiRuntime.Login.Present(AiFailure.Reason.of(s"logged in ($method${plan.fold("")(p => s", plan $p")})"))

object ClaudeLogin:
  def arguments: Vector[AiRun.Argument] =
    Vector("auth", "status").map(value => AiRun.Argument.Text(AiRun.Argument.Value.of(value)))

  def environment(settings: ClaudeCodeSettings): Vector[AiRun.Change] =
    (if settings.useApiKey == ClaudeCodeSettings.ApiKey.Removed then
       Vector("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN").map(name => AiRun.Change.Remove(AiRun.Change.Name.of(name)))
     else Vector.empty) ++
      settings.configDir.toVector.map(_ =>
        AiRun.Change.Put(
          AiRun.Change.Name.of("CLAUDE_CONFIG_DIR"),
          AiRun.Argument.At(AiRun.Path.Setting(ClaudeCodeSettings.configDirKey))
        )
      )

  def read(ran: AiRun.Ran, useApiKey: ClaudeCodeSettings.ApiKey): Either[AiFailure, AiRuntime.Login] =
    val said = ran.lines.map(_.plain).mkString("\n").trim
    Json.parse(said).toOption.filter(_.asObject.isDefined) match
      case None =>
        Left(
          AiFailure.Unusable(
            ClaudeCodeSettings.command,
            AiFailure.Reason.of(s"'claude auth status' did not answer JSON: ${said.take(200)}")
          )
        )
      case Some(answer) =>
        Right(
          ClaudeLogin(
            ClaudeStream.field(answer, "loggedIn").flatMap(_.asBoolean).getOrElse(false),
            ClaudeStream.text(answer, "authMethod").getOrElse("unknown"),
            ClaudeStream.text(answer, "subscriptionType").filter(_.nonEmpty)
          ).login(useApiKey)
        )

  def notLoggedIn: AiFailure.Reason =
    AiFailure.Reason("not logged in — run `claude`, then /login (or `claude setup-token` for a long-lived token)")

  private def keyMethods: Set[String] = Set("api_key", "api_key_helper")
