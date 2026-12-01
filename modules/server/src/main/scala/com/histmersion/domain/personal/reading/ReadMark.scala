package com.histmersion
package domain.personal.reading

import com.histmersion.api.personal.{ItemKey as WireKey, ReadMark as WireReadMark}
import com.histmersion.domain.personal.PersonalState.StoredMark
import com.histmersion.domain.personal.{MarkTarget, MarkTime}
import com.histmersion.domain.{Described, ItemRef}
import com.histmersion.domain.Title
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final private[personal] case class ReadMark(
    item: MarkTarget.Item,
    title: Title,
    readAt: Option[MarkTime],
    openedAt: Option[MarkTime]
):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def wire: WireReadMark =
    WireReadMark(
      item.kind,
      WireKey(item.ref.key.value),
      WireReadMark.Title(title.value),
      (if readAt.isDefined then WireReadMark.Read.Read else WireReadMark.Read.Unread),
      readAt.map(t => WireReadMark.ReadAt(t.iso.value)),
      openedAt.map(t => WireReadMark.OpenedAt(t.iso.value))
    )

private[personal] object ReadMark:
  def of(stored: StoredMark, described: Map[ItemRef, Described]): ReadMark =
    MarkTarget.Item(stored.ref).shown(described, stored.targetLabel) match
      case (item: MarkTarget.Item, title) => ReadMark(item, title, stored.readAt, stored.openedAt)
      case (_, title) => ReadMark(MarkTarget.Item(stored.ref), title, stored.readAt, stored.openedAt)
