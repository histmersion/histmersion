package com.histmersion.domain.research.articles

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.util.identity.Record

final case class ResearchState(
    articles: Map[Slug, Article],
    aliases: Map[Slug, Slug],
    links: Set[Article.Link],
    critiques: Vector[Critique.Reason]
):
  def canonical(slug: Slug): Slug =
    if articles.contains(slug) then slug else aliases.getOrElse(slug, slug)

  def known(slugs: Set[Slug], uids: Set[Id[Record]]): Article.Known =
    val selected = slugs.map(canonical) ++ articles.values.filter(article => uids.contains(article.uid)).map(_.slug)
    Article.Known(
      articles = articles.values
        .filter(article => selected.contains(article.slug))
        .toVector
        .sortBy(_.slug)
        .map(article => Article.Identity(article.slug, article.uid, article.title)),
      aliases = aliases.filter((former, _) => slugs.contains(former))
    )

object ResearchState:
  def empty: ResearchState =
    ResearchState(articles = Map.empty, aliases = Map.empty, links = Set.empty, critiques = Vector.empty)
