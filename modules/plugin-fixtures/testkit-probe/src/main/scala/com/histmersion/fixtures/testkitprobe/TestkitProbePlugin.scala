package com.histmersion.fixtures.testkitprobe

import com.histmersion.plugin.api.{Http, Log, Plugin, Registry, SecretVault, Settings}

final class TestkitProbePlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("testkit-probe"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      loud <- settings.flag(Settings.Key("loud"))
      _ = context.log.info(if loud.contains(Settings.Flag(true)) then Log.Line("LOUD") else Log.Line("quiet"))
      _ <- context.secretVaults.add(Registry.Id("probe"), TestkitProbePlugin.Fetching(context.http))
    yield ()

object TestkitProbePlugin:
  final class Fetching(http: Http) extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed] =
      val url =
        if reference == SecretVault.Reference("entry") then Http.Url("https://zq.example/entry")
        else Http.Url("https://zq.example/other")
      http.get(url, Vector.empty).map(_ => SecretVault.Revealed("opened"))
