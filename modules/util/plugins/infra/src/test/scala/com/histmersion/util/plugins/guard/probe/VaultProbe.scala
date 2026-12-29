package com.histmersion
package util.plugins.guard.probe

import plugin.api.{Plugin, Registry, SecretVault, Settings, SourceCollection, SourceFetcher}

final class VaultProbe extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("zq-vault-plugin"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      _ <- context.secretVaults.add(Registry.Id("zq-vault"), VaultProbe.Vault())
      _ <- context.sourceFetchers.add(Registry.Id("zq-fetcher"), VaultProbe.Holding())
      _ <- context.sourceCollections.add(Registry.Id("zq-collection"), VaultProbe.Collection())
    yield ()

object VaultProbe:
  final class Vault extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed] =
      if reference == SecretVault.Reference("entry") then Right(SecretVault.Revealed("zq-from-vault"))
      else if reference == SecretVault.Reference("second") then Right(SecretVault.Revealed("zq-second"))
      else Left(Plugin.Failure.NotFound)

  final class Holding extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open

    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)

  final class Collection extends SourceCollection:
    def options: SourceCollection.Options = SourceCollection.Options(
      SourceCollection.Title("Probe"),
      SourceCollection.Description("Crafted"),
      Set(SourceCollection.Capability.Read)
    )
    def reach: Either[Plugin.Failure, Unit] = Right(())
    def search(query: SourceCollection.Query): Either[Plugin.Failure, Vector[SourceCollection.Item]] = Right(
      Vector.empty
    )
    def item(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceCollection.Item]] = Right(None)
    def original(
        id: SourceCollection.Id,
        format: Option[SourceFetcher.File.Extension]
    ): Either[Plugin.Failure, SourceFetcher.File] = Left(Plugin.Failure.NotFound)
    def cover(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceFetcher.File]] = Right(None)
    def add(
        metadata: SourceCollection.Metadata,
        file: SourceFetcher.File
    ): Either[Plugin.Failure, SourceCollection.Id] = Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Internal))
    def replace(id: SourceCollection.Id, file: SourceFetcher.File): Either[Plugin.Failure, Unit] = Left(
      Plugin.Failure.Broken(Plugin.Failure.Breakage.Internal)
    )
    def update(
        id: SourceCollection.Id,
        metadata: SourceCollection.Metadata
    ): Either[Plugin.Failure, Vector[SourceCollection.Change]] = Left(
      Plugin.Failure.Broken(Plugin.Failure.Breakage.Internal)
    )
    def set(id: SourceCollection.Id, fields: Vector[SourceCollection.Field]): Either[Plugin.Failure, Unit] = Left(
      Plugin.Failure.Broken(Plugin.Failure.Breakage.Internal)
    )
