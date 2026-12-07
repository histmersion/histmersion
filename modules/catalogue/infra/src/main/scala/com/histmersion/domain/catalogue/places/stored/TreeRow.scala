package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place

final case class TreeRow(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    depth: Int,
    findings: Int,
    contested: Boolean
)

object TreeRow:
  type Tuple = ((Place.Id, Place.Label, Place.Kind), (Int, Int, Boolean))
  def fromTuple(tuple: Tuple): TreeRow =
    TreeRow(
      id = tuple._1._1,
      label = tuple._1._2,
      kind = tuple._1._3,
      depth = tuple._2._1,
      findings = tuple._2._2,
      contested = tuple._2._3
    )
