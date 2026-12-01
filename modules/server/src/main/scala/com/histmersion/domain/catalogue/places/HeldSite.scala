package com.histmersion
package domain.catalogue.places

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

final private[catalogue] case class HeldSite(
    id: HeldSite.Id,
    onMap: HeldSite.OnMap,
    importClass: Option[HeldSite.ImportClass],
    siteType: Option[HeldSite.SiteType] = None,
    checkedAt: Option[HeldSite.CheckedAt] = None
)

private[catalogue] object HeldSite:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  enum OnMap derives CanEqual:
    case OnMap, OffMap
  object OnMap extends TwoCases[OnMap]:
    extension (onMap: OnMap) def onMap: Boolean = onMap == OnMap
  type ImportClass = ImportClass.T
  object ImportClass extends Newtype[String, Pure]
  type SiteType = SiteType.T
  object SiteType extends Newtype[String, Pure]
  type CheckedAt = CheckedAt.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object CheckedAt extends Newtype[Long, Pure]
