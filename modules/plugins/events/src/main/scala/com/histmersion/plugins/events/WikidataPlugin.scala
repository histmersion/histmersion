package com.histmersion
package plugins.events

import plugin.api.{Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class WikidataPlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("events-wikidata"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    val read = CatalogueSettings(settings)
    for
      links <- read.links
      endpoint <- read.text(Settings.Key("events.wikidata.sparql-url"))
      interval <- read.interval(Settings.Key("events.wikidata.request-interval-ms"))
      classes <- read.text(Settings.Key("events.wikidata.classes"))
      languages <- read.text(Settings.Key("events.wikidata.languages"))
      _ <- context.eventCatalogues.add(
        Registry.Id("wikidata"),
        WikidataCatalogue(endpoint, interval, classes, languages, links)
      )
    yield ()
