package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService
import util.identity.{Origin, Record}

import java.time.Clock

trait WritingService:
  def put(slug: Slug, asked: Article.Put.Asked, gate: WritingService.Gate, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article]

object WritingService:
  enum Gate derives CanEqual:
    case Strict, Lenient

  final case class Site(
      articles: ArticleService,
      sources: SourceService,
      formatting: FormattingService,
      reasons: Article.Rationale.Chars,
      ids: IdSource,
      origin: Id[Origin],
      clock: Clock
  ):
    def made(creator: Creator): Article.Made =
      Article.Made(uid = ids.next[Record](), origin = origin, creator = creator, at = Article.Time.of(clock))

  def apply(site: Site): WritingService = Implementation(site)

  final private class Implementation(site: Site) extends WritingService:
    def put(slug: Slug, asked: Article.Put.Asked, gate: Gate, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] = putting(site, slug, asked, gate, creator)

  final class InMemory(site: Site) extends WritingService:
    def put(slug: Slug, asked: Article.Put.Asked, gate: Gate, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] = putting(site, slug, asked, gate, creator)

  private def putting(site: Site, slug: Slug, asked: Article.Put.Asked, gate: Gate, creator: Creator)(using
      Granted.ResearchWrite
  ): Either[Problems, Article] =
    for
      put <- Article.Put.of(asked, site.reasons)
      _ <- gate match
        case Gate.Strict  => site.formatting.strict(put.body, put.summary)
        case Gate.Lenient => Right(())
      current <- site.articles.canonical(slug)
      canonical <- canonical(site, put.named)
      written <- site.articles.written(put.written(current, canonical, site.made(creator)), creator)
    yield written

  private def canonical(site: Site, named: Set[Citekey]): Either[Problems, Map[Citekey, Citekey]] =
    if named.isEmpty then Right(Map.empty)
    else
      site.sources
        .known(named, Set.empty)
        .map(found => found.renamed ++ found.sources.map(source => source.citekey -> source.citekey))
