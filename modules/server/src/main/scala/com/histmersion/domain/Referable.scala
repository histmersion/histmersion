package com.histmersion
package domain
import com.histmersion.util.problem.{Legacy, Problem}

import hearth.kindlings.optics.syntax.*

import com.histmersion.domain.Title

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

trait Referable:
  def kinds: Set[ItemKind]

  def resolve(kind: ItemKind, key: ItemKey): Either[Problem, ItemRef]

  def describe(refs: Set[ItemRef]): Map[ItemRef, Described]

object Referable:

  final class InMemory(kind: ItemKind, records: AtomicReference[Records] = AtomicReference(Records()))
      extends Referable:
    val kinds: Set[ItemKind] = Set(kind)

    def put(key: ItemKey, title: Title, uid: Option[ItemUid]): Unit =
      records.updateAndGet(r => r.modify(_.live).setTo(r.live + (key -> Record(uid, title)))): Unit

    @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
    def rename(from: ItemKey, to: ItemKey): Unit =
      records.updateAndGet { r =>
        r.live.get(from).fold(r)(rec => r.copy(live = r.live - from + (to -> rec), aliases = r.aliases + (from -> to)))
      }: Unit

    def merge(from: ItemKey, into: ItemKey): Unit =
      records.updateAndGet { r =>
        (r.live.get(from), r.live.get(into)) match
          case (Some(gone), Some(kept)) =>
            val redirect = gone.uid.zip(kept.uid).toMap
            r.modify(_.live).setTo(r.live - from).modify(_.redirects).setTo(r.redirects ++ redirect)
          case _ => r
      }: Unit

    @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
    def delete(key: ItemKey, at: Instant): Unit =
      records.updateAndGet { r =>
        r.live.get(key).fold(r)(rec => r.copy(live = r.live - key, tombstones = r.tombstones ++ rec.uid.map(_ -> at)))
      }: Unit

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
    def resolve(kind: ItemKind, key: ItemKey): Either[Problem, ItemRef] =
      val r = records.get
      r.live
        .get(key)
        .map(rec => ItemRef(kind, key, rec.uid))
        .orElse(r.aliases.get(key).flatMap(r.live.get).map(rec => ItemRef(kind, key, rec.uid)))
        .toRight(Problem.Unclassified(Legacy.Text(s"no ${kind.value} '${key.value}'")))

    def describe(refs: Set[ItemRef]): Map[ItemRef, Described] =
      val r = records.get
      refs.flatMap(ref => r.describe(ref).map(ref -> _)).toMap

  final case class Record(uid: Option[ItemUid], title: Title)

  final case class Records(
      live: Map[ItemKey, Record] = Map.empty,
      aliases: Map[ItemKey, ItemKey] = Map.empty,
      redirects: Map[ItemUid, ItemUid] = Map.empty,
      tombstones: Map[ItemUid, Instant] = Map.empty
  ):
    private def byUid(uid: ItemUid): Option[(ItemKey, Record)] = live.find(_._2.uid.contains(uid))

    private def redirected(uid: ItemUid, hops: Int): Option[ItemUid] =
      @scala.annotation.tailrec
      def last(at: ItemUid, hops: Int): ItemUid = redirects.get(at) match
        case Some(next) if hops < Records.MaxHops => last(next, hops + 1)
        case _                                    => at
      redirects.get(uid).map(last(_, hops + 1))

    def describe(ref: ItemRef): Option[Described] = ref.uid match
      case Some(uid) =>
        byUid(uid) match
          case Some((key, rec)) =>
            Some(Described(key, Some(rec.title), if key == ref.key then RecordState.Live else RecordState.Renamed(key)))
          case None =>
            val merged = redirected(uid, 0).flatMap(to => byUid(to).map((key, rec) => (to, key, rec)))
            merged match
              case Some((to, key, rec)) =>
                Some(Described(key, Some(rec.title), RecordState.MergedInto(ItemRef(ref.kind, key, Some(to)))))
              case None =>
                (redirected(uid, 0).toList :+ uid)
                  .flatMap(tombstones.get)
                  .headOption
                  .map(at => Described(ref.key, None, RecordState.Deleted(at)))
      case None =>
        live
          .get(ref.key)
          .map(rec => Described(ref.key, Some(rec.title), RecordState.Live))
          .orElse(
            aliases
              .get(ref.key)
              .flatMap(k => live.get(k).map(rec => Described(k, Some(rec.title), RecordState.Renamed(k))))
          )

  object Records:

    val MaxHops = 16
