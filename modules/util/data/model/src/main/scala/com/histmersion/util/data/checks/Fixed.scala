package com.histmersion
package util.data.checks

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Fixed(applied: Vector[Fixed.Line], tallies: Vector[Fixed.Tally]) derives CanEqual:
  def and(next: Fixed): Fixed = Fixed(applied = applied ++ next.applied, tallies = tallies ++ next.tallies)

  def total(counter: Fixed.Counter): Fixed.Count = Fixed.Count.sum(tallies.filter(_.counter == counter).map(_.count))

object Fixed:
  type Line = Line.T
  object Line extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def sum(counts: Vector[Count]): Count = carry(counts.foldLeft(0)((total, count) => total + unwrap(count)))

  enum Counter derives CanEqual:
    case EdgesResolved, SourcesReindexed, ChunksWritten, Remaining, FindingsRegeocoded, FindingsPlaced,
      PlacesReclassified, PlacesMerged, PlacesRelocated, PointAreasRemoved, PointAreasRemaining

  final case class Tally(counter: Counter, count: Count) derives CanEqual

  def none: Fixed = Fixed(applied = Vector.empty, tallies = Vector.empty)
