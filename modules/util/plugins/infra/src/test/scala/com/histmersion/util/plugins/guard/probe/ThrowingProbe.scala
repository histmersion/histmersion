package com.histmersion.util.plugins.guard.probe

import com.histmersion.plugin.api.{Plugin, Registry, Settings}

final class ThrowingProbe extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("zq-throws"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    context.sourceCollections.add(Registry.Id("zq-thrown-collection"), VaultProbe.Collection()).flatMap { _ =>
      throw IllegalStateException("zq-throws broke")
    }
