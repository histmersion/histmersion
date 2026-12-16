package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import util.identity.Record

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.util.UUID

final class BundlePlanSuite extends FunSuite:
  import BundlePlan.{Decision, Ledger, Local, Membership, Presence, Rev}

  private val before = Rev("before")
  private val changed = Rev("changed")
  private val localized = Rev("localized")
  final private case class Generated(plan: BundlePlan, membership: Membership, permutation: Vector[Rev])

  test("only inserts, fast-forwards and deletes change a row"):
    Decision.values.toVector.foreach { decision =>
      val expected = if Set(Decision.Insert, Decision.FastForward, Decision.Delete)(decision) then
        BundlePlan.Effect.WriteRow
      else BundlePlan.Effect.LeaveRow
      assertEquals(decision.effect, expected)
    }

  test("localized equality precedes own-instance and ledger decisions"):
    val local = Local(Some(localized), Presence.Live, None)
    assertEquals(BundlePlan(foreign = changed, localized = localized, local).entity(Membership.Own), Decision.Unchanged)
    assertEquals(
      BundlePlan(foreign = changed, localized = localized, local).entity(Membership.Shared),
      Decision.Unchanged
    )

  test("unchanged foreign revisions keep local changes and unchanged local revisions fast-forward"):
    val known = Ledger(foreign = before, after = Some(localized))
    val local = Local(Some(localized), Presence.Live, Some(known))
    assertEquals(
      BundlePlan(foreign = changed, localized = changed, local).entity(Membership.Shared),
      Decision.FastForward
    )
    val edited = Local(Some(changed), Presence.Live, Some(known))
    assertEquals(BundlePlan(foreign = before, localized = before, edited).entity(Membership.Shared), Decision.KeepLocal)
    assertEquals(
      BundlePlan(foreign = localized, localized = localized, edited).entity(Membership.Shared),
      Decision.Conflict
    )
    assertEquals(
      BundlePlan(foreign = localized, localized = localized, edited).entity(Membership.Own),
      Decision.KeepLocal
    )

  test("absent records insert and local tombstones prevent resurrection"):
    assertEquals(
      BundlePlan(foreign = changed, localized = changed, Local.absent).entity(Membership.Shared),
      Decision.Insert
    )
    assertEquals(
      BundlePlan(foreign = changed, localized = changed, Local(None, Presence.Deleted, None)).entity(Membership.Shared),
      Decision.SkipDeleted
    )

  test("deletion conflicts preserve independent local changes and remembered refusals"):
    val known = Ledger(foreign = before, after = Some(before))
    assertEquals(Local(Some(before), Presence.Live, Some(known)).tombstone(Membership.Shared), Decision.Delete)
    assertEquals(Local(Some(changed), Presence.Live, Some(known)).tombstone(Membership.Shared), Decision.Conflict)
    assertEquals(Local(Some(before), Presence.Live, Some(known)).tombstone(Membership.Own), Decision.KeepLocal)
    val refused = Ledger(foreign = Rev.deleted, after = None)
    assertEquals(Local(Some(before), Presence.Live, Some(refused)).tombstone(Membership.Shared), Decision.KeepLocal)
    assertEquals(Local.absent.tombstone(Membership.Shared), Decision.RecordTombstone)
    assertEquals(Local(None, Presence.Deleted, None).tombstone(Membership.Shared), Decision.Unchanged)

  test("ledger entries retain raw foreign and localized revisions with the kept local revision"):
    assertEquals(
      Decision.FastForward.ledger(foreign = changed, localized = localized, local = Some(before), Presence.Live),
      Some(Ledger(foreign = changed, after = Some(localized)))
    )
    assertEquals(
      Decision.Kept.ledger(foreign = changed, localized = localized, local = Some(before), Presence.Live),
      Some(Ledger(foreign = changed, after = Some(before)))
    )
    Vector(Decision.Conflict, Decision.SkipDeleted, Decision.KeepLocal, Decision.Skip, Decision.Held).foreach {
      decision =>
        assertEquals(
          decision.ledger(foreign = changed, localized = localized, local = Some(before), Presence.Live),
          None
        )
    }

  test("required descendants cascade to a fixed point while optional links remain writable"):
    val ids = Vector.tabulate(5)(index => Id.of[Record](new UUID(0L, index.toLong)))
    val initial = Map(
      ids(0) -> Decision.Skip,
      ids(1) -> Decision.Insert,
      ids(2) -> Decision.FastForward,
      ids(3) -> Decision.Insert,
      ids(4) -> Decision.Held
    )
    val dependencies = Vector(
      BundlePlan.Dependency(owner = ids(2), target = ids(1), BundlePlan.Requirement.Required),
      BundlePlan.Dependency(owner = ids(1), target = ids(0), BundlePlan.Requirement.Required),
      BundlePlan.Dependency(owner = ids(3), target = ids(0), BundlePlan.Requirement.Optional)
    )
    val expected = initial.updated(ids(1), Decision.SkipDeleted).updated(ids(2), Decision.SkipDeleted)
    assertEquals(BundlePlan.cascaded(initial, dependencies, Set.empty), expected)
    assertEquals(BundlePlan.cascaded(initial, dependencies.reverse, Set.empty), expected)
    assertEquals(BundlePlan.cascaded(expected, dependencies, Set.empty), expected)

  test("generated ancestry decisions survive revision relabeling and repeated evaluation"):
    val palette = Vector(before, changed, localized, Rev.deleted)
    val value = Gen.oneOf(palette)
    val ledger = Gen.option(for
      foreign <- value
      after <- Gen.option(value)
    yield Ledger(foreign, after))
    val state: Gen[Generated] = for
      foreign <- value
      translated <- value
      current <- Gen.option(value)
      remembered <- ledger
      presence <- Gen.oneOf(Presence.values.toVector)
      membership <- Gen.oneOf(Membership.values.toVector)
      permutation <- Gen.pick(3, palette.take(3)).map(_.toVector)
    yield Generated(
      BundlePlan(foreign = foreign, localized = translated, Local(current, presence, remembered)),
      membership,
      permutation
    )
    val law = Prop.forAll(state) { generated =>
      val plan = generated.plan
      val membership = generated.membership
      val permutation = generated.permutation
      val mapped = (palette.take(3).zip(permutation) :+ (Rev.deleted -> Rev.deleted)).toMap
      val local = plan.local
      val renamed = BundlePlan(
        foreign = mapped(plan.foreign),
        localized = mapped(plan.localized),
        Local(
          local.rev.map(mapped),
          local.presence,
          local.ledger.map(value => Ledger(mapped(value.foreign), value.after.map(mapped)))
        )
      )
      plan.entity(membership) == renamed.entity(membership) &&
      local.tombstone(membership) == renamed.local.tombstone(membership) &&
      plan.entity(membership) == plan.entity(membership)
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1000), law)
    assert(result.passed, result.toString)
