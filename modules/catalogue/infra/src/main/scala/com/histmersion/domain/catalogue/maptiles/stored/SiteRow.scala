package com.histmersion
package domain.catalogue.maptiles.stored

import domain.catalogue.maptiles.{TileCell, TileFeatures}
import domain.catalogue.places.Place
import domain.kernel.time.Year

final private[maptiles] case class SiteRow(
    id: TileCell.Key,
    label: Place.Label,
    kind: Place.Kind,
    siteType: Option[TileFeatures.Text],
    basis: String,
    start: Option[Year],
    end: Option[Year]
):
  def properties: Vector[(TileFeatures.Key, TileFeatures.Value)] =
    import TileFeatures.{Key as K, Value, text, whole}
    Vector(
      text(K.Id, TileCell.Key.rawOf(id)),
      text(K.Label, Place.Label.rawOf(label)),
      text(K.Kind, Place.Kind.rawOf(kind))
    ) ++
      siteType.map(t => K.SiteType -> Value.Text(t)) ++ Vector(text(K.Basis, basis)) ++
      start.map(y => whole(K.PeriodStart, y.rawValue)) ++ end.map(y => whole(K.PeriodEnd, y.rawValue))

private[maptiles] object SiteRow:
  type Tuple =
    ((TileCell.Key, Place.Label, Place.Kind), (Option[TileFeatures.Text], String, Option[Year], Option[Year]))
  def fromTuple(t: Tuple): SiteRow = SiteRow(
    id = t._1._1,
    label = t._1._2,
    kind = t._1._3,
    siteType = t._2._1,
    basis = t._2._2,
    start = t._2._3,
    end = t._2._4
  )
