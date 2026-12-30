package com.histmersion
package domain.research.articles

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.research.articles.review.Ledger
import domain.research.stored.{ArticleRow, CoverageStored, LedgerStored, VersionRow}
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.PeriodDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.{Bundle, Carried}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*

final class PostgresArticleExchange extends ArticleExchange.Repository:
  def removeArticle(uid: Id[Record])(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM articles WHERE uid = $uid".update.written
    Right(())

  def removeVersion(uid: Id[Record])(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM article_versions WHERE uid = $uid".update.written
    Right(())

  def snapshot(using ReadTx): Either[Problems, ArticleExchange.Snapshot] = changed(None)

  def changed(since: Option[Bundle.Time])(using ReadTx): Either[Problems, ArticleExchange.Snapshot] =
    for
      rows <- sql"""${ArticleRow.selected} WHERE ($since::timestamptz IS NULL OR updated_at > $since
                      OR EXISTS (SELECT 1 FROM article_critique_reasons c
                                 WHERE c.slug = articles.slug AND c.set_at > $since)
                      OR EXISTS (SELECT 1 FROM review_ledgers l WHERE l.slug = articles.slug AND l.updated_at > $since))
                    ORDER BY uid""".query[ArticleRow.Tuple].rows
      articles <- ArticleRow.decoded(rows.map(ArticleRow.fromTuple).map(_.article))
      versions <- sql"""SELECT v.id, v.slug, v.body, v.summary, v.updated_at, v.creator::text, v.created_at,
                               v.uid, v.origin, a.uid
                        FROM article_versions v JOIN articles a ON a.slug = v.slug
                        WHERE ($since::timestamptz IS NULL OR v.created_at > $since) ORDER BY v.uid"""
        .query[(VersionRow.Tuple, Id[Record], Id[Origin], Id[Record])]
        .rows
      history <- versions.foldLeft[Either[Problems, Vector[ArticleExchange.Version]]](Right(Vector.empty)) {
        (
            done: Either[Problems, Vector[ArticleExchange.Version]],
            row: (VersionRow.Tuple, Id[Record], Id[Origin], Id[Record])
        ) =>
          val (tuple, uid, origin, parent) = row
          for
            previous <- done
            saved <- VersionRow.decoded(Vector(tuple))
          yield previous ++ saved.map(value =>
            ArticleExchange.Version(
              Carried.Mark(uid, origin, Bundle.Time.lift.carried(value.version.replaced), value.version.creator),
              parent,
              value
            )
          )
      }
      aliases <- sql"""SELECT x.alias, a.uid, x.created_at FROM article_aliases x
                       JOIN articles a ON a.slug = x.slug
                       WHERE ($since::timestamptz IS NULL OR x.created_at > $since) ORDER BY x.alias COLLATE "C""""
        .query[(Slug, Id[Record], Article.Time)]
        .rows
      reasons <- sql"""SELECT c.slug, c.src, c.dst, c.reason, c.set_by, c.set_at FROM article_critique_reasons c
                       JOIN articles a ON a.slug = c.slug
                       ORDER BY c.slug COLLATE "C", c.src COLLATE "C", c.dst COLLATE "C""""
        .query[((Slug, Citekey, Citekey), (Article.Rationale, Critique.Setter, Article.Time))]
        .rows
      ledgers <- sql"""SELECT l.slug, l.ledger::text, l.creator::text, l.created_at, l.updated_at FROM review_ledgers l
                       JOIN articles a ON a.slug = l.slug ORDER BY l.slug COLLATE "C""""
        .query[((Slug, String, String), (Option[Article.Time], Article.Time))]
        .rows
      reviews <- ledgers.foldLeft[Either[Problems, Vector[(Slug, ArticleExchange.Review)]]](Right(Vector.empty)) {
        (done, row) =>
          val ((slug, document, creator), (created, updated)) = row
          for
            found <- done
            ledger <- LedgerStored.ledger(document).toRight(NonEmptyVector.one(Ledger.Problem.Unreadable(slug)))
            by <- StoredCreator.read(creator).toRight(NonEmptyVector.one(Ledger.Problem.Unreadable(slug)))
          yield found :+ (slug -> ArticleExchange.Review(
            ledger,
            by,
            created,
            updated,
            Some(LedgerStored.document(document))
          ))
      }
    yield ArticleExchange.Snapshot(
      articles,
      history,
      aliases.map(ArticleExchange.Alias.apply),
      reasons
        .map { case ((slug, src, dst), (text, by, at)) =>
          slug -> ArticleExchange.Reason(src = src, dst = dst, text, by, at)
        }
        .groupMap(_._1)(_._2),
      reviews.toMap
    )

  def annotate(annotation: ArticleExchange.Annotation)(using WriteTx): Either[Problems, Unit] =
    sql"SELECT slug FROM articles WHERE uid = ${annotation.article}".query[Slug].rows.flatMap { parent =>
      parent.headOption.toRight(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)).map { slug =>
        val filter = annotation.filter.map(CoverageStored.written)
        val reasons = CoverageStored.written(annotation.reasons)
        val _ = sql"""UPDATE articles SET coverage_filter = $filter::jsonb, coverage_reasons = $reasons::jsonb
                      WHERE slug = $slug""".update.written
        val _ = sql"DELETE FROM article_critique_reasons WHERE slug = $slug".update.written
        annotation.critiques.foreach { reason =>
          val _ = sql"""INSERT INTO article_critique_reasons (slug, src, dst, reason, set_by, set_at)
                        VALUES ($slug, ${reason.src}, ${reason.dst}, ${reason.text}, ${reason.by}, ${reason.at})
                        ON CONFLICT (slug, src, dst) DO UPDATE SET reason = EXCLUDED.reason,
                          set_by = EXCLUDED.set_by, set_at = EXCLUDED.set_at""".update.written
        }
        annotation.review match
          case None =>
            val _ = sql"DELETE FROM review_ledgers WHERE slug = $slug".update.written
          case Some(value) =>
            val document = value.document.fold(LedgerStored.written(value.ledger.modify(_.slug).setTo(slug)))(
              LedgerStored.text
            )
            val _ = sql"""INSERT INTO review_ledgers (slug, ledger, creator, created_at, updated_at)
                          VALUES ($slug, jsonb_set($document::jsonb, '{slug}', to_jsonb($slug::text)),
                            ${StoredCreator.column(value.creator)},
                            ${value.created}, ${value.updated})
                          ON CONFLICT (slug) DO UPDATE SET ledger = EXCLUDED.ledger, creator = EXCLUDED.creator,
                            created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at""".update.written
      }
    }

  def store(article: Article, expected: Option[Article.Time])(using WriteTx): Either[Problems, Unit] =
    for
      locked <- sql"SELECT slug, updated_at FROM articles WHERE uid = ${article.uid} FOR UPDATE"
        .query[(Slug, Article.Time)]
        .rows
      _ <- Either.cond(
        locked.headOption.map(_._2) == expected,
        (),
        NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
      )
      occupied <- sql"SELECT uid FROM articles WHERE slug = ${article.slug}".query[Id[Record]].rows
      _ <- Either.cond(occupied.forall(_ == article.uid), (), NonEmptyVector.one(Article.Problem.Taken(article.slug)))
      _ <- locked.headOption.filter(_._1 != article.slug).fold[Either[Problems, Unit]](Right(())) { (slug, _) =>
        sql"SELECT uid FROM articles WHERE slug = ${article.slug}".query[Id[Record]].rows.flatMap { taken =>
          if taken.nonEmpty then Left(NonEmptyVector.one(Article.Problem.Taken(article.slug)))
          else
            val _ = sql"DELETE FROM article_aliases WHERE alias = ${article.slug}".update.written
            val _ = sql"UPDATE articles SET slug = ${article.slug} WHERE uid = ${article.uid}".update.written
            val _ =
              sql"""INSERT INTO article_aliases (alias, slug, created_at) VALUES ($slug, ${article.slug}, ${article.updated})
                          ON CONFLICT (alias) DO UPDATE SET slug = EXCLUDED.slug""".update.written
            val kind = ArticleRow.word(Article.Link.Kind.Article)
            val _ = sql"""INSERT INTO article_links (src_slug, target_kind, target)
                          SELECT src_slug, target_kind, ${article.slug} FROM article_links
                          WHERE target_kind = $kind AND target = $slug ON CONFLICT DO NOTHING""".update.written
            val _ = sql"DELETE FROM article_links WHERE target_kind = $kind AND target = $slug".update.written
            Right(())
        }
      }
    yield
      val filter = article.filter.map(CoverageStored.written)
      val reasons = CoverageStored.written(article.reasons)
      val _ = sql"""INSERT INTO articles (uid, origin, slug, title, kind, body, summary, tags, regions, period,
                       coverage_filter, coverage_reasons, creator, created_at, updated_at)
                    VALUES (${article.uid}, ${article.origin}, ${article.slug}, ${article.title},
                       ${ArticleRow.word(article.kind)}, ${article.body}, ${article.summary}, ${article.tags},
                       ${article.regions}, ${article.period}, $filter::jsonb, $reasons::jsonb,
                       ${StoredCreator.column(article.creator)}, ${article.created}, ${article.updated})
                    ON CONFLICT (uid) DO UPDATE SET origin = EXCLUDED.origin, title = EXCLUDED.title,
                       kind = EXCLUDED.kind, body = EXCLUDED.body, summary = EXCLUDED.summary,
                       tags = EXCLUDED.tags, regions = EXCLUDED.regions, period = EXCLUDED.period,
                       coverage_filter = EXCLUDED.coverage_filter, coverage_reasons = EXCLUDED.coverage_reasons,
                       updated_at = EXCLUDED.updated_at""".update.written

  def retain(version: ArticleExchange.Version)(using WriteTx): Either[Problems, Unit] =
    val saved = version.saved.version
    val count = sql"""INSERT INTO article_versions (uid, origin, slug, body, summary, updated_at, created_at, creator)
                      SELECT ${version.mark.uid}, ${version.mark.origin}, slug, ${saved.body}, ${saved.summary},
                             ${saved.updated}, ${saved.replaced}, ${StoredCreator.column(saved.creator)}
                      FROM articles WHERE uid = ${version.articleUid}
                      ON CONFLICT (uid) DO UPDATE SET origin = EXCLUDED.origin, slug = EXCLUDED.slug,
                        body = EXCLUDED.body, summary = EXCLUDED.summary, updated_at = EXCLUDED.updated_at,
                        created_at = EXCLUDED.created_at""".update.written
    Either.cond(count == 1, (), NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))

  def alias(alias: ArticleExchange.Alias)(using WriteTx): Either[Problems, Unit] =
    sql"SELECT slug FROM articles WHERE uid = ${alias.articleUid}".query[Slug].rows.flatMap { parent =>
      if parent.isEmpty then Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      else
        val _ = sql"""INSERT INTO article_aliases (alias, slug, created_at)
                      SELECT ${alias.alias}, slug, ${alias.createdAt} FROM articles WHERE uid = ${alias.articleUid}
                        AND slug <> ${alias.alias} AND NOT EXISTS (SELECT 1 FROM articles WHERE slug = ${alias.alias})
                      ON CONFLICT (alias) DO UPDATE SET created_at = EXCLUDED.created_at
                        WHERE article_aliases.slug = EXCLUDED.slug""".update.written
        Right(())
    }

  def link(slug: Slug, links: Set[Article.Link])(using WriteTx): Either[Problems, Unit] =
    sql"SELECT uid FROM articles WHERE slug = $slug".query[Id[Record]].rows.flatMap { parent =>
      if parent.isEmpty then Left(NonEmptyVector.one(Article.Problem.Missing(slug)))
      else
        val _ = sql"DELETE FROM article_links WHERE src_slug = $slug".update.written
        links.toVector.sortBy(link => (link.kind.ordinal, link.target)).foreach { link =>
          val _ = sql"""INSERT INTO article_links (src_slug, target_kind, target)
                        VALUES ($slug, ${ArticleRow.word(
              link.kind
            )}, ${link.target}) ON CONFLICT DO NOTHING""".update.written
        }
        Right(())
    }
