package com.histmersion
package util.basemap

import com.histmersion.util.storage.Store
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
final case class GebcoPart(
    name: GebcoPart.Name,
    url: GebcoPart.Url,
    grid: GeoTiffGrid,
    window: GridWindow,
    runs: List[RowRun]
):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def bytes: ByteCount = ByteCount.applyUnsafe(runs.map(_.length.value).sum)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def key(run: RowRun): Store.Key = Store.Key.applyUnsafe(s"gebco-$name-${run.firstRow}.bin")

object GebcoPart:

  type Name = Name.T
  object Name extends Newtype[String, Pure]
  export RangeHttp.Url
