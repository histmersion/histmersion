package com.histmersion
package domain.research.articles

import api.library.Citekey as WireCitekey
import api.research.articles.{Coverage as WireCoverage, Pairing as Wire, Slug as WireSlug}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

final class CritiqueControllers(articles: ArticleService, critiques: CritiqueService):
  def checklist(asked: WireSlug): Either[Problems, Vector[WireCoverage.Pair]] =
    stored(asked).flatMap(critiques.checklist).map(_.map(CoverageControllers.critique))

  def pairing(asked: WireSlug): Either[Problems, Wire] =
    stored(asked).flatMap(critiques.pairing).map(CritiqueControllers.wire)

  private def stored(asked: WireSlug): Either[Problems, Article] =
    for
      slug <- Slug
        .parsed(Slug.Asked.lift.carried(asked))
        .left
        .map(refusal => NonEmptyVector.one(ArticlesControllers.Problem.Malformed(refusal.newtype)))
      current <- articles.canonical(slug)
      stored <- articles.load(current)
      found <- stored.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
    yield found

object CritiqueControllers:
  def wire(pairing: Pairing): Wire =
    Wire(pairing.hits.map { hit =>
      Wire.Hit(
        where = Wire.Where.lift.carried(hit.where),
        cited = WireCitekey.lift.carried(hit.cited),
        missing = WireCitekey.lift.carried(hit.missing),
        edges = hit.edges.map(edge =>
          WireCoverage.Edge(
            from = WireCitekey.lift.carried(edge.from),
            kind = CoverageControllers.wire(edge.kind),
            to = WireCitekey.lift.carried(edge.to)
          )
        ),
        named = Wire.Name.lift.carried(hit.named),
        fix = hit.fix match
          case Pairing.Fix.Mechanical => Wire.Hit.Fix.Mechanical
          case Pairing.Fix.Judged     => Wire.Hit.Fix.Judged
      )
    })
