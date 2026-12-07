package com.histmersion.upstreams.wikidata

import com.histmersion.plugin.api.{Plugin, WikidataId}

final case class WikidataItem(
    id: WikidataId,
    statements: Vector[WikidataStatement],
    commonsCategory: Option[WikidataItem.CommonsCategory]
) derives CanEqual

object WikidataItem:
  type Id = WikidataId
  val Id = WikidataId
  type CommonsCategory = CommonsCategory.T
  object CommonsCategory extends Plugin.Value[String]
