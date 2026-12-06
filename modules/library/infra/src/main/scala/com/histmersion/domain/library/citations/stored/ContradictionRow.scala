package com.histmersion.domain.library.citations.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.library.citations.Contradiction
import com.histmersion.domain.library.sources.Source
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Schema

final case class ContradictionRow(
    key: SourceRow.Key,
    title: Source.Title,
    year: Option[SourceRow.Published],
    status: String,
    direction: Option[String],
    kind: Option[KindWord],
    otherKey: Option[SourceRow.Key],
    otherTitle: Option[Source.Title],
    otherYear: Option[SourceRow.Published],
    otherStatus: Option[String]
) derives DbCodec:
  def contradiction: Either[Schema.Column, Contradiction] =
    for
      cited <- CitedRow.cited(key, title, year, status)
      side <- direction.fold[Either[Schema.Column, Option[Contradiction.Side]]](Right(None))(word => sided(word))
    yield Contradiction(cited = cited, side = side)

  private def sided(word: String): Either[Schema.Column, Option[Contradiction.Side]] =
    for
      way <- NeighborRow.direction(word).toRight(Schema.Column("direction"))
      sort <- kind.flatMap(_.kind).toRight(Schema.Column("kind"))
      key <- otherKey.toRight(Schema.Column("citekey"))
      named <- otherTitle.toRight(Schema.Column("title"))
      standing <- otherStatus.toRight(Schema.Column("status"))
      other <- CitedRow.cited(key, named, otherYear, standing)
    yield Some(Contradiction.Side(direction = way, kind = sort, other = other))
