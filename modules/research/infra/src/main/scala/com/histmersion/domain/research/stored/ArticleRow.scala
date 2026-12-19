package com.histmersion.domain.research.stored

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.Period
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.research.articles.{Article, Slug}
import com.histmersion.kernel.boundary.db.PeriodDb
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.identity.{Origin, Record}
import com.histmersion.util.nonempty.NonEmptyVector

final private[research] case class ArticleRow(
    slug: Slug,
    uid: Id[Record],
    title: Article.Title,
    kind: Article.Kind.Word,
    body: Article.Body,
    summary: Option[Article.Summary],
    tags: Vector[Article.Tag],
    regions: Vector[Article.Region],
    period: Option[String],
    filter: Option[String],
    reasons: String,
    creator: String,
    origin: Id[Origin],
    created: Option[Article.Time],
    updated: Article.Time
):
  def article: Either[ArticleRow.Malformed, Article] =
    for
      classified <- Article.Kind.of(kind).toRight(ArticleRow.Malformed.Kind)
      span <- period.fold[Either[ArticleRow.Malformed, Option[Period]]](Right(None))(value =>
        ArticleRow.span(value).map(Some(_))
      )
      selection <- filter.fold[Either[ArticleRow.Malformed, Option[Article.Filter]]](Right(None))(value =>
        CoverageStored.filter(value).map(Some(_)).toRight(ArticleRow.Malformed.Filter)
      )
      explained <- CoverageStored.reasons(reasons).toRight(ArticleRow.Malformed.Reasons)
      by <- StoredCreator.read(creator).toRight(ArticleRow.Malformed.Creator)
    yield Article(
      slug = slug,
      uid = uid,
      title = title,
      kind = classified,
      body = body,
      summary = summary,
      tags = tags,
      regions = regions,
      period = span,
      filter = selection,
      reasons = explained,
      creator = by,
      origin = origin,
      created = created,
      updated = updated
    )

private[research] object ArticleRow:
  type Tuple = (
      (Slug, Id[Record], Article.Title, Article.Kind.Word),
      (Article.Body, Option[Article.Summary], Vector[Article.Tag], Vector[Article.Region]),
      (Option[String], Option[String], String, String),
      (Id[Origin], Option[Article.Time], Article.Time)
  )

  def fromTuple(tuple: Tuple): ArticleRow =
    ArticleRow(
      slug = tuple._1._1,
      uid = tuple._1._2,
      title = tuple._1._3,
      kind = tuple._1._4,
      body = tuple._2._1,
      summary = tuple._2._2,
      tags = tuple._2._3,
      regions = tuple._2._4,
      period = tuple._3._1,
      filter = tuple._3._2,
      reasons = tuple._3._3,
      creator = tuple._3._4,
      origin = tuple._4._1,
      created = tuple._4._2,
      updated = tuple._4._3
    )

  enum Malformed derives CanEqual:
    case Kind, Period, UncorrectedPeriod, Filter, Reasons, Creator

    def column: Schema.Column = this match
      case Kind                       => Schema.Column("kind")
      case Period | UncorrectedPeriod => Schema.Column("period")
      case Filter                     => Schema.Column("coverage_filter")
      case Reasons                    => Schema.Column("coverage_reasons")
      case Creator                    => Schema.Column("creator")

    def problem(table: Schema.Table): Problem = this match
      case UncorrectedPeriod                          => DatabaseProblem.UncorrectedSpan(table = table, column = column)
      case Kind | Period | Filter | Reasons | Creator => DatabaseProblem.Unreadable(table = table, column = column)

  def span(text: String): Either[Malformed, Period] =
    PeriodDb
      .period(text)
      .toRight(if PeriodDb.outsideHistory(text) then Malformed.UncorrectedPeriod else Malformed.Period)

  def word(kind: Article.Kind): Article.Kind.Word = Article.Kind.word(kind)

  def word(kind: Article.Link.Kind): String = kind match
    case Article.Link.Kind.Article => "article"
    case Article.Link.Kind.Source  => "source"

  def links(rows: Vector[(Slug, String, Article.Target)]): Either[Problems, Vector[Article.Link]] =
    val kinds = Map(
      word(Article.Link.Kind.Article) -> Article.Link.Kind.Article,
      word(Article.Link.Kind.Source) -> Article.Link.Kind.Source
    )
    val read = rows.map((from, kind, target) => kinds.get(kind).map(known => Article.Link(from, known, target)))
    val refused: Vector[Problem] = read.collect { case None =>
      DatabaseProblem.Unreadable(table = Schema.Table("article_links"), column = Schema.Column("target_kind"))
    }
    NonEmptyVector.from(refused).toLeft(read.flatten)

  def selected: Frag =
    sql"""SELECT slug, uid, title, kind, body, summary, tags, regions, period::text, coverage_filter::text,
                 coverage_reasons::text, creator::text, origin, created_at, updated_at FROM articles"""

  def decoded(read: Vector[Either[Malformed, Article]]): Either[Problems, Vector[Article]] =
    val refused: Vector[Problem] = read.collect { case Left(malformed) => malformed.problem(Schema.Table("articles")) }
    NonEmptyVector.from(refused).toLeft(read.collect { case Right(article) => article })
