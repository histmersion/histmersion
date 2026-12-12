package com.histmersion
package plugins.events

import plugin.api.{Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class GvpPlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("events-gvp"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    val read = CatalogueSettings(settings)
    for
      links <- read.links
      url <- read.text(Settings.Key("events.gvp.url"))
      page <- read.positive(Settings.Key("events.gvp.page-size"))
      window <- read.positive(Settings.Key("events.gvp.window-years"))
      interval <- read.interval(Settings.Key("events.gvp.request-interval-ms"))
      floor <- read.number(Settings.Key("events.gvp.floor-year"))
      minimum <- read.number(Settings.Key("events.min-year"))
      _ <- context.eventCatalogues.add(
        Registry.Id("gvp"),
        GvpCatalogue(
          endpoint = url,
          pageSize = page,
          windowYears = window,
          interval = interval,
          floor = floor,
          minimum = minimum,
          links = links
        )
      )
    yield ()
