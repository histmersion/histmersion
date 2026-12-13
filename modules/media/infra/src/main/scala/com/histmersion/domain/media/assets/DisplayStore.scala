package com.histmersion
package domain.media.assets

import domain.kernel.database.Transactor

object DisplayStore:
  def apply(
      transactor: Transactor,
      sources: SourceFacts,
      targets: TargetFacts,
      site: AssetService.Site
  ): DisplayService =
    DisplayService(transactor, AssetRepo(), DisplayedRepo(), sources, targets, site)
