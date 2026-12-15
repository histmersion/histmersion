package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.Rename as SourceRename
import domain.research.stored.{ArticleRow, CoverageStored, ListingRow, ReadingRow, VersionRow}
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.PeriodDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.diagnostics.Figure
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}
import io.scalaland.chimney.dsl.*

import scala.annotation.tailrec

final class PostgresArticleRepository extends Article.Repository:
  def inventory(using ReadTx): Either[Problems, ResearchInventory] =
    sql"""SELECT c.*, a.alias, a.slug FROM (
            SELECT (SELECT count(*) FROM articles), (SELECT count(*) FROM article_critique_reasons),
                   (SELECT count(*) FROM article_links), (SELECT count(*) FROM article_versions),
                   (SELECT count(*) FROM review_ledgers)
          ) c LEFT JOIN article_aliases a ON true ORDER BY a.alias COLLATE "C" NULLS FIRST"""
      .query[((Figure.Count, Figure.Count, Figure.Count), (Figure.Count, Figure.Count), (Option[Slug], Option[Slug]))]
      .rows
      .map { rows =>
        val ((articles, critiques, links), (versions, ledgers), _) = rows.head
        val aliases = rows.flatMap { case (_, _, (former, current)) =>
          for
            old <- former
            now <- current
          yield (old, now).transformInto[ResearchInventory.Alias]
        }
        ResearchInventory(
          articles = articles,
          aliases,
          critiques = critiques,
          links = links,
          versions = versions,
          ledgers = ledgers
        )
      }

  def load(slug: Slug)(using ReadTx): Either[Problems, Option[Article]] =
    sql"${ArticleRow.selected} WHERE slug = $slug"
      .query[ArticleRow.Tuple]
      .rows
      .map(_.map(ArticleRow.fromTuple))
      .flatMap(decoded)
      .map(_.headOption)

  def canonical(slug: Slug)(using ReadTx): Either[Problems, Slug] =
    sql"""SELECT slug FROM article_aliases WHERE alias = $slug
           AND NOT EXISTS (SELECT 1 FROM articles WHERE slug = $slug)"""
      .query[Slug]
      .rows
      .map(_.headOption.getOrElse(slug))

  def slugs(using ReadTx): Either[Problems, Vector[Slug]] =
    sql"""SELECT slug FROM articles ORDER BY slug COLLATE "C"""".query[Slug].rows

  def every(using ReadTx): Either[Problems, Vector[Article]] =
    sql"""${ArticleRow.selected} ORDER BY slug COLLATE "C""""
      .query[ArticleRow.Tuple]
      .rows
      .map(_.map(ArticleRow.fromTuple))
      .flatMap(decoded)

  def refs(slugs: Set[Slug])(using ReadTx): Either[Problems, Vector[Article.Ref]] =
    if slugs.isEmpty then Right(Vector.empty)
    else
      val wanted = slugs.toVector
      sql"SELECT slug, title, summary FROM articles WHERE slug = ANY($wanted::text[]) ORDER BY slug COLLATE \"C\""
        .query[(Slug, Article.Title, Option[Article.Summary])]
        .rows
        .map(_.map(Article.Ref.apply))

  def backlinks(target: Article.Target, kind: Article.Link.Kind)(using
      ReadTx
  ): Either[Problems, Vector[Article.Backlink]] =
    val found = kind match
      case Article.Link.Kind.Article =>
        sql"""SELECT a.slug, a.title FROM article_links l JOIN articles a ON a.slug = l.src_slug
               WHERE l.target_kind = 'article' AND l.target = $target AND a.slug <> $target
               ORDER BY a.slug COLLATE "C""""
      case Article.Link.Kind.Source =>
        sql"""SELECT a.slug, a.title FROM article_links l JOIN articles a ON a.slug = l.src_slug
               WHERE l.target_kind = 'source' AND l.target = $target
               ORDER BY a.title COLLATE "C", a.slug COLLATE "C""""
    found.query[(Slug, Article.Title)].rows.map(_.map(Article.Backlink.apply))

  def cites(slug: Slug)(using ReadTx): Either[Problems, Vector[Article.Target]] =
    sql"""SELECT target FROM article_links WHERE src_slug = $slug AND target_kind = 'source'
           ORDER BY target COLLATE "C""""
      .query[Article.Target]
      .rows

  def cited(using ReadTx): Either[Problems, Vector[Citekey]] =
    val source = ArticleRow.word(Article.Link.Kind.Source)
    sql"""SELECT target FROM article_links WHERE target_kind = $source GROUP BY target ORDER BY target COLLATE "C""""
      .query[Article.Target]
      .rows
      .map(_.flatMap(_.citekey))

  def listed(query: Listing.Query)(using ReadTx): Either[Problems, Listing] =
    val selected = PostgresArticleRepository.where(query)
    for
      totals <- sql"SELECT count(*)::int FROM articles a WHERE $selected".query[Paging.Total].rows
      tallies <- sql"SELECT a.kind, count(*)::int FROM articles a WHERE $selected GROUP BY a.kind"
        .query[(Article.Kind.Word, Listing.Count)]
        .rows
      kinds <- ListingRow.tallied(tallies)
      read <- sql"""${ListingRow.selected} WHERE $selected ${PostgresArticleRepository.ordered(query)}
                     LIMIT ${query.page.size} OFFSET ${query.page.from}"""
        .query[ListingRow.Tuple]
        .rows
      rows <- ListingRow.decoded(read.map(ListingRow.fromTuple))
    yield Listing(rows = rows, total = totals.headOption.getOrElse(Paging.Total(0)), kinds = kinds)

  def critiques(slug: Slug)(using ReadTx): Either[Problems, Vector[Critique.Reason]] =
    sql"""SELECT src, dst, reason, set_by FROM article_critique_reasons WHERE slug = $slug
           ORDER BY src COLLATE "C", dst COLLATE "C""""
      .query[(Citekey, Citekey, Article.Rationale, Critique.Setter)]
      .rows
      .map(_.map((src, dst, text, by) => Critique.Reason(slug, src = src, dst = dst, text, by)))

  def known(slugs: Set[Slug], uids: Set[Id[Record]])(using ReadTx): Either[Problems, Article.Known] =
    if slugs.isEmpty && uids.isEmpty then Right(Article.Known(Vector.empty, Map.empty))
    else
      val names = slugs.toVector
      val identified = uids.foldLeft(sql"FALSE")((found, uid) => sql"($found OR uid = $uid)")
      for
        aliases <- sql"""SELECT alias, slug FROM article_aliases WHERE alias = ANY($names::text[])
                          ORDER BY alias COLLATE "C""""
          .query[(Slug, Slug)]
          .rows
        found <- sql"""SELECT slug, uid, title FROM articles WHERE slug = ANY($names::text[]) OR $identified
                       OR slug IN (SELECT slug FROM article_aliases WHERE alias = ANY($names::text[]))
                       ORDER BY slug COLLATE "C""""
          .query[(Slug, Id[Record], Article.Title)]
          .rows
          .map(_.map(Article.Identity.apply))
      yield Article.Known(found, aliases.toMap)

  def unread(read: Article.Read, page: Paging)(using ReadTx): Either[Problems, Paging.Paged[Article.Entry]] =
    val names = read.slugs.toVector
    val identified = read.uids.foldLeft(sql"FALSE")((found, uid) => sql"($found OR uid = $uid)")
    val kept = sql"NOT (slug = ANY($names::text[]) OR $identified)"
    for
      totals <- sql"SELECT count(*)::int FROM articles WHERE $kept".query[Paging.Total].rows
      found <- sql"""SELECT slug, uid, title, period::text FROM articles WHERE $kept
                      ORDER BY lower(title), slug LIMIT ${page.size} OFFSET ${page.from}"""
        .query[ReadingRow.Tuple]
        .rows
        .map(_.map(ReadingRow.fromTuple))
      entries <- ReadingRow.decoded(found)
    yield Paging.Paged(entries, totals.headOption.getOrElse(Paging.Total(0)))

  def versions(slug: Slug, most: Article.Version.Most)(using
      ReadTx
  ): Either[Problems, Vector[Article.Version.Saved]] =
    sql"""${VersionRow.selected} WHERE slug = $slug ORDER BY created_at DESC, id DESC LIMIT $most"""
      .query[VersionRow.Tuple]
      .rows
      .flatMap(VersionRow.decoded)

  def version(slug: Slug, id: Article.Version.Id)(using ReadTx): Either[Problems, Option[Article.Version.Saved]] =
    sql"""${VersionRow.selected} WHERE slug = $slug AND id = $id"""
      .query[VersionRow.Tuple]
      .rows
      .flatMap(VersionRow.decoded)
      .map(_.headOption)

  def rewrite(rewrite: Article.Rewrite, creator: Creator)(using WriteTx): Either[Problems, Unit] =
    val stale: Problems = NonEmptyVector.one(Article.Problem.Stale(rewrite.slug, rewrite.expected))
    sql"SELECT updated_at FROM articles WHERE slug = ${rewrite.slug} FOR UPDATE"
      .query[Article.Time]
      .rows
      .flatMap(_.headOption.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(rewrite.slug))))
      .flatMap(stored => Either.cond(stored == rewrite.expected, (), stale))
      .flatMap { _ =>
        val _ = sql"""INSERT INTO article_versions (slug, body, summary, updated_at, creator, created_at)
                      SELECT slug, body, summary, updated_at, ${StoredCreator.written(creator)}::jsonb, ${rewrite.at}
                      FROM articles WHERE slug = ${rewrite.slug}""".update.written
        val rewritten = sql"""UPDATE articles SET body = ${rewrite.body}, summary = ${rewrite.summary},
                                updated_at = ${rewrite.at}
                              WHERE slug = ${rewrite.slug} AND updated_at = ${rewrite.expected}""".update.written
        Either.cond(rewritten == 1, (), stale)
      }
      .map(_ => relinked(rewrite.slug, rewrite.links))

  def put(written: Article.Written, creator: Creator)(using WriteTx): Either[Problems, Unit] =
    val article = written.article
    val filter = article.filter.map(CoverageStored.written)
    val reasons = CoverageStored.written(article.reasons)
    val created = sql"""INSERT INTO articles (slug, uid, title, kind, body, summary, tags, regions, period,
                                               coverage_filter, coverage_reasons, creator, origin, created_at,
                                               updated_at)
                        VALUES (${article.slug}, ${article.uid}, ${article.title}, ${ArticleRow.word(article.kind)},
                                ${article.body}, ${article.summary}, ${article.tags}, ${article.regions},
                                ${article.period}, $filter::jsonb, $reasons::jsonb,
                                ${StoredCreator.written(article.creator)}::jsonb, ${article.origin}, ${article.created},
                                ${article.updated})
                        ON CONFLICT (slug) DO NOTHING""".update.written
    val replaced =
      if created == 1 then Right(())
      else locked(article.slug).map(_ => replace(written, creator))
    replaced.map(_ => relinked(article.slug, written.links))

  def patch(patched: Article.Patched, creator: Creator)(using WriteTx): Either[Problems, Unit] =
    locked(patched.slug)
      .flatMap(stored =>
        Either.cond(
          stored == patched.expected,
          (),
          NonEmptyVector.one(Article.Problem.Stale(patched.slug, patched.expected))
        )
      )
      .map { _ =>
        patched.written.foreach { written =>
          replace(written, creator)
          relinked(patched.slug, written.links)
        }
        patched.changes.foreach(noted(patched.slug, _, patched.at))
      }

  def mentioning(slug: Slug)(using ReadTx): Either[Problems, Vector[Article]] =
    sql"""${ArticleRow.selected} WHERE ${mentions(slug)} ORDER BY slug COLLATE "C""""
      .query[ArticleRow.Tuple]
      .rows
      .map(_.map(ArticleRow.fromTuple))
      .flatMap(decoded)

  def rename(planned: Article.Rename.Planned, creator: Creator)(using WriteTx): Either[Problems, Unit] =
    val rename = planned.rename
    val stale: Problems = NonEmptyVector.one(Article.Problem.Stale(rename.from, planned.expected))
    for
      _ <- locked(rename.from)
      taken <- sql"SELECT slug FROM articles WHERE slug = ${rename.to}".query[Slug].rows
      _ <- Either.cond(taken.isEmpty, (), NonEmptyVector.one(Article.Problem.Taken(rename.to)))
      aliased <- sql"SELECT slug FROM article_aliases WHERE alias = ${rename.to}".query[Slug].rows
      _ <- aliased
        .find(_ != rename.from)
        .fold[Either[Problems, Unit]](Right(()))(other =>
          Left(NonEmptyVector.one(Article.Problem.Aliased(slug = rename.to, other = other)))
        )
      mentioned <- sql"""SELECT slug FROM articles WHERE ${mentions(rename.from)} ORDER BY slug COLLATE "C"
                         FOR UPDATE""".query[Slug].rows
      _ <- Either.cond(mentioned.toSet == planned.mentioning, (), stale)
      _ = moved(rename)
      _ <- retexted(planned.retexts.toList, creator)
    yield
      val _ = sql"""INSERT INTO article_aliases (alias, slug) VALUES (${rename.from}, ${rename.to})
                    ON CONFLICT (alias) DO UPDATE SET slug = EXCLUDED.slug""".update.written

  def delete(slug: Slug)(using WriteTx): Either[Problems, Article] =
    for
      stored <- load(slug)
      found <- stored.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
      deleted = sql"DELETE FROM articles WHERE slug = $slug".update.written
      _ <- Either.cond(deleted == 1, (), NonEmptyVector.one(Article.Problem.Missing(slug)))
    yield found

  def repointed(from: Citekey, to: Citekey)(using WriteTx): Either[Problems, Article.Rows] =
    val source = ArticleRow.word(Article.Link.Kind.Source)
    Right(
      Article.Rows.of(
        sql"UPDATE article_links SET target = $to WHERE target_kind = $source AND target = $from".update.written
      )
    )

  def naming(needles: Vector[SourceRename.Needle])(using ReadTx): Either[Problems, Vector[Article]] =
    sql"""${ArticleRow.selected}
           WHERE EXISTS (SELECT 1 FROM unnest($needles::text[]) AS n(needle)
                         WHERE strpos(lower(body || ' ' || coalesce(summary, '') || ' ' || coverage_reasons::text),
                                      n.needle) > 0)
           ORDER BY slug COLLATE "C""""
      .query[ArticleRow.Tuple]
      .rows
      .map(_.map(ArticleRow.fromTuple))
      .flatMap(decoded)

  def links(slugs: Set[Slug])(using ReadTx): Either[Problems, Vector[Article.Link]] =
    val wanted = slugs.toVector
    sql"""SELECT src_slug, target_kind, target FROM article_links WHERE src_slug = ANY($wanted::text[])
           ORDER BY src_slug COLLATE "C", target_kind COLLATE "C", target COLLATE "C""""
      .query[(Slug, String, Article.Target)]
      .rows
      .flatMap(ArticleRow.links)

  def retext(retexts: Vector[Article.Rename.Retext], creator: Creator)(using WriteTx): Either[Problems, Unit] =
    retexted(retexts.toList, creator)

  @tailrec
  final def reasoned(changes: Vector[Article.Reasoned])(using WriteTx): Either[Problems, Unit] =
    changes.headOption match
      case None         => Right(())
      case Some(change) =>
        val reasons = CoverageStored.written(change.reasons)
        val written = sql"""UPDATE articles SET coverage_reasons = $reasons::jsonb, updated_at = ${change.at}
                            WHERE slug = ${change.slug} AND updated_at = ${change.expected}""".update.written
        if written != 1 then Left(NonEmptyVector.one(Article.Problem.Stale(change.slug, change.expected)))
        else reasoned(changes.drop(1))

  private def mentions(slug: Slug): Frag =
    sql"strpos(lower(body || ' ' || coalesce(summary, '') || ' ' || coverage_reasons::text), $slug) > 0"

  private def moved(rename: Article.Rename)(using WriteTx): Unit =
    val article = ArticleRow.word(Article.Link.Kind.Article)
    val _ = sql"DELETE FROM article_aliases WHERE alias = ${rename.to}".update.written
    val _ = sql"UPDATE articles SET slug = ${rename.to} WHERE slug = ${rename.from}".update.written
    val _ = sql"""UPDATE article_links SET target = ${rename.to}
                  WHERE target_kind = $article AND target = ${rename.from}
                    AND NOT EXISTS (SELECT 1 FROM article_links other
                                    WHERE other.src_slug = article_links.src_slug AND other.target_kind = $article
                                      AND other.target = ${rename.to})""".update.written
    val _ = sql"DELETE FROM article_links WHERE target_kind = $article AND target = ${rename.from}".update.written

  @tailrec
  private def retexted(rest: List[Article.Rename.Retext], creator: Creator)(using WriteTx): Either[Problems, Unit] =
    rest match
      case Nil            => Right(())
      case retext :: tail =>
        val stale: Problems = NonEmptyVector.one(Article.Problem.Stale(retext.slug, retext.expected))
        val reasons = CoverageStored.written(retext.text.reasons)
        val _ = sql"""INSERT INTO article_versions (slug, body, summary, updated_at, creator, created_at)
                      SELECT slug, body, summary, updated_at, ${StoredCreator.written(creator)}::jsonb, ${retext.at}
                      FROM articles WHERE slug = ${retext.slug} AND updated_at = ${retext.expected}""".update.written
        val written = sql"""UPDATE articles SET body = ${retext.text.body}, summary = ${retext.text.summary},
                              coverage_reasons = $reasons::jsonb, updated_at = ${retext.at}
                            WHERE slug = ${retext.slug} AND updated_at = ${retext.expected}""".update.written
        if written != 1 then Left(stale)
        else
          relinked(retext.slug, retext.links)
          retexted(tail, creator)

  private def locked(slug: Slug)(using WriteTx): Either[Problems, Article.Time] =
    sql"SELECT updated_at FROM articles WHERE slug = $slug FOR UPDATE"
      .query[Article.Time]
      .rows
      .flatMap(_.headOption.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug))))

  private def replace(written: Article.Written, creator: Creator)(using WriteTx): Unit =
    val article = written.article
    val filter = article.filter.map(CoverageStored.written)
    val reasons = CoverageStored.written(article.reasons)
    val _ = sql"""INSERT INTO article_versions (slug, body, summary, updated_at, creator, created_at)
                  SELECT slug, body, summary, updated_at, ${StoredCreator.written(creator)}::jsonb,
                         ${article.updated}
                  FROM articles WHERE slug = ${article.slug}""".update.written
    val _ = sql"""UPDATE articles SET title = ${article.title}, kind = ${ArticleRow.word(article.kind)},
                    body = ${article.body}, summary = ${article.summary}, tags = ${article.tags},
                    regions = ${article.regions}, period = ${article.period},
                    coverage_filter = $filter::jsonb, coverage_reasons = $reasons::jsonb,
                    updated_at = ${article.updated}
                  WHERE slug = ${article.slug}""".update.written

  private def noted(slug: Slug, change: Critique.Change, at: Article.Time)(using WriteTx): Unit = change match
    case Critique.Change.Cleared(one, other) =>
      val _ = sql"""DELETE FROM article_critique_reasons
                    WHERE slug = $slug AND ((src = $one AND dst = $other) OR (src = $other AND dst = $one))""".update.written
    case Critique.Change.Stated(src, dst, text, by) =>
      val _ = sql"DELETE FROM article_critique_reasons WHERE slug = $slug AND src = $dst AND dst = $src".update.written
      val _ = sql"""INSERT INTO article_critique_reasons (slug, src, dst, reason, set_by, set_at)
                    VALUES ($slug, $src, $dst, $text, $by, $at)
                    ON CONFLICT (slug, src, dst) DO UPDATE SET reason = EXCLUDED.reason, set_by = EXCLUDED.set_by,
                      set_at = EXCLUDED.set_at""".update.written

  private def relinked(slug: Slug, links: Set[Article.Link])(using WriteTx): Unit =
    val _ = sql"DELETE FROM article_links WHERE src_slug = $slug".update.written
    val _ = links.toVector.map(link => sql"""INSERT INTO article_links (src_slug, target_kind, target)
            VALUES (${link.from}, ${ArticleRow.word(link.kind)}, ${link.target})""".update.written)

  private def decoded(rows: Vector[ArticleRow]): Either[Problems, Vector[Article]] =
    ArticleRow.decoded(rows.map(_.article))

