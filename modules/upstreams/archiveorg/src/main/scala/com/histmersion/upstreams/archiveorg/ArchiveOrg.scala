package com.histmersion
package upstreams.archiveorg

import plugin.api.{Http, Plugin}
import plugin.api.{Json, SourceCollection, Text}

import scala.language.experimental.captureChecking

final class ArchiveOrg(base: ArchiveOrg.Base, smallest: ArchiveOrg.Size, http: Http^):
  def record(identifier: Item.Identifier): Either[Plugin.Failure, Edition] =
    http
      .get(Http.Url.of(s"${base.root}/metadata/${identifier.plain}"), Vector.empty)
      .flatMap(answer => Edition.read(identifier, answer.body))

  def search(query: SourceCollection.Query): Either[Plugin.Failure, Vector[Edition]] =
    val text = query.text.fold("")(_.plain.trim)
    val limit = query.limit.fold(8)(_.plain)
    if text.isEmpty then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("query")))
    else if limit <= 0 then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("limit")))
    else
      val url = Http.Url.of(
        s"${base.root}/advancedsearch.php?q=${Text.form(s"($text) AND mediatype:texts")}&fl%5B%5D=identifier&rows=$limit&output=json&sort%5B%5D=downloads+desc"
      )
      for
        answer <- http.get(url, Vector.empty)
        json <- Json.parse(answer.body.plain)
        docs <- json.asObject
          .flatMap(_("response"))
          .flatMap(_.asObject)
          .flatMap(_("docs"))
          .flatMap(_.asArray)
          .toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
        records <- docs.take(limit).foldLeft[Either[Plugin.Failure, Vector[Edition]]](Right(Vector.empty)) {
          (found, doc) =>
            for
              previous <- found
              fields <- doc.asObject.toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
              id <- fields("identifier")
                .flatMap(_.asString)
                .toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
              identifier = Item.Identifier.of(id)
              next = record(identifier).getOrElse(Edition.listed(identifier, fields))
            yield previous :+ next
        }
      yield records

  def item(identifier: Item.Identifier): Either[Plugin.Failure, Item] =
    http
      .get(Http.Url.of(s"${base.root}/metadata/${identifier.plain}"), Vector.empty)
      .flatMap(answer => Item.read(identifier, answer.body))

  def download(identifier: Item.Identifier, file: Item.File): Either[Plugin.Failure, ArchiveOrg.Download] =
    val url = Http.Url.of(s"${base.root}/download/${identifier.plain}/${ArchiveOrg.pathSegment(file.name.plain)}")
    http.get(url, Vector.empty).flatMap { answer =>
      if answer.body.plain.length < smallest.plain then Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
      else Right(ArchiveOrg.Download(url, answer.body))
    }

object ArchiveOrg:
  type Base = Base.T
  object Base extends Plugin.Value[String]:
    extension (base: Base) private[ArchiveOrg] def root: String = base.plain.stripSuffix("/")

  type Size = Size.T
  object Size extends Plugin.Value[Long]

  final case class Download(url: Http.Url, body: Http.Answer.Body)

  private def pathSegment(name: String): String =
    Text.form(name).replace("+", "%20")
