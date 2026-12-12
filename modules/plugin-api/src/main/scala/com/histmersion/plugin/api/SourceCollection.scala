package com.histmersion
package plugin.api

import scala.language.experimental.safe
trait SourceCollection:
  def options: SourceCollection.Options
  def reach: Either[Plugin.Failure, Unit]
  def search(query: SourceCollection.Query): Either[Plugin.Failure, Vector[SourceCollection.Item]]
  def item(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceCollection.Item]]
  def original(
      id: SourceCollection.Id,
      format: Option[SourceFetcher.File.Extension]
  ): Either[Plugin.Failure, SourceFetcher.File]
  def cover(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceFetcher.File]]

  def add(metadata: SourceCollection.Metadata, file: SourceFetcher.File): Either[Plugin.Failure, SourceCollection.Id]

  def replace(id: SourceCollection.Id, file: SourceFetcher.File): Either[Plugin.Failure, Unit]

  def update(
      id: SourceCollection.Id,
      metadata: SourceCollection.Metadata
  ): Either[Plugin.Failure, Vector[SourceCollection.Change]]

  def preview(
      id: SourceCollection.Id,
      metadata: SourceCollection.Metadata
  ): Either[Plugin.Failure, Vector[SourceCollection.Change]] =
    item(id).flatMap {
      case None                                          => Left(Plugin.Failure.NotFound)
      case Some(current) if current.metadata == metadata => Right(Vector.empty)
      case Some(_) => Left(Plugin.Failure.Refused(Plugin.Failure.Reason("preview unsupported")))
    }

  def updateAll(
      proposed: Vector[SourceCollection.Proposed],
      mode: SourceCollection.Mode
  ): Either[Plugin.Failure, Vector[SourceCollection.Updated]] =
    Right(proposed.map { entry =>
      SourceCollection.Updated(
        entry.id,
        if mode == SourceCollection.Mode.Apply then update(entry.id, entry.metadata)
        else preview(entry.id, entry.metadata)
      )
    })

  def set(id: SourceCollection.Id, fields: Vector[SourceCollection.Field]): Either[Plugin.Failure, Unit]

object SourceCollection:
  type Id = Id.T
  object Id extends Plugin.Value[String]

  type Title = Title.T
  object Title extends Plugin.Value[String]

  type Description = Description.T
  object Description extends Plugin.Value[String]

  type Text = Text.T
  object Text extends Plugin.Value[String]

  type Limit = Limit.T
  object Limit extends Plugin.Value[Int]

  type Name = Name.T
  object Name extends Plugin.Value[String]

  type Value = Value.T
  object Value extends Plugin.Value[String]

  enum Capability derives CanEqual:
    case Read, Add, Replace, Update, Set

  final case class Options(title: Title, description: Description, capabilities: Set[Capability]) derives CanEqual

  final case class Query(text: Option[Text], limit: Option[Limit]) derives CanEqual

  final case class Metadata(
      title: Option[SourceFetcher.Work.Title],
      authors: Vector[SourceFetcher.Work.Author],
      published: Option[Value],
      publisher: Option[Value],
      description: Option[Description],
      tags: Vector[Value],
      identifiers: Map[Name, Value]
  ) derives CanEqual

  final case class Item(
      id: Id,
      metadata: Metadata,
      formats: Vector[SourceFetcher.File.Extension],
      hasCover: HasCover,
      files: Vector[File] = Vector.empty,
      access: Access = Access.Open
  ) derives CanEqual

  enum Access derives CanEqual:
    case Open, LendingOnly

  final case class File(name: Name, format: Option[Value], bytes: Option[Size]) derives CanEqual

  type Size = Size.T
  object Size extends Plugin.Value[Long]

  type HasCover = HasCover.T
  object HasCover extends Plugin.Value[Boolean]

  final case class Field(name: Name, value: Value) derives CanEqual

  final case class Change(name: Name, before: Value, after: Value) derives CanEqual

  enum Mode derives CanEqual:
    case Preview, Apply

  final case class Proposed(id: Id, metadata: Metadata) derives CanEqual
  final case class Updated(id: Id, changes: Either[Plugin.Failure, Vector[Change]]) derives CanEqual
