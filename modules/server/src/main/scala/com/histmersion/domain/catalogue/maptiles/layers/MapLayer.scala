package com.histmersion
package domain.catalogue.maptiles.layers

import com.histmersion.api.catalogue.TilesApi
import com.histmersion.domain.catalogue.maptiles.{TileCell, TilePoint}
import com.histmersion.domain.catalogue.periods.BPeriodRow
import com.histmersion.domain.catalogue.maptiles.MapTiles
import com.augustnagro.magnum.Frag
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
trait MapLayer:
  def candidates(q: TilesApi.TileQuery, window: Option[(BPeriodRow.PLo, BPeriodRow.PHi)], envelope: Frag): Frag

  def features(keys: List[MapTiles.TileKey]): Map[MapTiles.TileKey, TileCell => TilePoint]