object PostgresArticleRepository:
  private[articles] def where(query: Listing.Query): Frag =
    val source = ArticleRow.word(Article.Link.Kind.Source)
    val parts = query.kind
      .flatMap(kind => Article.Kind.Word.asked(Article.Kind.word(kind)))
      .map(word => sql"lower(a.kind) = $word")
      .toVector ++
      query.title.map(part => sql"a.title ILIKE ${containing(sql"$part")} ESCAPE '#'").toVector ++
      query.text
        .map(text => sql"(a.tsv @@ ${searched(text)} OR a.title ILIKE ${containing(sql"$text")} ESCAPE '#')")
        .toVector ++
      query.citing.map { members =>
        val citekeys = members.toVector.sorted
        sql"""EXISTS (SELECT 1 FROM article_links al WHERE al.src_slug = a.slug AND al.target_kind = $source
                       AND al.target = ANY($citekeys::text[]))"""
      }.toVector
    parts.reduceLeftOption((one, other) => sql"$one AND $other").getOrElse(sql"TRUE")

  private[articles] def ordered(query: Listing.Query): Frag = query.text match
    case Some(text) =>
      sql"""ORDER BY ts_rank_cd(a.tsv, ${searched(text)}) DESC, a.title COLLATE "C", a.slug COLLATE "C""""
    case None => sql"""ORDER BY a.kind COLLATE "C", a.title COLLATE "C", a.slug COLLATE "C""""

  private def searched(text: Listing.Text): Frag = sql"websearch_to_tsquery('english', $text)"

  private def containing(part: Frag): Frag =
    sql"('%' || replace(replace(replace($part, '#', '##'), '%', '#%'), '_', '#_') || '%')"
