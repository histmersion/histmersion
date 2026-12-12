package com.histmersion.fixtures.testkitprobe

import com.histmersion.plugin.api.{Plugin, SourceCollection, SourceFetcher}
import java.util.concurrent.atomic.AtomicReference

final class CollectionProbe(writable: Boolean) extends SourceCollection:
  private val record = AtomicReference(CollectionProbe.seed)
  private val content = AtomicReference(CollectionProbe.file)

  def options: SourceCollection.Options =
    SourceCollection.Options(
      SourceCollection.Title("Crafted collection"),
      SourceCollection.Description("In-memory test data"),
      if writable then SourceCollection.Capability.values.toSet else Set(SourceCollection.Capability.Read)
    )

  def reach: Either[Plugin.Failure, Unit] = Right(())

  def search(query: SourceCollection.Query): Either[Plugin.Failure, Vector[SourceCollection.Item]] =
    val found = Vector(record.get()).filter(item =>
      query.text.forall(text => item.metadata.title.exists(_.plain.contains(text.plain)))
    )
    Right(query.limit.fold(found)(limit => found.take(limit.plain)))

  def item(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceCollection.Item]] =
    if id == SourceCollection.Id("throw") then throw IllegalStateException("collection broke")
    else if id == SourceCollection.Id("unlinked") then throw NoClassDefFoundError("collection/Gone")
    else Right(Option.when(id == record.get().id)(record.get()))

  def original(
      id: SourceCollection.Id,
      format: Option[SourceFetcher.File.Extension]
  ): Either[Plugin.Failure, SourceFetcher.File] =
    item(id).flatMap(
      _.filter(_ => format.forall(_ == content.get().extension))
        .map(_ => content.get())
        .toRight(Plugin.Failure.NotFound)
    )

  def cover(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceFetcher.File]] = item(id).map(_ => None)

  def add(metadata: SourceCollection.Metadata, file: SourceFetcher.File): Either[Plugin.Failure, SourceCollection.Id] =
    val id = SourceCollection.Id("added")
    record.set(SourceCollection.Item(id, metadata, Vector(file.extension), SourceCollection.HasCover(literal = false)))
    content.set(file)
    Right(id)

  def replace(id: SourceCollection.Id, file: SourceFetcher.File): Either[Plugin.Failure, Unit] =
    item(id).flatMap(_.toRight(Plugin.Failure.NotFound)).map { current =>
      content.set(file)
      record.set(
        SourceCollection.Item(id, current.metadata, Vector(file.extension), SourceCollection.HasCover(literal = false))
      )
    }

  def update(
      id: SourceCollection.Id,
      metadata: SourceCollection.Metadata
  ): Either[Plugin.Failure, Vector[SourceCollection.Change]] =
    item(id).flatMap(_.toRight(Plugin.Failure.NotFound)).map { current =>
      record.set(SourceCollection.Item(id, metadata, current.formats, current.hasCover))
      Vector(
        SourceCollection.Change(
          SourceCollection.Name("title"),
          before = SourceCollection.Value.of(current.metadata.title.fold("")(_.plain)),
          after = SourceCollection.Value.of(metadata.title.fold("")(_.plain))
        )
      )
    }

  def set(id: SourceCollection.Id, fields: Vector[SourceCollection.Field]): Either[Plugin.Failure, Unit] =
    item(id).flatMap(_.toRight(Plugin.Failure.NotFound)).map { current =>
      val metadata = current.metadata
      val title = fields
        .find(_.name == SourceCollection.Name("title"))
        .map(field => SourceFetcher.Work.Title.of(field.value.plain))
        .orElse(metadata.title)
      record.set(
        SourceCollection.Item(
          id,
          SourceCollection.Metadata(
            title,
            metadata.authors,
            published = metadata.published,
            publisher = metadata.publisher,
            metadata.description,
            metadata.tags,
            metadata.identifiers
          ),
          current.formats,
          current.hasCover
        )
      )
    }

object CollectionProbe:
  private def seed: SourceCollection.Item = SourceCollection.Item(
    SourceCollection.Id("1"),
    SourceCollection.Metadata(
      Some(SourceFetcher.Work.Title("A crafted book")),
      Vector(SourceFetcher.Work.Author("Example Author")),
      published = None,
      publisher = None,
      description = None,
      tags = Vector.empty,
      identifiers = Map.empty
    ),
    Vector(SourceFetcher.File.Extension("epub")),
    SourceCollection.HasCover(literal = false)
  )

  private def file: SourceFetcher.File = SourceFetcher.File(
    SourceFetcher.File.Source("probe"),
    None,
    SourceFetcher.File.Bytes.of(IArray[Byte](1, 2, 3)),
    SourceFetcher.File.Extension("epub"),
    None
  )
