package com.histmersion
package plugins.vaults

import plugin.api.{Plugin, Settings}

import scala.language.experimental.captureChecking

object VaultSettings:
  def seconds(settings: Settings, key: Settings.Key): Either[Plugin.Failure, Plugin.Failure.Seconds] =
    settings
      .number(key)
      .flatMap(
        _.filter(number => number.plain > 0)
          .map(number => Plugin.Failure.Seconds.of(number.plain))
          .toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain)))
      )

  def field(settings: Settings, key: Settings.Key): Either[Plugin.Failure, VaultReference.Field] =
    settings
      .text(key)
      .flatMap(
        _.map(_.plain.trim)
          .filter(VaultReference.plain)
          .map(VaultReference.Field.of)
          .toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain)))
      )
