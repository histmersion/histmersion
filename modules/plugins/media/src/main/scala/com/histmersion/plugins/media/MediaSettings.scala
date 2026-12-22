package com.histmersion
package plugins.media

import plugin.api.{Credential, Plugin, Settings}

final case class MediaSettings(
    enabled: Settings.Flag,
    api: Settings.Text,
    images: Settings.Text,
    page: Settings.Text,
    licenceUrl: Settings.Text,
    candidates: Settings.Number,
    perPlace: Settings.Number,
    interval: Settings.Number,
    display: Settings.Number,
    thumb: Settings.Number,
    maxYear: Settings.Number,
    backoff: Vector[Settings.Number],
    excludedProviders: Vector[Settings.Text],
    excludedDataProviders: Vector[Settings.Text],
    excludedTypes: Vector[Settings.Text],
    key: Option[Credential],
    keyHost: Option[Settings.Text]
)

object MediaSettings:
  def read(settings: Settings, provider: Settings.Text): Either[Plugin.Failure, MediaSettings] =
    val prefix = s"media.${provider.plain}."
    def number(name: String): Either[Plugin.Failure, Settings.Number] =
      settings.number(Settings.Key.of(prefix + name)).flatMap(_.toRight(invalid(prefix + name)))
    def text(name: String): Either[Plugin.Failure, Settings.Text] =
      settings.text(Settings.Key.of(prefix + name)).map(_.getOrElse(Settings.Text("")))
    def items(name: String): Either[Plugin.Failure, Vector[Settings.Text]] =
      text(name).map(_.plain.split(",").toVector.map(_.trim).filter(_.nonEmpty).map(Settings.Text.of))
    for
      enabled <- settings.flag(Settings.Key.of(prefix + "enabled"))
      api <- text("api-url")
      images <- text("image-url")
      page <- text("page-url")
      statedUrl <- settings.text(Settings.Key("licence-url"))
      cc0Url <- settings.text(Settings.Key("cc0-url"))
      candidates <- number("candidates")
      perPlace <- number("per-place")
      interval <- number("request-interval-ms")
      display <- number("display-px")
      thumb <- settings.number(Settings.Key("media.thumb-px"))
      maxYear <- number("max-year")
      backoff <- items("refusal-backoff-seconds")
      providers <- items("exclude-providers")
      dataProviders <- items("exclude-data-providers")
      types <- items("exclude-types")
      key <- settings.credential(Settings.Key("api-key"))
      keyHost <- settings.text(Settings.Key("key-host"))
      _ <- Either.cond(
        api.plain.nonEmpty && Vector(candidates, perPlace, interval, display).forall(n =>
          n.plain >= 0 && n.plain.isValidInt
        ) &&
          maxYear.plain.isValidInt && thumb.forall(n => n.plain > 0 && n.plain.isValidInt) &&
          backoff.forall(_.plain.toLongOption.exists(n => n > 0 && n <= Long.MaxValue / 1000)),
        (),
        invalid(prefix)
      )
    yield MediaSettings(
      enabled.getOrElse(Settings.Flag(literal = true)),
      api = api,
      images = images,
      page = page,
      licenceUrl = statedUrl.orElse(cc0Url).getOrElse(Settings.Text("")),
      candidates = candidates,
      perPlace = perPlace,
      interval = interval,
      display = display,
      thumb = thumb.getOrElse(Settings.Number(330)),
      maxYear = maxYear,
      backoff.flatMap(_.plain.toLongOption).map(n => Settings.Number.of(n * 1000)),
      excludedProviders = providers,
      excludedDataProviders = dataProviders,
      excludedTypes = types,
      key,
      keyHost
    )

  private def invalid(field: String): Plugin.Failure = Plugin.Failure.Invalid(Plugin.Failure.Field.of(field))
