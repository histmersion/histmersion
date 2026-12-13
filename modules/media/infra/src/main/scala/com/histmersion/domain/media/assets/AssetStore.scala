package com.histmersion
package domain.media.assets

import domain.kernel.database.Transactor

object AssetStore:
  def apply(transactor: Transactor, sources: SourceFacts, site: AssetService.Site): AssetService =
    AssetService(transactor = transactor, repository = AssetRepo(), sources = sources, site = site)
