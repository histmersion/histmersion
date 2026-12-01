package com.histmersion
package domain.media.imports

import java.time.Instant
import io.github.iltotore.iron.constraint.any.Pure

final private[media] case class HeldCheck(
    provider: HeldCheck.Provider,
    targetType: HeldCheck.TargetType,
    targetId: HeldCheck.TargetId,
    found: HeldCheck.Found,
    qid: Option[HeldCheck.Qid],
    checkedAt: Instant
)

private[media] object HeldCheck:
  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]
  export domain.media.assets.PictureTarget.Wire as TargetType
  type TargetId = TargetId.T
  object TargetId extends Newtype[String, Pure]
  type Found = Found.T
  object Found extends Newtype[Int, Pure]
  type Qid = Qid.T
  object Qid extends Newtype[String, Pure]
