package com.histmersion
package fixtures.testkitprobe

import plugin.api.{Credential, Plugin, Registry, Settings}

final class PeerPlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("testkit-peer"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      entry <- TestkitProbePlugin.url(settings, Settings.Key("entry-url"))
      foreign <- settings.flag(Settings.Key("foreign"))
      credential <-
        if foreign.contains(Settings.Flag(literal = true)) then Right(Some(Credential(Credential.Setting("api-key"))))
        else settings.credential(Settings.Key("peer-key"))
      _ <- context.eventCatalogues.add(
        Registry.Id("peer-catalogue"),
        CatalogueProbe(entry = entry, other = entry, credential = credential)
      )
      _ <- context.gazetteerSources.add(Registry.Id("peer-gazetteer"), GazetteerProbe(entry, credential))
    yield ()
