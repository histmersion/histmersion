package com.histmersion
package upstreams.archiveorg

import plugin.api.{Http, Json, Plugin, SourceCollection, SourceFetcher}

final case class Edition(item: Item, metadata: SourceCollection.Metadata, files: Vector[SourceCollection.File]):
  def collection: SourceCollection.Item = SourceCollection.Item(
    SourceCollection.Id.of(item.identifier.plain),
    metadata,
    item.files.map(file => SourceFetcher.File.Extension.of(file.extension.plain)).distinct,
    SourceCollection.HasCover(literal = false),
    files,
    if item.access == Item.Access.LendingOnly then SourceCollection.Access.LendingOnly else SourceCollection.Access.Open
  )

object Edition:
  def listed(identifier: Item.Identifier, fields: Json.Fields): Edition =
    val creators =
      fields("creator").toVector.flatMap(value => value.asArray.fold(value.asString.toVector)(_.flatMap(_.asString)))
    Edition(
      Item(identifier, Item.Access.Open, Vector.empty),
      SourceCollection.Metadata(
        fields("title").flatMap(_.asString).map(SourceFetcher.Work.Title.of),
        creators.distinct.map(SourceFetcher.Work.Author.of),
        published = fields("year").flatMap(_.asString).map(SourceCollection.Value.of),
        publisher = None,
        description = None,
        tags = Vector.empty,
        identifiers = Map.empty
      ),
      Vector.empty
    )

  def read(identifier: Item.Identifier, body: Http.Answer.Body): Either[Plugin.Failure, Edition] =
    for
      item <- Item.read(identifier, body)
      json <- Json.parse(body.plain)
      document <- json.asObject.toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
      metadata <- document("metadata").flatMap(_.asObject).toRight(Plugin.Failure.NotFound)
    yield
      def text(name: String): Option[String] = metadata(name).flatMap(_.asString).map(_.trim).filter(_.nonEmpty)
      val authors = metadata("creator").toVector.flatMap { value =>
        value.asArray.fold(value.asString.toVector)(_.flatMap(_.asString))
      }
      val files = document("files").flatMap(_.asArray).toVector.flatten.flatMap { entry =>
        entry.asObject.flatMap { fields =>
          fields("name").flatMap(_.asString).filter(name => item.files.exists(_.name.plain == name)).map { name =>
            SourceCollection.File(
              SourceCollection.Name.of(name),
              fields("format").flatMap(_.asString).map(SourceCollection.Value.of),
              fields("size")
                .flatMap(value => value.asLong.orElse(value.asString.flatMap(_.toLongOption)))
                .filter(_ >= 0L)
                .map(SourceCollection.Size.of)
            )
          }
        }
      }
      Edition(
        item,
        SourceCollection.Metadata(
          text("title").map(SourceFetcher.Work.Title.of),
          authors.distinct.filterNot(_.startsWith("http")).map(SourceFetcher.Work.Author.of),
          published = text("year").orElse(text("date")).map(SourceCollection.Value.of),
          publisher = text("publisher").map(SourceCollection.Value.of),
          text("description")
            .map(_.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim.take(500))
            .map(SourceCollection.Description.of),
          Vector.empty,
          Map.empty
        ),
        files
      )
