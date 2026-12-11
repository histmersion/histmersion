package com.histmersion
package domain.library.search.stored

import domain.catalogue.places.Place
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.search.{Histogram, Tree}
import domain.library.sources.Source

final case class AggregationRow(
    finding: Option[Finding.Id],
    citekey: Citekey,
    title: Source.Title,
    start: Option[Year],
    end: Option[Year],
    places: Vector[Place.Id]
):
  def row: Tree.Row =
    Tree.Row(
      key = finding.fold(Tree.Key.OfSource(citekey))(Tree.Key.OfFinding(_)),
      citekey = citekey,
      title = title,
      span = Histogram.Span(start = start, end = end),
      places = places.distinct
    )

object AggregationRow:
  type Tuple = ((Option[Finding.Id], Citekey, Source.Title), (Option[Year], Option[Year]), Vector[Place.Id])

  def fromTuple(tuple: Tuple): AggregationRow = AggregationRow(
    finding = tuple._1._1,
    citekey = tuple._1._2,
    title = tuple._1._3,
    start = tuple._2._1,
    end = tuple._2._2,
    places = tuple._3
  )
