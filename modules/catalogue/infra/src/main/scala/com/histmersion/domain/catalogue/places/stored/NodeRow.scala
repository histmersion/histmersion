package com.histmersion
package domain.catalogue.places.stored

import domain.catalogue.places.Place

final case class NodeRow(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    start: Option[Place.Moment],
    end: Option[Place.Moment],
    contested: Boolean,
    withdrawn: Boolean
):
  def node: Place.Node =
    Place.Node(
      id = id,
      label = label,
      kind = kind,
      bounds = Place.Bounds(start = start, end = end),
      standing = if contested then Place.Standing.Contested else Place.Standing.Settled,
      withdrawal = if withdrawn then Place.Withdrawal.Withdrawn else Place.Withdrawal.Current
    )

object NodeRow:
  type Tuple = ((Place.Id, Place.Label, Place.Kind), (Option[Place.Moment], Option[Place.Moment]), (Boolean, Boolean))

  def fromTuple(tuple: Tuple): NodeRow = NodeRow(
    id = tuple._1._1,
    label = tuple._1._2,
    kind = tuple._1._3,
    start = tuple._2._1,
    end = tuple._2._2,
    contested = tuple._3._1,
    withdrawn = tuple._3._2
  )
