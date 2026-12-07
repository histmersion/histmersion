package com.histmersion.fixtures.testkitprobe

import com.histmersion.plugin.api.{Http, Log, Plugin, Registry, SecretVault, Settings}

final class TestkitProbePlugin extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("testkit-probe"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      loud <- settings.flag(Settings.Key("loud"))
      entry <- TestkitProbePlugin.url(settings, Settings.Key("entry-url"))
      other <- TestkitProbePlugin.url(settings, Settings.Key("other-url"))
      _ = context.log.info(if loud.contains(Settings.Flag(literal = true)) then Log.Line("LOUD") else Log.Line("quiet"))
      _ <- context.secretVaults.add(Registry.Id("probe"), TestkitProbePlugin.Fetching(entry, other, context.http))
    yield ()

object TestkitProbePlugin:
  def url(settings: Settings, key: Settings.Key): Either[Plugin.Failure, Http.Url] =
    settings
      .text(key)
      .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("url"))))
      .map(text => Http.Url.of(text.plain))

  final class Fetching(entry: Http.Url, other: Http.Url, http: Http) extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed] =
      val url = if reference == SecretVault.Reference("entry") then entry else other
      http.get(url, Vector.empty).map(_ => SecretVault.Revealed("opened"))
