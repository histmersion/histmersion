package com.histmersion.upstreams.wikidata

import com.histmersion.plugin.api.Plugin

final case class WikidataStatement(
    property: WikidataStatement.Property,
    file: WikidataStatement.File,
    preferred: WikidataStatement.Preferred,
    order: WikidataStatement.Order
) derives CanEqual

object WikidataStatement:
  type Property = Property.T
  object Property extends Plugin.Value[String]
  type File = File.T
  object File extends Plugin.Value[String]
  type Preferred = Preferred.T
  object Preferred extends Plugin.Value[Boolean]
  type Order = Order.T
  object Order extends Plugin.Value[Int]
  type BestPer = BestPer.T
  object BestPer extends Plugin.Value[Int]

  def best(statements: Vector[WikidataStatement], per: BestPer): Vector[WikidataStatement] =
    val preferred = statements.filter(_.preferred.plain)
    val candidates = if preferred.nonEmpty then preferred else statements
    candidates.sortBy(_.order.plain).take(per.plain.max(0))
