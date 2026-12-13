package com.histmersion
package domain.media.assets

import domain.kernel.database.Transactor

object PictureStore:
  def apply(
      transactor: Transactor,
      sources: SourceFacts,
      targets: TargetFacts,
      site: AssetService.Site
  ): PictureService =
    PictureService(transactor, AssetRepo(), sources, targets, site)
