package com.histmersion
package domain.research.articles

import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.{CitationService, Cited}
import domain.library.sources.{Source, SourceService}

trait CritiqueService:
  def checklist(article: Article): Either[Problems, Vector[Critique]]
  def pairing(article: Article): Either[Problems, Pairing]

object CritiqueService:
  final case class Site(articles: ArticleService, sources: SourceService, citations: CitationService)

  def apply(site: Site): CritiqueService = Implementation(site)

  final private class Implementation(site: Site) extends CritiqueService:
    def checklist(article: Article): Either[Problems, Vector[Critique]] = listed(site, article)
    def pairing(article: Article): Either[Problems, Pairing] = paired(site, article)

  final class InMemory(site: Site) extends CritiqueService:
    def checklist(article: Article): Either[Problems, Vector[Critique]] = listed(site, article)
    def pairing(article: Article): Either[Problems, Pairing] = paired(site, article)

  final private[articles] case class Read(
      resolve: Article.Target -> Option[Citekey],
      cited: Vector[Citekey],
      edges: Vector[Cited.Graph.Link]
  )

  private[articles] def read(
      sources: SourceService,
      citations: CitationService,
      article: Article
  ): Either[Problems, Read] =
    val targets = article.body.withoutNotUsed.targets
    for
      linked <- sources.linked(targets.flatMap(_.citekey).toSet)
      resolve = (target: Article.Target) => target.citekey.flatMap(linked.get)
      cited = targets.flatMap(resolve).distinct
      edges <- citations.disagreeing(cited.toSet)
    yield Read(resolve, cited, edges)

  def cited(sources: SourceService, article: Article): Either[Problems, Vector[Citekey]] =
    val targets = article.body.withoutNotUsed.targets
    sources
      .linked(targets.flatMap(_.citekey).toSet)
      .map(linked => targets.flatMap(target => target.citekey.flatMap(linked.get)).distinct)

  private[articles] def checklist(
      articles: ArticleService,
      sources: SourceService,
      article: Article,
      read: Read
  ): Either[Problems, Vector[Critique]] =
    for
      reasons <- articles.critiques(article.slug)
      known <- ends(sources, read.edges)
    yield Critique.checklist(
      article.body.paragraphs.map(_.text.targets.flatMap(read.resolve).toSet),
      read.edges,
      reasons,
      known.map(source => source.citekey -> source).toMap
    )

  private def ends(sources: SourceService, edges: Vector[Cited.Graph.Link]): Either[Problems, Vector[Source]] =
    val citekeys = edges.flatMap(edge => Vector(edge.from, edge.to)).toSet
    if citekeys.isEmpty then Right(Vector.empty) else sources.known(citekeys, Set.empty).map(_.sources)

  private def listed(site: Site, article: Article): Either[Problems, Vector[Critique]] =
    read(site.sources, site.citations, article).flatMap(checklist(site.articles, site.sources, article, _))

  private def paired(site: Site, article: Article): Either[Problems, Pairing] =
    for
      found <- read(site.sources, site.citations, article)
      known <- ends(site.sources, found.edges)
    yield Pairing.of(
      article.body,
      found.resolve,
      found.edges,
      known.map(source => source.citekey -> Pairing.Work.of(source)).toMap
    )
