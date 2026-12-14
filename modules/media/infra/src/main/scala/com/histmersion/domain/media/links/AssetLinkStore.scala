package com.histmersion
package domain.media.links

import domain.kernel.database.Transactor
import domain.media.assets.{AssetService, SourceFacts}

object AssetLinkStore:
  def apply(
      transactor: Transactor,
      sources: SourceFacts,
      aliases: LinkAliases,
      site: AssetService.Site
  ): AssetLinkService =
    AssetLinkService(
      transactor = transactor,
      repository = AssetLinkRepo(),
      sources = sources,
      aliases = aliases,
      site = site
    )
