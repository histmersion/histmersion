package com.histmersion
package domain.media.links

import domain.kernel.entity.Id
import util.identity.Record

import munit.FunSuite

import java.util.UUID

final class AssetLinkPlanSuite extends FunSuite:
  private def uid(number: Long): Id[Record] = Id.of[Record](UUID(0L, number))
  private def link(number: Long, asset: Long, target: AssetLinkPlan.Target): AssetLinkPlan.Link =
    AssetLinkPlan.Link(
      uid = uid(number),
      asset = uid(asset),
      relation = AssetLink.Relation.Depicts,
      kind = AssetLink.Kind.Place,
      target = target
    )

  test("equal labelled targets fold only after their asset identities fold"):
    val target = AssetLinkPlan.Target.Label(AssetLink.Key("place"))
    val local = Vector(link(number = 1L, asset = 10L, target))
    val incoming = Vector(link(number = 2L, asset = 20L, target))
    assertEquals(AssetLinkPlan.reconcile(local = local, incoming = incoming, Map.empty).folded, Map.empty)
    assertEquals(
      AssetLinkPlan.reconcile(local = local, incoming = incoming, Map(uid(20L) -> uid(10L))).folded,
      Map(uid(20L) -> uid(10L), uid(2L) -> uid(1L))
    )

  test("referable target folds are applied before semantic-link deduplication"):
    val local = Vector(link(number = 1L, asset = 10L, AssetLinkPlan.Target.Referable(uid(30L))))
    val incoming = Vector(link(number = 2L, asset = 20L, AssetLinkPlan.Target.Referable(uid(40L))))
    val folded = Map(uid(20L) -> uid(10L), uid(40L) -> uid(30L))
    assertEquals(
      AssetLinkPlan.reconcile(local = local, incoming = incoming, folded).folded,
      folded.updated(uid(2L), uid(1L))
    )

  test("different target forms and labels do not fold"):
    val local = Vector(link(number = 1L, asset = 10L, AssetLinkPlan.Target.Label(AssetLink.Key("place"))))
    val incoming = Vector(
      link(number = 2L, asset = 20L, AssetLinkPlan.Target.Label(AssetLink.Key("other"))),
      link(number = 3L, asset = 20L, AssetLinkPlan.Target.Referable(uid(30L)))
    )
    val folded = Map(uid(20L) -> uid(10L))
    assertEquals(AssetLinkPlan.reconcile(local = local, incoming = incoming, folded).folded, folded)

  test("duplicate matching local links choose their least UID deterministically"):
    val target = AssetLinkPlan.Target.Label(AssetLink.Key("place"))
    val local = Vector(link(number = 3L, asset = 10L, target), link(number = 1L, asset = 10L, target))
    val incoming = Vector(link(number = 2L, asset = 20L, target))
    assertEquals(
      AssetLinkPlan.reconcile(local = local, incoming = incoming, Map(uid(20L) -> uid(10L))).folded,
      Map(uid(20L) -> uid(10L), uid(2L) -> uid(1L))
    )
