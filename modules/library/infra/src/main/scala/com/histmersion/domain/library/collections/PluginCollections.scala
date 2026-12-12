package com.histmersion
package domain.library.collections

import domain.kernel.problem.Problems
import domain.library.ingest.Upload
import domain.library.sources.Source
import plugin.api.{Registry, SourceCollection, SourceFetcher, Text}
import util.nonempty.NonEmptyVector
import util.plugins.PluginSet
import util.plugins.guard.{CollectionCall, Guarded}
import util.runtime.Live

final class PluginCollections(plugins: Live[PluginSet], guarded: Guarded) extends Collection.Provider:
  def list: Either[Problems, Vector[Collection.Info]] =
    plugins.current.collections
      .sortBy(_.id.plain)
      .foldLeft[Either[Problems, Vector[Collection.Info]]](Right(Vector.empty)) { (found, contribution) =>
        for
          previous <- found
          next <- info(Collection.Name.lift.carried(contribution.id))
        yield previous :+ next
      }

  def info(name: Collection.Name): Either[Problems, Collection.Info] =
    for
      call <- lookup(name)
      options <- call.options
    yield Collection.Info(
      name,
      Collection.Text.lift.carried(options.title),
      Collection.Text.lift.carried(options.description),
      options.capabilities.map {
        case SourceCollection.Capability.Read    => Collection.Capability.Read
        case SourceCollection.Capability.Add     => Collection.Capability.Add
        case SourceCollection.Capability.Replace => Collection.Capability.Replace
        case SourceCollection.Capability.Update  => Collection.Capability.Update
        case SourceCollection.Capability.Set     => Collection.Capability.Set
      },
      call.reach.left.toOption.toVector.flatMap(_.toVector)
    )

  def search(name: Collection.Name, query: Collection.Query): Either[Problems, Vector[Collection.Item]] =
    lookup(name)
      .flatMap(
        _.search(
          SourceCollection.Query(
            query.text.map(SourceCollection.Text.lift.carried(_)),
            query.limit.map(SourceCollection.Limit.lift.carried(_))
          )
        )
      )
      .map(_.map(PluginCollections.item))

  def item(name: Collection.Name, id: Collection.Id): Either[Problems, Collection.Item] =
    lookup(name)
      .flatMap(_.item(SourceCollection.Id.lift.carried(id)))
      .flatMap(_.toRight(NonEmptyVector.one(Collection.Problem.Missing(name, id))))
      .map(PluginCollections.item)

  def original(
      name: Collection.Name,
      id: Collection.Id,
      format: Option[Upload.Extension]
  ): Either[Problems, Collection.Copy] =
    lookup(name)
      .flatMap(
        _.original(SourceCollection.Id.lift.carried(id), format.map(SourceFetcher.File.Extension.lift.carried(_)))
      )
      .map { file =>
        Collection.Copy(
          Upload(
            Upload.Name.paper(Upload.Extension.lift.carried(file.extension)),
            Upload.Bytes.copied(file.bytes.plain)
          ),
          Source.Provenance.lift.carried(file.source),
          file.url.map(Collection.Text.lift.carried(_))
        )
      }

  def add(
      name: Collection.Name,
      metadata: Collection.Metadata,
      copy: Collection.Copy
  ): Either[Problems, Collection.Id] =
    lookup(name)
      .flatMap(_.add(PluginCollections.metadata(metadata), PluginCollections.file(copy)))
      .map(Collection.Id.lift.carried(_))

  def replace(name: Collection.Name, id: Collection.Id, copy: Collection.Copy): Either[Problems, Unit] =
    lookup(name).flatMap(_.replace(SourceCollection.Id.lift.carried(id), PluginCollections.file(copy)))

  def update(
      name: Collection.Name,
      id: Collection.Id,
      metadata: Collection.Metadata
  ): Either[Problems, Vector[Collection.Change]] =
    lookup(name)
      .flatMap(_.update(SourceCollection.Id.lift.carried(id), PluginCollections.metadata(metadata)))
      .map(
        _.map(change =>
          Collection.Change(
            Collection.Text.lift.carried(change.name),
            Collection.Text.lift.carried(change.before),
            Collection.Text.lift.carried(change.after)
          )
        )
      )

  def preview(
      name: Collection.Name,
      id: Collection.Id,
      metadata: Collection.Metadata
  ): Either[Problems, Vector[Collection.Change]] =
    lookup(name)
      .flatMap(_.preview(SourceCollection.Id.lift.carried(id), PluginCollections.metadata(metadata)))
      .map(
        _.map(change =>
          Collection.Change(
            name = Collection.Text.lift.carried(change.name),
            before = Collection.Text.lift.carried(change.before),
            after = Collection.Text.lift.carried(change.after)
          )
        )
      )

  def updateAll(
      name: Collection.Name,
      proposed: Vector[Collection.Proposed],
      mode: Collection.Mode
  ): Either[Problems, Vector[Collection.Updated]] =
    lookup(name)
      .flatMap(
        _.updateAll(
          proposed.map(entry =>
            SourceCollection
              .Proposed(SourceCollection.Id.lift.carried(entry.id), PluginCollections.metadata(entry.metadata))
          ),
          if mode == Collection.Mode.Apply then SourceCollection.Mode.Apply else SourceCollection.Mode.Preview
        )
      )
      .map(
        _.map(entry =>
          Collection.Updated(
            Collection.Id.lift.carried(entry.id),
            entry.changes.map(
              _.map(change =>
                Collection.Change(
                  name = Collection.Text.lift.carried(change.name),
                  before = Collection.Text.lift.carried(change.before),
                  after = Collection.Text.lift.carried(change.after)
                )
              )
            )
          )
        )
      )

  def set(name: Collection.Name, id: Collection.Id, fields: Vector[Collection.Field]): Either[Problems, Unit] =
    lookup(name).flatMap(
      _.set(
        SourceCollection.Id.lift.carried(id),
        fields.map(field =>
          SourceCollection.Field(
            SourceCollection.Name.lift.carried(field.name),
            SourceCollection.Value.lift.carried(field.value)
          )
        )
      )
    )

  private def lookup(name: Collection.Name): Either[Problems, CollectionCall] =
    val id = Registry.Id.lift.carried(name)
    plugins.current.collections
      .find(_.id == id)
      .map(guarded.collection)
      .toRight(NonEmptyVector.one(Collection.Problem.Unregistered(name)))

