package com.histmersion
package api.data.checks

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class LintFixedSuite extends FunSuite:
  private def pass(reindexed: Int, remaining: Int, removed: Int = 0, areas: Int = 0): Lint.Fixed =
    Lint.Fixed(
      applied = Vector(Lint.Applied("resolve-edges: 1")),
      edgesResolved = Lint.Count(1),
      sourcesReindexed = Lint.Count.lift.carried(Counted.of(reindexed)),
      chunksWritten = Lint.Count(2),
      remaining = Lint.Count.lift.carried(Counted.of(remaining)),
      findingsRegeocoded = Lint.Count(0),
      findingsPlaced = Lint.Count(1),
      placesReclassified = Lint.Count(0),
      placesMerged = Lint.Count(0),
      placesRelocated = Lint.Count(0),
      pointAreasRemoved = Lint.Count.lift.carried(Counted.of(removed)),
      pointAreasRemaining = Lint.Count.lift.carried(Counted.of(areas))
    )

  private object Counted extends Newtype[Int, Pure]:
    def of(value: Int): T = carry(value)

  test("a pass is repeated while it made progress on stale sources or point-only areas, and never otherwise"):
    assertEquals(Lint.Fixed.again(pass(reindexed = 5, remaining = 3)), Lint.Fixed.Repeat.Again)
    assertEquals(Lint.Fixed.again(pass(reindexed = 0, remaining = 3)), Lint.Fixed.Repeat.Done)
    assertEquals(Lint.Fixed.again(pass(reindexed = 5, remaining = 0)), Lint.Fixed.Repeat.Done)
    assertEquals(Lint.Fixed.again(pass(reindexed = 0, remaining = 0, removed = 2, areas = 4)), Lint.Fixed.Repeat.Again)
    assertEquals(Lint.Fixed.again(pass(reindexed = 0, remaining = 0, removed = 0, areas = 4)), Lint.Fixed.Repeat.Done)

  test("totals add what every pass did and keep the last pass's remainders; adding is associative"):
    val a = pass(reindexed = 5, remaining = 9, removed = 1, areas = 3)
    val b = pass(reindexed = 4, remaining = 5, removed = 2, areas = 1)
    val c = pass(reindexed = 5, remaining = 0, removed = 1, areas = 0)
    val all = a.followedBy(b).followedBy(c)
    assertEquals(all, a.followedBy(b.followedBy(c)))
    assertEquals(all.sourcesReindexed, Lint.Count(14))
    assertEquals(all.edgesResolved, Lint.Count(3))
    assertEquals(all.pointAreasRemoved, Lint.Count(4))
    assertEquals((all.remaining, all.pointAreasRemaining), (Lint.Count(0), Lint.Count(0)))
    assertEquals(all.applied.size, 3)
