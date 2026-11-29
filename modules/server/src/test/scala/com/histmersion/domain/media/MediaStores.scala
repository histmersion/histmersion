package com.histmersion
package domain.media

import com.histmersion.domain.media.assets.AssetService
import com.histmersion.domain.media.covers.CoverService
import com.histmersion.domain.media.figures.FigureService
import com.histmersion.domain.media.imports.ImportService
import com.histmersion.domain.media.links.AssetLinkService

trait MediaStores:
  def assets: AssetService
  def links: AssetLinkService
  def imports: ImportService
  def covers: CoverService
  def figures: FigureService
  def source(citekey: String): Unit
