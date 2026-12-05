package com.histmersion.domain.library.citations.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Cited
import com.histmersion.domain.library.sources.Source
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Schema

final case class CitedRow(key: SourceRow.Key, title: Source.Title, year: Option[SourceRow.Published], status: String)
    derives DbCodec:
  def cited: Either[Schema.Column, Cited] = CitedRow.cited(key, title, year, status)

object CitedRow:
  def cited(
      key: SourceRow.Key,
      title: Source.Title,
      year: Option[SourceRow.Published],
      status: String
  ): Either[Schema.Column, Cited] =
    for
      citekey <- Citekey.lift.parsed(key).left.map(_ => Schema.Column("citekey"))
      published <- year.fold[Either[Schema.Column, Option[Year]]](Right(None))(written =>
        Year.lift.parsed(written).map(Some(_)).left.map(_ => Schema.Column("year"))
      )
      standing <- SourceRow.status(status).toRight(Schema.Column("status"))
    yield Cited(citekey = citekey, title = title, year = published, status = standing)
