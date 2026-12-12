package com.histmersion
package plugins.events

import plugin.api.{Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class NoaaPlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("events-noaa"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    val read = CatalogueSettings(settings)
    for
      links <- read.links
      url <- read.text(Settings.Key("events.noaa.url"))
      page <- read.positive(Settings.Key("events.noaa.page-size"))
      interval <- read.interval(Settings.Key("events.noaa.request-interval-ms"))
      datasets <- read.text(Settings.Key("events.noaa.datasets"))
      _ <- context.eventCatalogues.add(
        Registry.Id("noaa"),
        NoaaCatalogue(endpoint = url, pageSize = page, interval = interval, datasets = datasets, links = links)
      )
    yield ()
