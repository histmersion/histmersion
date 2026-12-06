package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec

trait Referable:
  def kinds: Set[Reference.Kind]
  def resolve(kind: Reference.Kind, key: Reference.Key): Either[Problems, Option[Reference]]
  def describe(references: Set[Reference]): Either[Problems, Map[Reference, Referable.Described]]

object Referable:
  type Removed = Removed.T
  object Removed extends Newtype[Instant, Pure]:
    def of(clock: Clock): Removed = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

  enum State derives CanEqual:
    case Live
    case Renamed(now: Reference.Key)
    case MergedInto(reference: Reference)
    case Deleted(at: Removed)

  final case class Described(key: Reference.Key, title: Option[Reference.Label], state: State)

  enum Problem extends KernelProblem derives CanEqual:
    case Claimed(kind: Reference.Kind)

    def outcome: Outcome = this match
      case Claimed(_) => Outcome.Fault

  final case class Kept(uid: Option[Id[Record]], title: Reference.Label)

  final case class Known(live: Map[Reference.Key, Kept], aliases: Map[Reference.Key, Reference.Key])

  trait Owner:
    def kind: Reference.Kind
    def known(keys: Set[Reference.Key], uids: Set[Id[Record]]): Either[Problems, Known]

  final case class Records(
      live: Map[Reference.Key, Kept],
      aliases: Map[Reference.Key, Reference.Key],
      redirects: Map[Id[Record], Id[Record]],
      tombstones: Map[Id[Record], Removed]
  ):
    def lookup(kind: Reference.Kind, key: Reference.Key): Option[Reference] =
      live
        .get(key)
        .orElse(aliases.get(key).flatMap(live.get))
        .map(kept => Reference(kind, key, kept.uid))

    def described(reference: Reference): Option[Described] = reference.uid match
      case Some(uid) =>
        byUid(uid).map((key, kept) => current(reference, key, kept)).orElse(gone(reference, uid))
      case None =>
        live
          .get(reference.key)
          .map(kept => Described(key = reference.key, title = Some(kept.title), state = State.Live))
          .orElse(
            aliases
              .get(reference.key)
              .flatMap(now =>
                live.get(now).map(kept => Described(key = now, title = Some(kept.title), state = State.Renamed(now)))
              )
          )

    private def byUid(uid: Id[Record]): Option[(Reference.Key, Kept)] = live.find((_, kept) => kept.uid.contains(uid))

    private def current(reference: Reference, key: Reference.Key, kept: Kept): Described =
      Described(
        key = key,
        title = Some(kept.title),
        state = if key == reference.key then State.Live else State.Renamed(key)
      )

    private def gone(reference: Reference, uid: Id[Record]): Option[Described] =
      val last = Records.followed(redirects, uid)
      byUid(last).filter(_ => last != uid) match
        case Some((key, kept)) =>
          Some(
            Described(
              key = key,
              title = Some(kept.title),
              state = State.MergedInto(Reference(reference.kind, key, Some(last)))
            )
          )
        case None =>
          tombstones
            .get(last)
            .orElse(tombstones.get(uid))
            .map(at => Described(key = reference.key, title = None, state = State.Deleted(at)))

  object Records:
    def empty: Records = Records(live = Map.empty, aliases = Map.empty, redirects = Map.empty, tombstones = Map.empty)

    def of(known: Known, fates: Record.Fates): Records =
      Records(live = known.live, aliases = known.aliases, redirects = fates.redirects, tombstones = fates.tombstones)

    def followed(redirects: Map[Id[Record], Id[Record]], uid: Id[Record]): Id[Record] =
      @tailrec def loop(at: Id[Record], hops: Int): Id[Record] = redirects.get(at) match
        case Some(next) if hops < Record.Fates.hops => loop(next, hops + 1)
        case Some(_) | None                         => at
      loop(uid, 0)

  final class Recorded(owner: Owner, records: RecordService) extends Referable:
    def kinds: Set[Reference.Kind] = Set(owner.kind)

    def resolve(kind: Reference.Kind, key: Reference.Key): Either[Problems, Option[Reference]] =
      owner.known(Set(key), Set.empty).map(known => Records.of(known, Record.Fates.none).lookup(kind, key))

    def describe(references: Set[Reference]): Either[Problems, Map[Reference, Described]] =
      val uids = references.flatMap(_.uid)
      for
        fates <- records.fates(uids)
        known <- owner.known(references.map(_.key), uids ++ uids.map(Records.followed(fates.redirects, _)))
      yield
        val kept = Records.of(known, fates)
        references.flatMap(reference => kept.described(reference).map(reference -> _)).toMap

  final class InMemory(kind: Reference.Kind, records: AtomicReference[Records]) extends Referable:
    def kinds: Set[Reference.Kind] = Set(kind)

    private def changed(change: Records => Records): Unit =
      val _ = records.updateAndGet(kept => change(kept))

    def put(key: Reference.Key, title: Reference.Label, uid: Option[Id[Record]]): Unit =
      changed(kept => kept.modify(_.live).using(_.updated(key, Kept(uid, title))))

    def rename(from: Reference.Key, to: Reference.Key): Unit =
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

    def merge(from: Reference.Key, into: Reference.Key): Unit =
      changed(kept =>
        kept.live
          .get(from)
          .flatMap(_.uid)
          .zip(kept.live.get(into).flatMap(_.uid))
          .fold(kept)((gone, survivor) =>
            kept.modify(_.live).using(_.removed(from)).modify(_.redirects).using(_.updated(gone, survivor))
          )
      )

    def delete(key: Reference.Key, at: Removed): Unit =
      changed(kept =>
        kept
          .modify(_.live)
          .using(_.removed(key))
          .modify(_.tombstones)
          .using(tombstones => kept.live.get(key).flatMap(_.uid).fold(tombstones)(uid => tombstones.updated(uid, at)))
      )

    def resolve(kind: Reference.Kind, key: Reference.Key): Either[Problems, Option[Reference]] =
      Right(records.get().lookup(kind, key))

    def describe(references: Set[Reference]): Either[Problems, Map[Reference, Described]] =
      val kept = records.get()
      Right(references.flatMap(reference => kept.described(reference).map(reference -> _)).toMap)
