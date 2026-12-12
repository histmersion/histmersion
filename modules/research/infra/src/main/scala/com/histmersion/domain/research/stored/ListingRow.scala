package com.histmersion.domain.research.stored

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.kernel.time.Period
import com.histmersion.domain.research.articles.{Article, Listing, Slug}
import com.histmersion.kernel.boundary.db.PeriodDb
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.nonempty.NonEmptyVector

final private[research] case class ListingRow(
    slug: Slug,
    title: Article.Title,
    kind: Article.Kind.Word,
    summary: Option[Article.Summary],
    tags: Vector[Article.Tag],
    regions: Vector[Article.Region],
    period: Option[String],
    updated: Article.Time
):
  def row: Either[ArticleRow.Malformed, Listing.Row] =
    for
      classified <- Article.Kind.of(kind).toRight(ArticleRow.Malformed.Kind)
      span <- period.fold[Either[ArticleRow.Malformed, Option[Period]]](Right(None))(text =>
        PeriodDb.period(text).map(Some(_)).toRight(ArticleRow.Malformed.Period)
      )
    yield Listing.Row(
      slug = slug,
      title = title,
      kind = classified,
      summary = summary,
      tags = tags,
      regions = regions,
      period = span,
      updated = updated
    )

private[research] object ListingRow:
  type Tuple = (
      (Slug, Article.Title, Article.Kind.Word, Option[Article.Summary]),
      (Vector[Article.Tag], Vector[Article.Region], Option[String], Article.Time)
  )

  def fromTuple(tuple: Tuple): ListingRow =
    ListingRow(
      slug = tuple._1._1,
      title = tuple._1._2,
      kind = tuple._1._3,
      summary = tuple._1._4,
      tags = tuple._2._1,
      regions = tuple._2._2,
      period = tuple._2._3,
      updated = tuple._2._4
    )

  def selected: Frag =
    sql"SELECT a.slug, a.title, a.kind, a.summary, a.tags, a.regions, a.period::text, a.updated_at FROM articles a"

  def tallied(rows: Vector[(Article.Kind.Word, Listing.Count)]): Either[Problems, Vector[Listing.Tally]] =
    val read = rows.map((word, count) => Article.Kind.of(word).map(kind => Listing.Tally(kind, count)))
    val refused: Vector[Problem] = read.collect { case None =>
      DatabaseProblem.Unreadable(table = Schema.Table("articles"), column = ArticleRow.Malformed.Kind.column)
    }
    NonEmptyVector.from(refused).toLeft(Listing.Tally.ordered(read.flatten))

  def decoded(rows: Vector[ListingRow]): Either[Problems, Vector[Listing.Row]] =
    val read = rows.map(_.row)
    val refused: Vector[Problem] = read.collect { case Left(malformed) =>
      DatabaseProblem.Unreadable(table = Schema.Table("articles"), column = malformed.column)
    }
    NonEmptyVector.from(refused).toLeft(read.collect { case Right(row) => row })
