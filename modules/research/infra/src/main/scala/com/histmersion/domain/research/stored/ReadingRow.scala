package com.histmersion
package domain.research.stored

import domain.kernel.entity.Id
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.time.Period
import domain.research.articles.{Article, Slug}
import util.database.Schema
import util.identity.Record
import util.nonempty.NonEmptyVector

final private[research] case class ReadingRow(
    slug: Slug,
    uid: Id[Record],
    title: Article.Title,
    period: Option[String]
):
  def entry: Either[ArticleRow.Malformed, Article.Entry] =
    period
      .fold[Either[ArticleRow.Malformed, Option[Period]]](Right(None))(text => ArticleRow.span(text).map(Some(_)))
      .map(span => Article.Entry(slug, uid, title, span))

private[research] object ReadingRow:
  type Tuple = (Slug, Id[Record], Article.Title, Option[String])

  def fromTuple(tuple: Tuple): ReadingRow =
    ReadingRow(slug = tuple._1, uid = tuple._2, title = tuple._3, period = tuple._4)

  def decoded(rows: Vector[ReadingRow]): Either[Problems, Vector[Article.Entry]] =
    val read = rows.map(_.entry)
    val refused: Vector[Problem] = read.collect { case Left(malformed) => malformed.problem(Schema.Table("articles")) }
    NonEmptyVector.from(refused).toLeft(read.collect { case Right(entry) => entry })
