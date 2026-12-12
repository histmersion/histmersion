package com.histmersion.domain.research.stored

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.research.articles.{Article, Slug}
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector

private[research] object VersionRow:
  type Tuple =
    ((Article.Version.Id, Slug, Article.Body, Option[Article.Summary]), (Article.Time, String, Article.Time))

  def selected: Frag =
    sql"SELECT id, slug, body, summary, updated_at, creator::text, created_at FROM article_versions"

  def decoded(rows: Vector[Tuple]): Either[Problems, Vector[Article.Version.Saved]] =
    val read = rows.map { case ((id, slug, body, summary), (updated, creator, replaced)) =>
      StoredCreator
        .read(creator)
        .map(by =>
          Article.Version.Saved(
            id = id,
            version = Article.Version(
              slug = slug,
              body = body,
              summary = summary,
              updated = updated,
              creator = by,
              replaced = replaced
            )
          )
        )
        .toRight(
          DatabaseProblem.Unreadable(table = Schema.Table("article_versions"), column = Schema.Column("creator"))
        )
    }
    val refused: Vector[Problem] = read.collect { case Left(problem) => problem }
    NonEmptyVector.from(refused).toLeft(read.collect { case Right(version) => version })
