package com.histmersion
package plugins.fetchers

import plugin.api.{Plugin, SourceCollection, SourceFetcher}
import upstreams.archiveorg.{ArchiveOrg, Item}

import scala.language.experimental.captureChecking

final class ArchiveOrgCollection(archive: ArchiveOrg^) extends SourceCollection:
  def options: SourceCollection.Options = SourceCollection.Options(
    SourceCollection.Title("archive.org"),
    SourceCollection.Description("archive.org's public texts (lending-only items are refused)"),
    Set(SourceCollection.Capability.Read)
  )

  def reach: Either[Plugin.Failure, Unit] = Right(())

  def search(query: SourceCollection.Query): Either[Plugin.Failure, Vector[SourceCollection.Item]] =
    archive.search(query).map(_.map(_.collection))

  def item(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceCollection.Item]] =
    identifier(id).flatMap(archive.record).map(record => Some(record.collection)) match
      case Left(Plugin.Failure.NotFound) => Right(None)
      case answer                        => answer

  def original(
      id: SourceCollection.Id,
      format: Option[SourceFetcher.File.Extension]
  ): Either[Plugin.Failure, SourceFetcher.File] =
    for
      key <- identifier(id)
      record <- archive.record(key)
      _ <- Either.cond(
        record.item.access == Item.Access.Open,
        (),
        Plugin.Failure.Refused(Plugin.Failure.Reason("lending-only"))
      )
      file <- record.item
        .preferred(format.map(wanted => Item.File.Extension.of(wanted.plain)))
        .toRight(Plugin.Failure.NotFound)
      download <- archive.download(key, file)
    yield SourceFetcher.File(
      SourceFetcher.File.Source("archive_org"),
      Some(SourceFetcher.File.Url.of(download.url.plain)),
      SourceFetcher.File.Bytes.of(download.body.plain),
      SourceFetcher.File.Extension.of(file.extension.plain),
      None
    )

  def cover(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceFetcher.File]] = Right(None)

  def add(metadata: SourceCollection.Metadata, file: SourceFetcher.File): Either[Plugin.Failure, SourceCollection.Id] =
    Left(ArchiveOrgCollection.readOnly)
  def replace(id: SourceCollection.Id, file: SourceFetcher.File): Either[Plugin.Failure, Unit] = Left(
    ArchiveOrgCollection.readOnly
  )
  def update(
      id: SourceCollection.Id,
      metadata: SourceCollection.Metadata
  ): Either[Plugin.Failure, Vector[SourceCollection.Change]] = Left(ArchiveOrgCollection.readOnly)
  def set(id: SourceCollection.Id, fields: Vector[SourceCollection.Field]): Either[Plugin.Failure, Unit] = Left(
    ArchiveOrgCollection.readOnly
  )

  private def identifier(id: SourceCollection.Id): Either[Plugin.Failure, Item.Identifier] =
    val written = id.plain.trim
    val text = written
      .split("/details/", 2)
      .lastOption
      .fold(written)(identity)
      .takeWhile(character => character != '/' && character != '?' && character != '#')
    Either.cond(
      text.matches("[A-Za-z0-9][A-Za-z0-9_.-]*"),
      Item.Identifier.of(text),
      Plugin.Failure.Invalid(Plugin.Failure.Field("id"))
    )

object ArchiveOrgCollection:
  private def readOnly: Plugin.Failure = Plugin.Failure.Refused(Plugin.Failure.Reason("read-only"))
