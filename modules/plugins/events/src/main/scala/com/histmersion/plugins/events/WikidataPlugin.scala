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
      api <- read.text(Settings.Key("site-types.api-url"))
      maxlag <- read.nonnegative(Settings.Key("site-types.maxlag"))
      batch <- read.positive(Settings.Key("site-types.batch"))
      depth <- read.nonnegative(Settings.Key("site-types.superclass-depth"))
      apiInterval <- read.interval(Settings.Key("site-types.request-interval-ms"))
      _ <- context.eventCatalogues.add(
        Registry.Id("wikidata"),
        WikidataCatalogue(
          endpoint = endpoint,
          interval = interval,
          configured = classes,
          languages = languages,
          links = links
        )
      )
      _ <- context.siteTypeRefiners.add(
        Registry.Id("wikidata"),
        SiteRefinement(
          api = api,
          maxlag = maxlag,
          batch = batch,
          depth = depth,
          interval = apiInterval
        )
      )
    yield ()
