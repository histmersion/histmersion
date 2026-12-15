package com.histmersion
package api.library.sources

import api.library.Citekey
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Renamed(
    oldCitekey: Citekey,
    newCitekey: Citekey,
    source: Source.Detail,
    counts: Renamed.Counts,
    calibreId: Option[Source.CalibreId]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Renamed:
  type Rows = Rows.T
  object Rows extends Newtype[Int, Pure]

  type Table = Table.T
  object Table extends Newtype[String, Pure]

  type Article = Article.T
  object Article extends Newtype[String, Pure]

  final case class Column(table: Table, rows: Rows) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Counts(
      findings: Rows,
      articles: Vector[Article],
      sources: Vector[Citekey],
      links: Rows,
      columns: Vector[Column],
      edgesPromoted: Rows
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
