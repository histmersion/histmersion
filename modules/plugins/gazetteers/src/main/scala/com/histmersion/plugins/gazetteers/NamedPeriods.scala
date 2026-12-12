package com.histmersion
package plugins.gazetteers

import plugin.api.{Http, Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class NamedPeriods extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("gazetteer-chronontology"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      url <- DownloadedGazetteer.setting(settings, Settings.Key("dataset-url"))
      _ <- context.gazetteerSources.add(Registry.Id("chronontology"), ChronOntology(Http.Url.of(url)))
    yield ()
