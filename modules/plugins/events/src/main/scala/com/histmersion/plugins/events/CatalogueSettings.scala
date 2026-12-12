package com.histmersion
package plugins.events

import plugin.api.{Plugin, Settings}

final class CatalogueSettings(settings: Settings):
  def links: Either[Plugin.Failure, CatalogueSettings.Links] =
    for
      home <- text(Settings.Key("home-url"))
      record <- text(Settings.Key("record-url"))
    yield CatalogueSettings.Links(home = home, record = record)

  def text(key: Settings.Key): Either[Plugin.Failure, Settings.Text] =
    settings
      .text(key)
      .flatMap(_.filter(_.plain.nonEmpty).toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain))))

  def number(key: Settings.Key): Either[Plugin.Failure, Settings.Number] =
    settings.number(key).flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain))))

  def positive(key: Settings.Key): Either[Plugin.Failure, Settings.Number] =
    number(key).flatMap(value =>
      Either.cond(
        value.plain > 0 && value.plain.isValidInt,
        value,
        Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain))
      )
    )

  def interval(key: Settings.Key): Either[Plugin.Failure, Settings.Number] =
    nonnegative(key)

  def nonnegative(key: Settings.Key): Either[Plugin.Failure, Settings.Number] =
    number(key).flatMap(value =>
      Either.cond(
        value.plain >= 0 && value.plain.isValidInt,
        value,
        Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain))
      )
    )

object CatalogueSettings:
  final case class Links(home: Settings.Text, record: Settings.Text)
