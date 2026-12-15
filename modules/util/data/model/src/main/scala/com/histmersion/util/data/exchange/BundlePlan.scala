package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import kernel.Newtype
import util.identity.Record

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class BundlePlan(foreign: BundlePlan.Rev, localized: BundlePlan.Rev, local: BundlePlan.Local):
  def entity(membership: BundlePlan.Membership): BundlePlan.Decision =
    import BundlePlan.Decision
    local.rev match
      case Some(rev) if rev == localized                           => Decision.Unchanged
      case Some(_) if membership == BundlePlan.Membership.Own      => Decision.KeepLocal
      case Some(_) if local.ledger.exists(_.foreign == foreign)    => Decision.KeepLocal
      case Some(rev) if local.ledger.exists(_.after.contains(rev)) => Decision.FastForward
      case Some(_)                                                 => Decision.Conflict
      case None if local.presence == BundlePlan.Presence.Deleted   => Decision.SkipDeleted
      case None                                                    => Decision.Insert

object BundlePlan:
  type Rev = Rev.T
  object Rev extends Newtype[String, Pure]:
    def deleted: Rev = Rev("deleted")

  enum Membership derives CanEqual:
    case Own, Shared

  enum Presence derives CanEqual:
    case Live, Deleted

  enum Effect derives CanEqual:
    case WriteRow, LeaveRow

  enum Decision derives CanEqual:
    case Insert, FastForward, Unchanged, KeepLocal, Conflict, SkipDeleted, Delete, RecordTombstone, Kept, Skip, Held

    def effect: Effect = this match
      case Insert | FastForward | Delete                                                         => Effect.WriteRow
      case Unchanged | KeepLocal | Conflict | SkipDeleted | RecordTombstone | Kept | Skip | Held => Effect.LeaveRow

    def ledger(foreign: Rev, localized: Rev, local: Option[Rev], presence: Presence): Option[Ledger] = this match
      case Conflict | SkipDeleted | KeepLocal | Skip | Held => None
      case _ if presence == Presence.Deleted                => Some(Ledger(foreign, None))
      case Kept                                             => Some(Ledger(foreign, local))
      case Insert | FastForward | Unchanged                 => Some(Ledger(foreign, Some(localized)))
      case Delete | RecordTombstone                         => Some(Ledger(foreign, None))

  final case class Ledger(foreign: Rev, after: Option[Rev]) derives CanEqual

  final case class Local(rev: Option[Rev], presence: Presence, ledger: Option[Ledger]) derives CanEqual:
    def tombstone(membership: Membership): Decision = rev match
      case Some(_) if membership == Membership.Own                                                => Decision.KeepLocal
      case Some(_) if ledger.exists(value => value.foreign == Rev.deleted && value.after.isEmpty) =>
        Decision.KeepLocal
      case Some(current) if ledger.exists(_.after.contains(current)) => Decision.Delete
      case Some(_)                                                   => Decision.Conflict
      case None if presence == Presence.Deleted                      => Decision.Unchanged
      case None                                                      => Decision.RecordTombstone

  object Local:
    def absent: Local = Local(None, Presence.Live, None)

  final case class Dependency(owner: Id[Record], target: Id[Record], requirement: Requirement) derives CanEqual

  enum Requirement derives CanEqual:
    case Required, Optional

  def cascaded(
      decisions: Map[Id[Record], Decision],
      dependencies: Vector[Dependency],
      deleted: Set[Id[Record]]
  ): Map[Id[Record], Decision] =
    def gone(current: Map[Id[Record], Decision], uid: Id[Record]): Boolean = current.get(uid) match
      case Some(Decision.SkipDeleted | Decision.Delete | Decision.RecordTombstone | Decision.Skip) => true
      case Some(_)                                                                                 => false
      case None                                                                                    => deleted(uid)
    @tailrec def propagate(current: Map[Id[Record], Decision]): Map[Id[Record], Decision] =
      val required = dependencies.filter(dependency =>
        dependency.requirement == Requirement.Required &&
          current.get(dependency.owner).exists(value => value == Decision.Insert || value == Decision.FastForward)
      )
      val skip = required.filter(dependency => gone(current, dependency.target)).map(_.owner).toSet
      val held =
        required.filter(dependency => current.get(dependency.target).contains(Decision.Held)).map(_.owner).toSet -- skip
      if skip.isEmpty && held.isEmpty then current
      else propagate(current ++ skip.map(_ -> Decision.SkipDeleted) ++ held.map(_ -> Decision.Held))
    propagate(decisions)
