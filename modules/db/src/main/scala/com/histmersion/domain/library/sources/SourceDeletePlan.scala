package com.histmersion
package domain.library.sources

import com.histmersion.domain.library.sources.referrers.DeleteReport
import com.histmersion.api.library.Source
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final case class SourceDeletePlan(
    deletion: Source.Deletion,
    sha256: Option[SourceDeletePlan.Sha256],
    shaShared: SourceDeletePlan.ShaShared,
    keys: List[SourceDeletePlan.Keys],
    report: DeleteReport
)

object SourceDeletePlan:
  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]
  enum ShaShared derives CanEqual:
    case Shared, Unique
  object ShaShared extends TwoCases[ShaShared]:
    extension (shaShared: ShaShared) def shaShared: Boolean = shaShared == Shared
  type Keys = Keys.T
  object Keys extends Newtype[String, Pure]
