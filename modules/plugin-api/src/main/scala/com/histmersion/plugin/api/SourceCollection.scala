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

  final case class Item(id: Id, metadata: Metadata, formats: Vector[SourceFetcher.File.Extension], hasCover: HasCover)
      derives CanEqual

  type HasCover = HasCover.T
  object HasCover extends Plugin.Value[Boolean]

  final case class Field(name: Name, value: Value) derives CanEqual

  final case class Change(name: Name, before: Value, after: Value) derives CanEqual
