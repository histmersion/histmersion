package com.histmersion
package domain.media.assets

import com.histmersion.domain.media.MediaRole
import com.histmersion.domain.media.imports.MediaMatch

final private[media] case class HeldMediaLink(
    assetUid: AssetService.AssetUid,
    targetType: AssetService.TargetType,
    targetId: AssetService.TargetId,
    role: MediaRole.Wire,
    property: Option[AssetService.LinkProperty],
    item: Option[AssetService.LinkItem],
    rank: AssetService.LinkRank,
    basis: Option[MediaMatch.Basis]
)
