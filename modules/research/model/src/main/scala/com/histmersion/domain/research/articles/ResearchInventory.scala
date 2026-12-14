package com.histmersion
package domain.research.articles

import util.data.diagnostics.Figure
import util.database.Schema

import io.scalaland.chimney.dsl.*

final case class ResearchInventory(
    articles: Figure.Count,
    aliases: Vector[ResearchInventory.Alias],
    critiques: Figure.Count,
    links: Figure.Count,
    versions: Figure.Count,
    ledgers: Figure.Count
) derives CanEqual:
  def figures: Vector[Figure] = Vector(Figure(Figure.Noun("articles"), articles))

  def tables: Vector[(Schema.Table, Figure.Count)] = Vector(
    Schema.Table("articles") -> articles,
    Schema.Table("article_aliases") -> Figure.Count.size(aliases),
    Schema.Table("article_critique_reasons") -> critiques,
    Schema.Table("article_links") -> links,
    Schema.Table("article_versions") -> versions,
    Schema.Table("review_ledgers") -> ledgers
  )

object ResearchInventory:
  final case class Alias(former: Slug, current: Slug) derives CanEqual

  def of(state: ResearchState): ResearchInventory = ResearchInventory(
    articles = Figure.Count.size(state.articles),
    aliases = state.aliases.toVector.sortBy(_._1).map(_.transformInto[Alias]),
    critiques = Figure.Count.size(state.critiques),
    links = Figure.Count.size(state.links),
    versions = Figure.Count.size(state.versions),
    ledgers = Figure.Count.size(state.ledgers)
  )
