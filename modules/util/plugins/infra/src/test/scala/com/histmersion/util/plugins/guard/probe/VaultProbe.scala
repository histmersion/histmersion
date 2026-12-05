package com.histmersion.util.plugins.guard.probe

import com.histmersion.plugin.api.{Plugin, Registry, SecretVault, Settings}

final class VaultProbe extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("zq-vault-plugin"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context): Either[Plugin.Failure, Unit] =
    context.secretVaults.add(Registry.Id("zq-vault"), VaultProbe.Vault())

object VaultProbe:
  final class Vault extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed] =
      if reference == SecretVault.Reference("entry") then Right(SecretVault.Revealed("zq-from-vault"))
      else Left(Plugin.Failure.NotFound)
