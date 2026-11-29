package com.histmersion
package util.identity

import com.histmersion.api.given
import com.histmersion.util.data.DataOwner
import com.histmersion.util.data.exchange.{BundleEntry, CarriedKind, ImportRank, ImportStage, RowsIn}

import hearth.kindlings.optics.syntax.*
import com.histmersion.api.exchange.Bundle

object TombstonesCarried:
  val tombstones: CarriedKind =
    CarriedKind.owned[Bundle.Tombstone](
      DataOwner("util.identity"),
      BundleEntry("entities/tombstones.ndjson"),
      List(RowsIn(ImportStage.Rows, ImportRank(0), _.tombstones()))
    )(scope => TombstoneBundleRepo.tombstones(scope).toList)(
      t => Some(CarriedKind.OwnedClock.of(t.deletedAt)),
      (es, ls) => es.modify(_.tombstones).setTo(ls)
    )
