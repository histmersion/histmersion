package com.histmersion.domain.personal

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.kernel.{Newtype, Words}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.util.concurrent.atomic.AtomicReference

trait Readable:
  def kinds: Set[Target.Kind]
  def unread(kind: Target.Kind, read: Set[Target.Item], page: Paging): Either[Problems, Paging.Paged[Readable.Unread]]

object Readable:
  type Author = Author.T
  object Author extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[String, Pure]

  final case class Unread(
      item: Target.Item,
      title: Target.Label,
      authors: Vector[Author],
      year: Option[Year],
      status: Option[Status],
      period: Option[Period]
  )

  object Unread:
    def byTitle: Ordering[Unread] =
      Ordering.by[Unread, (Words.Text, Words.Text)](unread => (Words.text(unread.title), Words.text(unread.item.key)))

  enum Problem extends KernelProblem derives CanEqual:
    case Claimed(kind: Target.Kind)

    def outcome: Outcome = this match
      case Claimed(_) => Outcome.Fault

  final class InMemory(kind: Target.Kind, items: AtomicReference[Vector[Unread]]) extends Readable:
    def kinds: Set[Target.Kind] = Set(kind)

    private def changed(change: Vector[Unread] => Vector[Unread]): Unit =
      val _ = items.updateAndGet(kept => change(kept))

    def put(unread: Unread): Unit =
      changed(kept => kept.filterNot(_.item.key == unread.item.key) :+ unread)

    def rename(from: Target.Key, to: Target.Key): Unit =
      changed(kept =>
        kept.map(unread => if unread.item.key == from then unread.modify(_.item).using(renamed(_, to)) else unread)
      )

    def remove(key: Target.Key): Unit = changed(kept => kept.filterNot(_.item.key == key))

    def unread(kind: Target.Kind, read: Set[Target.Item], page: Paging): Either[Problems, Paging.Paged[Unread]] =
      val keys = read.map(_.key)
      val uids = read.flatMap(_.uid)
      Right(
        page.of(
          items
            .get()
            .filterNot(unread => keys.contains(unread.item.key) || unread.item.uid.exists(uids.contains))
            .sorted(using Unread.byTitle)
        )
      )

    private def renamed(item: Target.Item, to: Target.Key): Target.Item = Target.Item(item.kind, to, item.uid)
