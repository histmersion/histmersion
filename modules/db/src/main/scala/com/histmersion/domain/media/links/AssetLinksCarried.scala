package com.histmersion
package domain.media.links

import com.histmersion.api.exchange.Bundle

import com.histmersion.api.given
import com.histmersion.util.data.{DataOwner, TableName}
import com.histmersion.util.data.exchange.{CarriedKind, ImportRank, ImportStage, RowsIn}

import hearth.kindlings.optics.syntax.*
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
private[media] object AssetLinksCarried:

  val assetLinks: CarriedKind = CarriedKind.records[Bundle.AssetLink](
    DataOwner("media"),
    Bundle.Kind.AssetLink,
    TableName("asset_links"),
    List(RowsIn(ImportStage.AfterBlobs, ImportRank(102), AssetLinkBundleRepo.assetLinksIn))
  )(scope => AssetLinkBundleRepo.assetLinks(scope).toList)(
    l => CarriedKind.RecordsClock.of(l.updatedAt),
    (es, ls) => es.modify(_.assetLinks).setTo(ls)
  )
