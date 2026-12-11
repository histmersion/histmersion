package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class GazetteerRelation(
    childId: GazetteerRelation.ChildId,
    parentId: GazetteerRelation.ParentId,
    kind: GazetteerRelation.Kind = GazetteerRelation.Kind("part_of"),
    period: Option[Period] = None,
    open: Option[GazetteerOpenSide] = None
) derives CanEqual

object GazetteerRelation:
  type ChildId = ChildId.T
  object ChildId extends Plugin.Value[String]
  type ParentId = ParentId.T
  object ParentId extends Plugin.Value[String]
  type Kind = Kind.T
  object Kind extends Plugin.Value[String]
