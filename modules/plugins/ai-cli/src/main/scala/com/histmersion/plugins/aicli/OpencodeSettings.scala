package com.histmersion
package plugins.aicli

import plugin.api.{Plugin, Settings}

import scala.language.experimental.captureChecking

final case class OpencodeSettings(login: OpencodeSettings.Login, timeout: Plugin.Failure.Seconds)

object OpencodeSettings:
  enum Login derives CanEqual:
    case Chatgpt, Other

  def command: Settings.Key = key("command")

  def key(name: String): Settings.Key = Settings.Key.of(s"agents.providers.opencode.$name")

  def read(settings: Settings): Either[Plugin.Failure, OpencodeSettings] =
    for
      login <- settings.flag(key("chatgpt-login"))
      seconds <- settings
        .number(key("timeout-seconds"))
        .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key("timeout-seconds").plain))))
    yield OpencodeSettings(
      if login.exists(_.plain) then Login.Chatgpt else Login.Other,
      Plugin.Failure.Seconds.of(seconds.plain.max(1L))
    )