object PluginCollections:
  private def item(item: SourceCollection.Item): Collection.Item = Collection.Item(
    Collection.Id.lift.carried(item.id),
    Collection.Metadata(
      title = item.metadata.title.map(Collection.Text.lift.carried(_)),
      authors = item.metadata.authors.map(Collection.Text.lift.carried(_)),
      published = item.metadata.published.map(Collection.Text.lift.carried(_)),
      publisher = item.metadata.publisher.map(Collection.Text.lift.carried(_)),
      description = item.metadata.description.map(Collection.Text.lift.carried(_)),
      tags = item.metadata.tags.map(Collection.Text.lift.carried(_)),
      identifiers = item.metadata.identifiers.map((name, value) =>
        Collection.Text.lift.carried(name) -> Collection.Text.lift.carried(value)
      )
    ),
    item.formats.map(Upload.Extension.lift.carried(_)),
    item.files.map(file =>
      Collection.File(
        Collection.Text.lift.carried(file.name),
        file.format.map(Collection.Text.lift.carried(_)),
        file.bytes.map(Collection.Size.lift.carried(_))
      )
    ),
    if item.access == SourceCollection.Access.LendingOnly then Collection.Access.LendingOnly else Collection.Access.Open
  )

  private def metadata(metadata: Collection.Metadata): SourceCollection.Metadata = SourceCollection.Metadata(
    metadata.title.map(SourceFetcher.Work.Title.lift.carried(_)),
    metadata.authors.map(SourceFetcher.Work.Author.lift.carried(_)),
    published = metadata.published.map(SourceCollection.Value.lift.carried(_)),
    publisher = metadata.publisher.map(SourceCollection.Value.lift.carried(_)),
    metadata.description.map(SourceCollection.Description.lift.carried(_)),
    metadata.tags.map(SourceCollection.Value.lift.carried(_)),
    metadata.identifiers.map((name, value) =>
      SourceCollection.Name.lift.carried(name) -> SourceCollection.Value.lift.carried(value)
    )
  )

  private def file(copy: Collection.Copy): SourceFetcher.File = SourceFetcher.File(
    SourceFetcher.File.Source.lift.carried(copy.provenance),
    copy.url.map(SourceFetcher.File.Url.lift.carried(_)),
    SourceFetcher.File.Bytes.of(Text.bytes(Upload.Bytes.vector(copy.upload.bytes))),
    SourceFetcher.File.Extension.lift.carried(copy.upload.name.extension),
    None
  )
