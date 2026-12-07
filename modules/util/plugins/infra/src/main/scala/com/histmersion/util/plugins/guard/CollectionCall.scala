package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.plugin.api.{Plugin, SourceCollection, SourceFetcher}
import com.histmersion.util.plugins.PluginGeneration.*
import com.histmersion.util.plugins.{ProviderCalled, Staged}

final class CollectionCall private[guard] (collection: Staged.Contribution[SourceCollection], call: PluginCall):
  def options: Either[Problems, SourceCollection.Options] =
    collection.lend([C^] =>
      (value: SourceCollection^{C}) => call.guarded(operation(ProviderCalled.Collection.Options))(Right(value.options))
    )

  def reach: Either[Problems, Unit] =
    collection.lend([C^] =>
      (value: SourceCollection^{C}) => call.guarded(operation(ProviderCalled.Collection.Reach))(value.reach)
    )

  def search(query: SourceCollection.Query): Either[Problems, Vector[SourceCollection.Item]] =
    collection.lend([C^] =>
      (value: SourceCollection^{C}) =>
        call.guarded(operation(ProviderCalled.Collection.Search)) {
          if query.limit.exists(_.plain <= 0) then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("limit")))
          else value.search(query)
        }
    )

  def item(id: SourceCollection.Id): Either[Problems, Option[SourceCollection.Item]] =
    collection.lend([C^] =>
      (value: SourceCollection^{C}) => call.guarded(operation(ProviderCalled.Collection.Item))(value.item(id))
    )

  def original(
      id: SourceCollection.Id,
      format: Option[SourceFetcher.File.Extension]
  ): Either[Problems, SourceFetcher.File] =
    collection.lend([C^] =>
      (value: SourceCollection^{C}) =>
        call.guarded(operation(ProviderCalled.Collection.Original))(value.original(id, format))
    )

  def cover(id: SourceCollection.Id): Either[Problems, Option[SourceFetcher.File]] =
    collection.lend([C^] =>
      (value: SourceCollection^{C}) => call.guarded(operation(ProviderCalled.Collection.Cover))(value.cover(id))
    )

  def add(metadata: SourceCollection.Metadata, file: SourceFetcher.File): Either[Problems, SourceCollection.Id] =
    write(SourceCollection.Capability.Add, ProviderCalled.Collection.Add)([C^] =>
      (value: SourceCollection^{C}) => value.add(metadata, file)
    )

  def replace(id: SourceCollection.Id, file: SourceFetcher.File): Either[Problems, Unit] =
    write(SourceCollection.Capability.Replace, ProviderCalled.Collection.Replace)([C^] =>
      (value: SourceCollection^{C}) => value.replace(id, file)
    )

  def update(
      id: SourceCollection.Id,
      metadata: SourceCollection.Metadata
  ): Either[Problems, Vector[SourceCollection.Change]] =
    write(SourceCollection.Capability.Update, ProviderCalled.Collection.Update)([C^] =>
      (value: SourceCollection^{C}) => value.update(id, metadata)
    )

  def set(id: SourceCollection.Id, fields: Vector[SourceCollection.Field]): Either[Problems, Unit] =
    write(SourceCollection.Capability.Set, ProviderCalled.Collection.Set)([C^] =>
      (value: SourceCollection^{C}) => value.set(id, fields)
    )

  private def write[A](
      capability: SourceCollection.Capability,
      member: ProviderCalled.Collection
  )(body: [C^] => SourceCollection^{C} => Either[Plugin.Failure, A]): Either[Problems, A] =
    collection.lend([C^] =>
      (value: SourceCollection^{C}) =>
        call.guarded(operation(member)) {
          if value.options.capabilities.contains(capability) then body(value)
          else Left(Plugin.Failure.Refused(Plugin.Failure.Reason("read-only")))
        }
    )

  private def operation(name: ProviderCalled.Collection): ProviderCalled.Operation =
    ProviderCalled.Operation.collection(name)
