package com.histmersion
package util.data.exchange

import scala.annotation.tailrec
import com.histmersion.api.given
import com.histmersion.api.exchange.Bundle
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

object BundlePlan:
  enum EntityOwnBundle derives CanEqual:
    case OwnBundle, SharedBundle
  object EntityOwnBundle extends TwoCases[EntityOwnBundle]:
    extension (entityOwnBundle: EntityOwnBundle) def entityOwnBundle: Boolean = entityOwnBundle == OwnBundle
  enum TombstoneOwnBundle derives CanEqual:
    case OwnBundle, SharedBundle
  object TombstoneOwnBundle extends TwoCases[TombstoneOwnBundle]:
    extension (tombstoneOwnBundle: TombstoneOwnBundle) def tombstoneOwnBundle: Boolean = tombstoneOwnBundle == OwnBundle

  type Rev = Rev.T
  object Rev extends Newtype[String, Pure]:
    def of(stamped: BundleFormat.Stamped): Rev = Rev(stamped.rev)

  enum Decision derives CanEqual:
    case Insert, FastForward, Unchanged, KeepLocal, Conflict, SkipDeleted, Delete, RecordTombstone

    case Kept

    case Skip

    case Held

    def writes: Boolean = this match
      case Insert | FastForward | Delete => true
      case _                             => false

  val DeletedRev = "deleted"

  final case class Ledger(foreignRev: Ledger.ForeignRev, localRevAfter: Option[Ledger.LocalRevAfter])

  object Ledger:
    export BundlePlan.{Rev as ForeignRev, Rev as LocalRevAfter}

  final case class Local(rev: Option[Local.Rev], tombstoned: Local.Tombstoned, ledger: Option[Ledger])

  object Local:
    export BundlePlan.Rev
    enum Tombstoned derives CanEqual:
      case Tombstoned, Live
    object Tombstoned extends TwoCases[Tombstoned]:
      extension (tombstoned: Tombstoned) def tombstoned: Boolean = tombstoned == Tombstoned

    val absent: Local = Local(None, tombstoned = Tombstoned.Live, None)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def entity(foreignRev: Ledger.ForeignRev, local: Local, ownBundle: EntityOwnBundle): Decision =
    entity(foreignRev, foreignRev, local, ownBundle)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def entity(
      foreignRev: Ledger.ForeignRev,
      localizedRev: Local.Rev,
      local: Local,
      ownBundle: EntityOwnBundle
  ): Decision =
    local.rev match
      case Some(r) if r == localizedRev                                => Decision.Unchanged
      case Some(_) if ownBundle.entityOwnBundle                        => Decision.KeepLocal
      case Some(_) if local.ledger.exists(_.foreignRev == foreignRev)  => Decision.KeepLocal
      case Some(r) if local.ledger.exists(_.localRevAfter.contains(r)) => Decision.FastForward
      case Some(_)                                                     => Decision.Conflict
      case None if local.tombstoned.tombstoned                         => Decision.SkipDeleted
      case None                                                        => Decision.Insert

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def tombstone(local: Local, ownBundle: TombstoneOwnBundle): Decision =
    local.rev match
      case Some(_) if ownBundle.tombstoneOwnBundle => Decision.KeepLocal
      case Some(_) if local.ledger.exists(l => l.foreignRev.value == DeletedRev && l.localRevAfter.isEmpty) =>
        Decision.KeepLocal
      case Some(r) if local.ledger.exists(_.localRevAfter.contains(r)) => Decision.Delete
      case Some(_)                                                     => Decision.Conflict
      case None if local.tombstoned.tombstoned                         => Decision.Unchanged
      case None                                                        => Decision.RecordTombstone

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def counts(kind: Bundle.Kind, ds: Iterable[Decision]): Bundle.KindCounts =
    val decisions = ds.iterator
    @tailrec def loop(
        inserted: Int,
        updated: Int,
        unchanged: Int,
        keptLocal: Int,
        conflicts: Int,
        deleted: Int,
        skippedDeleted: Int,
        held: Int
    ): Bundle.KindCounts =
      if !decisions.hasNext then
        Bundle.KindCounts(
          kind,
          Bundle.KindCounts.Inserted(inserted),
          Bundle.KindCounts.Updated(updated),
          Bundle.KindCounts.Unchanged(unchanged),
          Bundle.KindCounts.KeptLocal(keptLocal),
          Bundle.KindCounts.Conflicts(conflicts),
          Bundle.KindCounts.Deleted(deleted),
          Bundle.KindCounts.SkippedDeleted(skippedDeleted),
          held = Bundle.KindCounts.Held(held)
        )
      else
        decisions.next() match
          case Decision.Insert =>
            loop(inserted + 1, updated, unchanged, keptLocal, conflicts, deleted, skippedDeleted, held)
          case Decision.FastForward =>
            loop(inserted, updated + 1, unchanged, keptLocal, conflicts, deleted, skippedDeleted, held)
          case Decision.Unchanged | Decision.RecordTombstone =>
            loop(inserted, updated, unchanged + 1, keptLocal, conflicts, deleted, skippedDeleted, held)
          case Decision.KeepLocal | Decision.Kept | Decision.Skip =>
            loop(inserted, updated, unchanged, keptLocal + 1, conflicts, deleted, skippedDeleted, held)
          case Decision.Conflict =>
            loop(inserted, updated, unchanged, keptLocal, conflicts + 1, deleted, skippedDeleted, held)
          case Decision.Delete =>
            loop(inserted, updated, unchanged, keptLocal, conflicts, deleted + 1, skippedDeleted, held)
          case Decision.SkipDeleted =>
            loop(inserted, updated, unchanged, keptLocal, conflicts, deleted, skippedDeleted + 1, held)
          case Decision.Held =>
            loop(inserted, updated, unchanged, keptLocal, conflicts, deleted, skippedDeleted, held + 1)
    loop(0, 0, 0, 0, 0, 0, 0, 0)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def ledgerAfter(d: Decision, foreignRev: Ledger.ForeignRev, tombstone: Local.Tombstoned): Option[Ledger] =
    ledgerAfter(d, foreignRev, foreignRev, None, tombstone)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def ledgerAfter(
      d: Decision,
      foreignRev: Ledger.ForeignRev,
      localizedRev: Ledger.LocalRevAfter,
      localRev: Option[Ledger.LocalRevAfter],
      tombstone: Local.Tombstoned
  ): Option[Ledger] =
    d match
      case Decision.Conflict | Decision.SkipDeleted | Decision.KeepLocal | Decision.Skip | Decision.Held => None
      case _ if tombstone.tombstoned                                   => Some(Ledger(foreignRev, None))
      case Decision.Kept                                               => Some(Ledger(foreignRev, localRev))
      case Decision.Insert | Decision.FastForward | Decision.Unchanged => Some(Ledger(foreignRev, Some(localizedRev)))
      case Decision.Delete | Decision.RecordTombstone                  => Some(Ledger(foreignRev, None))

  def cascade(
      decisions: Map[java.util.UUID, Decision],
      refs: List[BundleEntities.Reference],
      deletedHere: java.util.UUID => Boolean
  ): Map[java.util.UUID, Decision] =
    def gone(ds: Map[java.util.UUID, Decision])(u: java.util.UUID): Boolean =
      ds.get(u) match
        case Some(Decision.SkipDeleted) | Some(Decision.Delete) | Some(Decision.RecordTombstone) |
            Some(Decision.Skip) =>
          true
        case Some(_) => false
        case None    => deletedHere(u)
    def held(ds: Map[java.util.UUID, Decision])(u: java.util.UUID): Boolean = ds.get(u).contains(Decision.Held)
    def writing(ds: Map[java.util.UUID, Decision])(u: java.util.UUID): Boolean =
      ds.get(u).exists(d => d == Decision.Insert || d == Decision.FastForward)
    // every round turns at least one writing line into a non-writing one, so it ends within
    // `decisions.size` rounds
    @annotation.tailrec
    def loop(ds: Map[java.util.UUID, Decision]): Map[java.util.UUID, Decision] =
      val needing = refs.filter(r => r.required && writing(ds)(r.owner))
      val skip = needing.filter(r => gone(ds)(r.uid)).map(_.owner).toSet
      val hold = needing.filter(r => held(ds)(r.uid)).map(_.owner).toSet -- skip
      if skip.isEmpty && hold.isEmpty then ds
      else loop(ds ++ skip.map(_ -> Decision.SkipDeleted) ++ hold.map(_ -> Decision.Held))
    loop(decisions)
