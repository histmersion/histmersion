package com.histmersion
package plugins.aicli

import plugin.api.{AiRun, Plugin, Settings}

import scala.language.experimental.captureChecking

final case class ClaudeCodeSettings(
    configDir: Option[Settings.Text],
    extraArgs: Vector[String],
    useApiKey: ClaudeCodeSettings.ApiKey,
    loopback: ClaudeCodeSettings.Loopback,
    slashCommands: ClaudeCodeSettings.SlashCommands,
    timeout: Plugin.Failure.Seconds,
    env: Vector[AiRun.Change]
)

object ClaudeCodeSettings:
  enum ApiKey derives CanEqual:
    case Removed, Kept

  enum Loopback derives CanEqual:
    case Only, Beyond

  enum SlashCommands derives CanEqual:
    case Disabled, Loaded

  def command: Settings.Key = key("command")

  def configDirKey: Settings.Key = key("config-dir")

  def key(name: String): Settings.Key = Settings.Key.of(s"agents.providers.claude-code.$name")

  def read(settings: Settings): Either[Plugin.Failure, ClaudeCodeSettings] =
    for
      configDir <- settings.text(configDirKey)
      extra <- settings.text(key("extra-args"))
      apiKey <- settings.flag(key("use-api-key"))
      beyond <- settings.flag(key("allow-non-loopback"))
      slash <- settings.flag(key("disable-slash-commands"))
      seconds <- settings
        .number(key("timeout-seconds"))
        .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key("timeout-seconds").plain))))
      env <- settings.entries(key("env"))
    yield ClaudeCodeSettings(
      configDir.filter(_.plain.trim.nonEmpty),
      extra.toVector.flatMap(_.plain.trim.split("\\s+").toVector).filter(_.nonEmpty),
      if apiKey.exists(_.plain) then ApiKey.Kept else ApiKey.Removed,
      if beyond.exists(_.plain) then Loopback.Beyond else Loopback.Only,
      if slash.forall(_.plain) then SlashCommands.Disabled else SlashCommands.Loaded,
      Plugin.Failure.Seconds.of(seconds.plain.max(1L)),
      env.map((name, value) =>
        val variable = AiRun.Change.Name.of(name.plain)
        value.map(_.plain).filter(_.nonEmpty) match
          case Some(text) => AiRun.Change.Put(variable, AiRun.Argument.Text(AiRun.Argument.Value.of(text)))
          case None       => AiRun.Change.Remove(variable)
      )
    )
