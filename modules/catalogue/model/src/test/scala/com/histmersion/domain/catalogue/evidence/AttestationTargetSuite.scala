package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event

import munit.FunSuite

final class AttestationTargetSuite extends FunSuite:
  private val old = Event.Citekey.lifted("zqatt2000_old")
  private val them = Event.Citekey.lifted("zqatt2001_other")
  private val next = Event.Citekey.lifted("zqatt2002_new")

  private def target(raw: String): Attestation.TargetId = Attestation.TargetId.lifted(raw)

  private def goes(targetType: Attestation.TargetType, raw: String): Boolean =
    Attestation.SourceReferences.goesWith(targetType, target(raw), old)

  private def renamed(targetType: Attestation.TargetType, raw: String): Option[Attestation.TargetId] =
    Attestation.SourceReferences.renamedTarget(targetType, target(raw), from = old, to = next)

  test("a target goes with a source: its findings, its outgoing edges and the dating tokens naming it"):
    assert(goes(Attestation.TargetType.Finding, "zqatt2000_old#3"))
    assert(!goes(Attestation.TargetType.Finding, "zqatt2000_oldx#3"))
    assert(goes(Attestation.TargetType.Edge, "zqatt2000_old|zqatt2001_other|challenges"))
    assert(!goes(Attestation.TargetType.Edge, "zqatt2001_other|zqatt2000_old|challenges"))
    assert(goes(Attestation.TargetType.EventDating, "fall_of_troy|zqatt2000_old"))
    assert(!goes(Attestation.TargetType.EventDating, "fall_of_troy|zqatt2000_old_v2"))
    assert(!goes(Attestation.TargetType.Event, "zqatt2000_old"))
    assert(!goes(Attestation.TargetType.Place, "zqatt2000_old"))

  test("a rename rewrites only whole citekey tokens and finding prefixes"):
    assertEquals(renamed(Attestation.TargetType.Edge, "a|zqatt2000_old|b"), Some(target("a|zqatt2002_new|b")))
    assertEquals(renamed(Attestation.TargetType.EventDating, "zqatt2000_old_v2"), None)
    assertEquals(renamed(Attestation.TargetType.Edge, "xzqatt2000_old"), None)
    assertEquals(renamed(Attestation.TargetType.Edge, "zqatt2000_old-zqatt2000_old"), None)
    assertEquals(renamed(Attestation.TargetType.Finding, "zqatt2000_old#7"), Some(target("zqatt2002_new#7")))
    assertEquals(renamed(Attestation.TargetType.Event, "zqatt2000_old"), None)

  test("an attestation points at a source when another source's target goes with it"):
    val pointing = Attestation(
      id = Attestation.Id.lifted(1L),
      citekey = them,
      targetType = Attestation.TargetType.Finding,
      targetId = target("zqatt2000_old#1")
    )
    assert(Attestation.SourceReferences.pointing(pointing, old))
    assert(!Attestation.SourceReferences.pointing(pointing, them))
