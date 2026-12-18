package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.{CitationService, Cited}
import domain.library.sources.SourceService
import util.database.Writes
import util.identity.{Origin, Record, RecordService, Referable}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec

trait WritingService:
  def restored(origin: Id[Origin])(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, Unit]
  def put(slug: Slug, asked: Article.Put.Asked, gate: WritingService.Gate, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article]
  def patch(slug: Slug, asked: Article.Patch.Asked, gate: WritingService.Gate, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article]
  def rename(slug: Slug, to: Slug, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Article.Rename.Done]
  def delete(slug: Slug)(using Granted.ResearchWrite): Either[Problems, Slug]

object WritingService:
  enum Gate derives CanEqual:
    case Strict, Lenient

  final case class Site(
      articles: ArticleService,
      sources: SourceService,
      citations: CitationService,
      formatting: FormattingService,
      reasons: Article.Rationale.Chars,
      ids: IdSource,
      origin: Id[Origin],
      clock: Clock,
      follower: Article.Rename.Follower = Article.Rename.Follower.none
  ):
    def made(creator: Creator): Article.Made =
      Article.Made(uid = ids.next[Record](), origin = origin, creator = creator, at = Article.Time.of(clock))

  def apply(site: Site): WritingService = Implementation(site)

  final private class Implementation(site: Site) extends WritingService:
    private val restoredSite = AtomicReference(site)
    private def currentSite: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def put(slug: Slug, asked: Article.Put.Asked, gate: Gate, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] = putting(currentSite, slug, asked, gate, creator)
    def patch(slug: Slug, asked: Article.Patch.Asked, gate: Gate, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] = patching(currentSite, slug, asked, gate, creator)
    def rename(slug: Slug, to: Slug, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article.Rename.Done] = renaming(currentSite, slug = slug, to = to, creator)
    def delete(slug: Slug)(using Granted.ResearchWrite): Either[Problems, Slug] =
      deleting(currentSite, slug).map(_.slug)

  final class InMemory(site: Site, records: RecordService.InMemory) extends WritingService:
    private val restoredSite = AtomicReference(site)
    private def currentSite: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def put(slug: Slug, asked: Article.Put.Asked, gate: Gate, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] = putting(currentSite, slug, asked, gate, creator)
    def patch(slug: Slug, asked: Article.Patch.Asked, gate: Gate, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] = patching(currentSite, slug, asked, gate, creator)
    def rename(slug: Slug, to: Slug, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article.Rename.Done] = renaming(currentSite, slug = slug, to = to, creator)
    def delete(slug: Slug)(using Granted.ResearchWrite): Either[Problems, Slug] =
      deleting(currentSite, slug).map { gone =>
        records.remove(gone.uid, Referable.Removed.of(currentSite.clock))
        gone.slug
      }

  private def deleting(site: Site, slug: Slug)(using Granted.ResearchWrite): Either[Problems, Article] =
    site.articles.canonical(slug).flatMap(site.articles.deleted)

  private def renaming(site: Site, slug: Slug, to: Slug, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article.Rename.Done] =
    @tailrec
    def attempt(): Either[Problems, Article.Rename.Done] =
      renamedOnce(site, slug = slug, to = to, creator) match
        case Left(problems) if lost(problems) => attempt()
        case done                             => done
    attempt()

  private def renamedOnce(site: Site, slug: Slug, to: Slug, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article.Rename.Done] =
    for
      current <- site.articles.canonical(slug)
      loaded <- site.articles.load(current)
      article <- loaded.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
      rename <- Article.Rename.of(from = article.slug, to = to)
      mentioning <- site.articles.mentioning(rename.from)
      texts = mentioning.flatMap(found => rename.retexted(found).map(found -> _))
      canonical <- canonical(site, texts.flatMap((_, text) => text.body.targets.flatMap(_.citekey)).toSet)
      done <- site.articles.renamed(
        Article.Rename.Planned(
          rename = rename,
          mentioning = mentioning.map(_.slug).toSet,
          retexts = texts.map((found, text) => retext(site, rename.after(found.slug), found, text, canonical)),
          expected = article.updated
        ),
        creator,
        site.follower
      )
    yield done

  private def retext(
      site: Site,
      slug: Slug,
      found: Article,
      text: Article.Rename.Text,
      canonical: Map[Citekey, Citekey]
  ): Article.Rename.Retext =
    Article.Rename.Retext(
      slug = slug,
      text = text,
      links = Article.Link.of(slug, text.body, canonical),
      expected = found.updated,
      at = Article.Time.following(found.updated, site.clock)
    )

  private def putting(site: Site, slug: Slug, asked: Article.Put.Asked, gate: Gate, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article] =
    for
      put <- Article.Put.of(asked, site.reasons)
      _ <- gated(site, gate, put.body, put.summary)
      current <- site.articles.canonical(slug)
      canonical <- canonical(site, put.named)
      written <- site.articles.written(put.written(current, canonical, site.made(creator)), creator)
    yield written

  private def patching(site: Site, slug: Slug, asked: Article.Patch.Asked, gate: Gate, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article] =
    @tailrec
    def attempt(): Either[Problems, Article] =
      patchedOnce(site, slug, asked, gate, creator) match
        case Left(problems) if asked.expected.isEmpty && lost(problems) => attempt()
        case done                                                       => done
    attempt()

  private def lost(problems: Problems): Boolean =
    problems.toVector.collectFirst { case Article.Problem.Stale(_, _) => () }.nonEmpty

  private def patchedOnce(site: Site, slug: Slug, asked: Article.Patch.Asked, gate: Gate, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article] =
    for
      current <- site.articles.canonical(slug)
      loaded <- site.articles.load(current)
      article <- loaded.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(current)))
      expected <- Article.Patch.precondition(article, asked.expected)
      patch <- Article.Patch.of(asked, site.reasons)
      body <- patch.bodyOver(article)
      canonical <- canonical(site, patch.named(body))
      merged = patch.over(article, body, canonical)
      _ <- gated(site, gate, merged.body, merged.summary)
      edges <- disagreements(site, patch.critiques, canonical)
      changes <- Critique.changes(patch.critiques, canonical, edges, Critique.Setter.person)
      at = Article.Time.following(article.updated, site.clock)
      written = patch.reach match
        case Article.Patch.Reach.Article =>
          Some(
            Article.Written(
              article = merged.modify(_.updated).setTo(at),
              links = Article.Link.of(article.slug, body, canonical)
            )
          )
        case Article.Patch.Reach.Critiques => None
      patched <- site.articles.patched(
        Article.Patched(slug = article.slug, expected = expected, written = written, changes = changes, at = at),
        creator
      )
    yield patched

  private def gated(
      site: Site,
      gate: Gate,
      body: Article.Body,
      summary: Option[Article.Summary]
  ): Either[Problems, Unit] = gate match
    case Gate.Strict  => site.formatting.strict(body, summary)
    case Gate.Lenient => Right(())

  private def disagreements(
      site: Site,
      critiques: Vector[Critique.Named],
      canonical: Map[Citekey, Citekey]
  ): Either[Problems, Vector[Cited.Graph.Link]] =
    val stated = critiques.filter(_.text.nonEmpty).flatMap(named => Vector(named.src, named.dst)).flatMap(canonical.get)
    if stated.isEmpty then Right(Vector.empty) else site.citations.disagreeing(stated.toSet)

  private def canonical(site: Site, named: Set[Citekey]): Either[Problems, Map[Citekey, Citekey]] =
    if named.isEmpty then Right(Map.empty)
    else
      site.sources
        .known(named, Set.empty)
        .map(found => found.renamed ++ found.sources.map(source => source.citekey -> source.citekey))
