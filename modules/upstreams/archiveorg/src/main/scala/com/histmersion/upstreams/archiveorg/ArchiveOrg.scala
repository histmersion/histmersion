package com.histmersion.upstreams.archiveorg

import com.histmersion.plugin.api.{Http, Plugin}
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

final class ArchiveOrg(base: ArchiveOrg.Base, smallest: ArchiveOrg.Size, http: Http):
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
    URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20")
