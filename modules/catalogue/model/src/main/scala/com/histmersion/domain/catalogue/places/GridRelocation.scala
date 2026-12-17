package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.FindingCheck
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.math.{BigDecimal as JavaDecimal, RoundingMode}

final case class GridRelocation(
    id: Place.Id,
    label: Place.Label,
    from: Place.Point,
    ref: GridRelocation.Ref,
    to: Place.Point
):
  def km: FindingCheck.Km = FindingCheck.distance(from = from, to = to)

  def detail: GridRelocation.Detail =
    def fixed(value: Double, places: Int): String =
      JavaDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP).toPlainString
    GridRelocation.Detail.lifted(
      s"${Place.Label.rawOf(label)}: location approximate (atlas grid square) at " +
        s"${fixed(Place.Lat.rawOf(from.lat), 2)} N ${fixed(Place.Lon.rawOf(from.lon), 2)} E → " +
        s"${GridRelocation.Ref.rawOf(ref)}'s point ${fixed(Place.Lat.rawOf(to.lat), 4)} N " +
        s"${fixed(Place.Lon.rawOf(to.lon), 4)} E, ${fixed(FindingCheck.Km.rawOf(km), 0)} km"
    )

object GridRelocation:
  type Ref = Ref.T
  object Ref extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Ref = carry(raw)
    private[places] def rawOf(value: Ref): String = unwrap(value)

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]:
    private[catalogue] def rawOf(value: Detail): String = unwrap(value)
    private[places] def lifted(raw: String): Detail = carry(raw)
