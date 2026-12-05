package com.histmersion.fixtures.hello

import com.histmersion.plugin.api.{Log, Plugin, Registry, SecretVault, Settings}

final class HelloPlugin extends Plugin:
  def info: Plugin.Info = Plugin.Info(Plugin.Info.Id("hello"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      greeting <- settings.text(Settings.Key("greeting"))
      mirrors <- settings.texts(Settings.Key("mirrors"))
      _ = context.log.info(Log.Line.of(s"hello, ${greeting.fold("nobody")(_.plain)}: ${mirrors.size} mirror(s)"))
      _ <- context.secretVaults.add(Registry.Id("hello"), HelloPlugin.Echo(mirrors.size))
    yield ()

object HelloPlugin:
  final class Echo(mirrors: Int) extends SecretVault:
    private lazy val prefix = Vector.fill(mirrors)("echo").mkString("-")

    def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed] =
      Option.when(mirrors > 0)(prefix).toRight(Plugin.Failure.NotFound).map(_ => SecretVault.Revealed("echoed"))
