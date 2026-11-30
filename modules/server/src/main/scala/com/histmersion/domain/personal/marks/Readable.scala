package com.histmersion
package domain.personal.marks

import hearth.kindlings.optics.syntax.*

import com.histmersion.domain.{ItemKey, ItemKind, ItemRef, ItemUid}
import com.histmersion.{Offset, PageSize}

import java.util.concurrent.atomic.AtomicReference
import com.histmersion.lint.{tolerated, LintRule}

trait Readable:
  def kind: ItemKind

  def unread(read: Set[ItemRef], size: PageSize, from: Offset): UnreadItems

object Readable:

  final class InMemory(
      val kind: ItemKind,
      items: AtomicReference[List[(Option[ItemUid], UnreadItem)]] = AtomicReference(Nil)
  ) extends Readable:

    def add(item: UnreadItem, uid: Option[ItemUid]): Unit =
      items.updateAndGet(all => (uid, item) :: all.filterNot(_._2.key == item.key)): Unit

    def rename(from: ItemKey, to: ItemKey): Unit =
      items.updateAndGet(_.map((uid, i) => (uid, if i.key == from then i.modify(_.key).setTo(to) else i))): Unit

    def remove(key: ItemKey): Unit = items.updateAndGet(_.filterNot(_._2.key == key)): Unit

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def unread(read: Set[ItemRef], size: PageSize, from: Offset): UnreadItems =
      val keys = read.map(_.key)
      val uids = read.flatMap(_.uid)
      val left = items.get
        .filterNot((uid, item) => keys(item.key) || uid.exists(uids))
        .map(_._2)
        .sortBy(i => (i.title.value.toLowerCase(java.util.Locale.ROOT), i.key.value: String))
      UnreadItems(left.slice(from.value, from.value + size.value), UnreadItems.Total(left.size))
