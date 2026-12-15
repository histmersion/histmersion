package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import kernel.Newtype
import util.data.verified.exchange.{Ancestry, Mapping}
import util.identity.Record

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class BundlePlan(foreign: BundlePlan.Rev, localized: BundlePlan.Rev, local: BundlePlan.Local):
  def entity(membership: BundlePlan.Membership): BundlePlan.Decision =
    BundlePlan.decided(this, membership, tombstone = false)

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
    def tombstone(membership: Membership): Decision =
      decided(BundlePlan(foreign = Rev.deleted, localized = Rev.deleted, this), membership, tombstone = true)

  object Local:
    def absent: Local = Local(None, Presence.Live, None)

  private def decided(plan: BundlePlan, membership: Membership, tombstone: Boolean): Decision =
    val local = plan.local
    val revisions = (Vector(plan.foreign, plan.localized) ++ local.rev ++ local.ledger.map(_.foreign) ++
      local.ledger.flatMap(_.after)).distinct.sorted
    val keys = revisions.zipWithIndex.map((revision, index) => revision -> Mapping.Key(BigInt(index))).toMap
    def revision(value: Option[Rev]): Ancestry.Revision =
      value.fold[Ancestry.Revision](Ancestry.Revision.Absent)(value => Ancestry.Revision.Present(keys(value)))
    val input = Ancestry(
      foreign = keys(plan.foreign),
      localized = keys(plan.localized),
      current = revision(local.rev),
      previous = revision(local.ledger.map(_.foreign)),
      after = revision(local.ledger.flatMap(_.after)),
      own = membership == Membership.Own,
      deleted = local.presence == Presence.Deleted,
      tombstone = tombstone
    )
    Ancestry.decide(input) match
      case Ancestry.Decision.Insert          => Decision.Insert
      case Ancestry.Decision.FastForward     => Decision.FastForward
      case Ancestry.Decision.Unchanged       => Decision.Unchanged
      case Ancestry.Decision.KeepLocal       => Decision.KeepLocal
      case Ancestry.Decision.Conflict        => Decision.Conflict
      case Ancestry.Decision.SkipDeleted     => Decision.SkipDeleted
      case Ancestry.Decision.Delete          => Decision.Delete
      case Ancestry.Decision.RecordTombstone => Decision.RecordTombstone

  final case class Dependency(owner: Id[Record], target: Id[Record], requirement: Requirement) derives CanEqual

  final case class Line(
      kind: Kind,
      foreign: Id[Record],
      uid: Id[Record],
      label: PlanRelabels.Label,
      foreignRev: Rev,
      rev: Rev,
      presence: Presence,
      source: Option[Id[Record]],
      dependencies: Vector[Dependency],
      payload: Bundle.Payload
  ) derives CanEqual

  final case class Row(line: Line, localRev: Option[Rev], decision: Decision) derives CanEqual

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
