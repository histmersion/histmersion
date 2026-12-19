package com.histmersion
package plugins.aicli

import plugin.api.{AiRun, Plugin, Settings}

import scala.language.experimental.captureChecking

final case class CodexSettings(home: AiRun.Path, apiKey: CodexSettings.ApiKey, timeout: Plugin.Failure.Seconds)

object CodexSettings:
  enum ApiKey derives CanEqual:
    case Removed, Kept

  def command: Settings.Key = key("command")

  def homeKey: Settings.Key = key("home")

  def generatedHome: String = "codex/home"

  def key(name: String): Settings.Key = Settings.Key.of(s"agents.providers.codex.$name")

  def read(settings: Settings): Either[Plugin.Failure, CodexSettings] =
    for
      home <- settings.text(homeKey)
      apiKey <- settings.flag(key("use-api-key"))
      seconds <- settings
        .number(key("timeout-seconds"))
        .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key("timeout-seconds").plain))))
    yield CodexSettings(
      home
        .filter(_.plain.trim.nonEmpty)
        .fold(AiRun.Path.Generated(AiRun.Path.Below.of(generatedHome)))(_ => AiRun.Path.Setting(homeKey)),
      if apiKey.exists(_.plain) then ApiKey.Kept else ApiKey.Removed,
      Plugin.Failure.Seconds.of(seconds.plain.max(1L))
    )
