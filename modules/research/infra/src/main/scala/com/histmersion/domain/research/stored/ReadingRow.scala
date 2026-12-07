package com.histmersion.domain.research.stored

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.kernel.time.Period
import com.histmersion.domain.research.articles.{Article, Slug}
import com.histmersion.kernel.boundary.db.PeriodDb
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.identity.Record
import com.histmersion.util.nonempty.NonEmptyVector

final private[research] case class ReadingRow(
    slug: Slug,
    uid: Id[Record],
    title: Article.Title,
    period: Option[String]
):
  def entry: Either[ArticleRow.Malformed, Article.Entry] =
    period
      .fold[Either[ArticleRow.Malformed, Option[Period]]](Right(None))(text =>
        PeriodDb.period(text).map(Some(_)).toRight(ArticleRow.Malformed.Period)
      )
      .map(span => Article.Entry(slug, uid, title, span))

private[research] object ReadingRow:
  type Tuple = (Slug, Id[Record], Article.Title, Option[String])

  def fromTuple(tuple: Tuple): ReadingRow =
    ReadingRow(slug = tuple._1, uid = tuple._2, title = tuple._3, period = tuple._4)

  def decoded(rows: Vector[ReadingRow]): Either[Problems, Vector[Article.Entry]] =
    val read = rows.map(_.entry)
    val refused: Vector[Problem] = read.collect { case Left(malformed) =>
      DatabaseProblem.Unreadable(table = Schema.Table("articles"), column = malformed.column)
    }
    NonEmptyVector.from(refused).toLeft(read.collect { case Right(entry) => entry })
