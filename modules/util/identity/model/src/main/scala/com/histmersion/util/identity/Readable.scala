package com.histmersion.util.identity

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.kernel.{Newtype, Words}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.util.concurrent.atomic.AtomicReference

trait Readable:
  def kinds: Set[Reference.Kind]
  def unread(kind: Reference.Kind, read: Set[Reference], page: Paging): Either[Problems, Paging.Paged[Readable.Unread]]

object Readable:
  type Author = Author.T
  object Author extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[String, Pure]

  final case class Unread(
      reference: Reference,
      title: Reference.Label,
      authors: Vector[Author],
      year: Option[Year],
      status: Option[Status],
      period: Option[Period]
  )

  object Unread:
    def byTitle: Ordering[Unread] =
      Ordering.by[Unread, (Words.Text, Words.Text)](unread =>
        (Words.text(unread.title), Words.text(unread.reference.key))
      )

  enum Problem extends KernelProblem derives CanEqual:
    case Claimed(kind: Reference.Kind)

    def outcome: Outcome = this match
      case Claimed(_) => Outcome.Fault

  final class InMemory(kind: Reference.Kind, items: AtomicReference[Vector[Unread]]) extends Readable:
    def kinds: Set[Reference.Kind] = Set(kind)

    private def changed(change: Vector[Unread] => Vector[Unread]): Unit =
      val _ = items.updateAndGet(kept => change(kept))

    def put(unread: Unread): Unit =
      changed(kept => kept.filterNot(_.reference.key == unread.reference.key) :+ unread)

    def rename(from: Reference.Key, to: Reference.Key): Unit =
      changed(kept =>
        kept.map(unread =>
          if unread.reference.key == from then unread.modify(_.reference).using(renamed(_, to)) else unread
        )
      )

    def remove(key: Reference.Key): Unit = changed(kept => kept.filterNot(_.reference.key == key))

    def unread(kind: Reference.Kind, read: Set[Reference], page: Paging): Either[Problems, Paging.Paged[Unread]] =
      val keys = read.map(_.key)
      val uids = read.flatMap(_.uid)
      Right(
        page.of(
          items
            .get()
            .filterNot(unread => keys.contains(unread.reference.key) || unread.reference.uid.exists(uids.contains))
            .sorted(using Unread.byTitle)
        )
      )

    private def renamed(reference: Reference, to: Reference.Key): Reference =
      Reference(reference.kind, to, reference.uid)
