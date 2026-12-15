package com.histmersion
package api.research.resolve

import api.kernel.time.Year
import api.library.Citekey
import api.library.sources.Source as LibrarySource
import api.research.articles.{Article as ResearchArticle, Slug}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Resolution(
    id: Resolution.Id,
    source: Option[Resolution.Source],
    article: Option[Resolution.Article]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Resolution:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  final case class Source(
      citekey: Citekey,
      doi: Option[LibrarySource.Doi],
      authors: Vector[LibrarySource.Author],
      year: Option[Year],
      title: LibrarySource.Title,
      status: LibrarySource.Status
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Article(slug: Slug, title: ResearchArticle.Title) derives KindlingsJsonValueCodec, KindlingsSchema
