package com.histmersion.domain.library.citations.stored

import com.histmersion.domain.library.citations.Contradiction
import com.histmersion.domain.library.sources.Source
import com.histmersion.domain.library.sources.stored.SourceRow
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
):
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

object ContradictionRow:
  type Columns = (
      (SourceRow.Key, Source.Title, Option[SourceRow.Published], String),
      (Option[String], Option[KindWord], Option[SourceRow.Key], Option[Source.Title]),
      (Option[SourceRow.Published], Option[String])
  )

  def fromTuple(tuple: Columns): ContradictionRow =
    ContradictionRow(
      key = tuple._1._1,
      title = tuple._1._2,
      year = tuple._1._3,
      status = tuple._1._4,
      direction = tuple._2._1,
      kind = tuple._2._2,
      otherKey = tuple._2._3,
      otherTitle = tuple._2._4,
      otherYear = tuple._3._1,
      otherStatus = tuple._3._2
    )
