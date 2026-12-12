package com.histmersion
package plugins.gazetteers

import plugin.api.{GazetteerRights, Http, Plugin, Registry, Settings}

import scala.language.experimental.captureChecking

final class PolityPolygons extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("gazetteer-cliopatria"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      url <- DownloadedGazetteer.setting(settings, Settings.Key("dataset-url"))
      licence <- DownloadedGazetteer.setting(settings, Settings.Key("licence-url"))
      _ <- context.gazetteerSources.add(
        Registry.Id("cliopatria"),
        Cliopatria(Http.Url.of(url), GazetteerRights.LicenceUrl.of(licence))
      )
    yield ()
