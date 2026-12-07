package com.histmersion.domain.research.stored

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.Period
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.research.articles.{Article, Slug}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.PeriodDb
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.identity.{Origin, Record}
import com.histmersion.util.nonempty.NonEmptyVector
import java.util.Locale

final private[research] case class ArticleRow(
    slug: Slug,
    uid: Id[Record],
    title: Article.Title,
    kind: String,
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
) derives DbCodec:
  def article: Either[ArticleRow.Malformed, Article] =
    for
      classified <- ArticleRow.kind(kind).toRight(ArticleRow.Malformed.Kind)
      span <- period.fold[Either[ArticleRow.Malformed, Option[Period]]](Right(None))(value =>
        PeriodDb.period(value).map(Some(_)).toRight(ArticleRow.Malformed.Period)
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
  enum Malformed derives CanEqual:
    case Kind, Period, Filter, Reasons, Creator

    def column: Schema.Column = this match
      case Kind    => Schema.Column("kind")
      case Period  => Schema.Column("period")
      case Filter  => Schema.Column("coverage_filter")
      case Reasons => Schema.Column("coverage_reasons")
      case Creator => Schema.Column("creator")

  def kind(value: String): Option[Article.Kind] = Article.Kind.values.find(word(_) == value)

  def word(kind: Article.Kind): String = kind.toString.toLowerCase(Locale.ROOT)

  def selected: Frag =
    sql"""SELECT slug, uid, title, kind, body, summary, tags, regions, period::text, coverage_filter::text,
                 coverage_reasons::text, creator::text, origin, created_at, updated_at FROM articles"""

  def decoded(read: Vector[Either[Malformed, Article]]): Either[Problems, Vector[Article]] =
    val refused: Vector[Problem] = read.collect { case Left(malformed) =>
      DatabaseProblem.Unreadable(table = Schema.Table("articles"), column = malformed.column)
    }
    NonEmptyVector.from(refused).toLeft(read.collect { case Right(article) => article })
