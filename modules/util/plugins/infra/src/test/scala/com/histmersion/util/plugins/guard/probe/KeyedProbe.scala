package com.histmersion.util.plugins.guard.probe

import com.histmersion.plugin.api.{Plugin, Registry, Settings}

final class KeyedProbe extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("zq-keyed"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      _ <- settings.credential(Settings.Key("api-key"))
      _ <- settings.credential(Settings.Key("vault-key"))
      _ <- context.sourceCollections.add(Registry.Id("zq-keyed-collection"), VaultProbe.Collection())
    yield ()
