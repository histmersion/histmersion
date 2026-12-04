package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.{Newtype, Words}
import com.histmersion.util.identity.Record
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec

trait Referable:
  def kinds: Set[Target.Kind]
  def resolve(kind: Target.Kind, key: Target.Key): Either[Problems, Option[Target.Item]]
  def describe(items: Set[Target.Item]): Either[Problems, Map[Target.Item, Referable.Described]]

object Referable:
  type Removed = Removed.T
  object Removed extends Newtype[Instant, Pure]:
    def of(clock: Clock): Removed = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

  enum State derives CanEqual:
    case Live
    case Renamed(now: Target.Key)
    case MergedInto(item: Target.Item)
    case Deleted(at: Removed)

  final case class Described(key: Target.Key, title: Option[Target.Label], state: State)

  final case class Shown(target: Target, title: Option[Target.Label], state: State)

  object Shown:
    extension (shown: Shown)
      def texts: Vector[Words.Text] =
        shown.title.map(Words.text(_)).toVector ++ Target.item(shown.target).map(item => Words.text(item.key))

    def of(target: Target, stored: Option[Target.Label], described: Map[Target.Item, Described]): Shown =
      target match
        case Target.Item(kind, key, uid) =>
          described.get(Target.Item(kind, key, uid)) match
            case None                               => Shown(target = target, title = stored, state = State.Live)
            case Some(Described(now, title, state)) =>
              Shown(target = Target.Item(kind, now, uid), title = title.orElse(stored), state = state)
        case Target.Point(_, _, _) | Target.View(_, _, _, _) | Target.Span(_) =>
          Shown(target = target, title = stored, state = State.Live)

  enum Problem extends KernelProblem derives CanEqual:
    case Claimed(kind: Target.Kind)

    def outcome: Outcome = this match
      case Claimed(_) => Outcome.Fault

  final case class Kept(uid: Option[Id[Record]], title: Target.Label)

  final case class Records(
      live: Map[Target.Key, Kept],
      aliases: Map[Target.Key, Target.Key],
      redirects: Map[Id[Record], Id[Record]],
      tombstones: Map[Id[Record], Removed]
  ):
    def lookup(kind: Target.Kind, key: Target.Key): Option[Target.Item] =
      live
        .get(key)
        .orElse(aliases.get(key).flatMap(live.get))
        .map(kept => Target.Item(kind, key, kept.uid))

    def described(item: Target.Item): Option[Described] = item.uid match
      case Some(uid) => byUid(uid).map((key, kept) => current(item, key, kept)).orElse(gone(item, uid))
      case None      =>
        live
          .get(item.key)
          .map(kept => Described(key = item.key, title = Some(kept.title), state = State.Live))
          .orElse(
            aliases
              .get(item.key)
              .flatMap(now =>
                live.get(now).map(kept => Described(key = now, title = Some(kept.title), state = State.Renamed(now)))
              )
          )

    private def byUid(uid: Id[Record]): Option[(Target.Key, Kept)] = live.find((_, kept) => kept.uid.contains(uid))

    private def current(item: Target.Item, key: Target.Key, kept: Kept): Described =
      Described(key = key, title = Some(kept.title), state = if key == item.key then State.Live else State.Renamed(key))

    private def gone(item: Target.Item, uid: Id[Record]): Option[Described] =
      val last = Records.followed(redirects, uid)
      byUid(last).filter(_ => last != uid) match
        case Some((key, kept)) =>
          Some(
            Described(
              key = key,
              title = Some(kept.title),
              state = State.MergedInto(Target.Item(item.kind, key, Some(last)))
            )
          )
        case None =>
          tombstones
            .get(last)
            .orElse(tombstones.get(uid))
            .map(at => Described(key = item.key, title = None, state = State.Deleted(at)))

  object Records:
    def empty: Records = Records(live = Map.empty, aliases = Map.empty, redirects = Map.empty, tombstones = Map.empty)

    private def maxHops: Int = 16

    def followed(redirects: Map[Id[Record], Id[Record]], uid: Id[Record]): Id[Record] =
      @tailrec def loop(at: Id[Record], hops: Int): Id[Record] = redirects.get(at) match
        case Some(next) if hops < maxHops => loop(next, hops + 1)
        case Some(_) | None               => at
      loop(uid, 0)

  final class InMemory(kind: Target.Kind, records: AtomicReference[Records]) extends Referable:
    def kinds: Set[Target.Kind] = Set(kind)

    private def changed(change: Records => Records): Unit =
      val _ = records.updateAndGet(kept => change(kept))

    def put(key: Target.Key, title: Target.Label, uid: Option[Id[Record]]): Unit =
      changed(kept => kept.modify(_.live).using(_.updated(key, Kept(uid, title))))

    def rename(from: Target.Key, to: Target.Key): Unit =
      changed(kept =>
        kept.live.get(from) match
          case Some(record) =>
            kept
              .modify(_.live)
              .using(_.removed(from).updated(to, record))
              .modify(_.aliases)
              .using(_.updated(from, to))
          case None => kept
      )

    def merge(from: Target.Key, into: Target.Key): Unit =
      changed(kept =>
        kept.live
          .get(from)
          .flatMap(_.uid)
          .zip(kept.live.get(into).flatMap(_.uid))
          .fold(kept)((gone, survivor) =>
            kept.modify(_.live).using(_.removed(from)).modify(_.redirects).using(_.updated(gone, survivor))
          )
      )

    def delete(key: Target.Key, at: Removed): Unit =
      changed(kept =>
        kept
          .modify(_.live)
          .using(_.removed(key))
          .modify(_.tombstones)
          .using(tombstones => kept.live.get(key).flatMap(_.uid).fold(tombstones)(uid => tombstones.updated(uid, at)))
      )

    def resolve(kind: Target.Kind, key: Target.Key): Either[Problems, Option[Target.Item]] =
      Right(records.get().lookup(kind, key))

    def describe(items: Set[Target.Item]): Either[Problems, Map[Target.Item, Described]] =
      val kept = records.get()
      Right(items.flatMap(item => kept.described(item).map(item -> _)).toMap)
