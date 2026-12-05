package com.histmersion.util.plugins.guard.probe

import com.histmersion.plugin.api.{Plugin, Registry, SecretVault, Settings, SourceFetcher}

final class VaultProbe extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("zq-vault-plugin"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    for
      _ <- context.secretVaults.add(Registry.Id("zq-vault"), VaultProbe.Vault())
      _ <- context.sourceFetchers.add(Registry.Id("zq-fetcher"), VaultProbe.Holding())
    yield ()

object VaultProbe:
  final class Vault extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed] =
      if reference == SecretVault.Reference("entry") then Right(SecretVault.Revealed("zq-from-vault"))
      else Left(Plugin.Failure.NotFound)

  final class Holding extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)
