package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.catalogue.gazetteer.GazetteerService
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

object FindingPlaces:
  final case class Finding(
      id: Finding.Id,
      name: Option[Place.Name.Value],
      period: Option[Place.Period],
      point: Option[Place.Point]
  )

  object Finding:
    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Id = carry(raw)
      private[places] def rawOf(value: Id): String = unwrap(value)

  private object Radius extends Newtype[Double, Pure]:
    private[FindingPlaces] def contains(
        tolerance: GazetteerService.ToleranceKm,
        distance: Event.FindingRef.Km
    ): Boolean =
      unwrap(lift.rewrapped(distance)) <= unwrap(lift.rewrapped(tolerance)).max(0.0)

  def materialise(
      state: CatalogueState,
      id: Place.Id,
      codec: Event.Geometry.Codec,
      tolerance: GazetteerService.ToleranceKm
  ): CatalogueState =
    if state.findings.isEmpty then state else assigned(state, id, codec, tolerance)

  private def assigned(
      state: CatalogueState,
      id: Place.Id,
      codec: Event.Geometry.Codec,
      tolerance: GazetteerService.ToleranceKm
  ): CatalogueState =
    val place = state.places(id)
    val over = state.overrides.find(_.placeId == id)
    val period = over.flatMap(_.period).getOrElse(place.period)
    val kind = over.flatMap(_.kind).getOrElse(place.kind)
    val geometry = over
      .flatMap(_.point)
      .orElse(place.geometry)
      .flatMap(value => codec.parse(Event.Geometry.lift.carried(value)).toOption)
    val imported =
      place.importSource.exists(source => Set("wikidata", "geonames", "tgn").contains(Place.ImportSource.rawOf(source)))
    val pointOnly = geometry.exists(_.kind == Event.Geometry.Shape.Kind.Point)
    val explicitOnly = pointOnly && !Set("site", "feature").contains(Place.Kind.rawOf(kind))
    val known = state.findings.map(f => Finding.Id.rawOf(f.id)).toSet
    val retained = state.placements.filterNot((finding, place) => place == id && known.contains(finding))
    val located = state.findings
      .filter { finding =>
        finding.period.forall(_.overlaps(period)) && (finding.point match
          case Some(point) =>
            geometry.exists { shape =>
              if pointOnly then
                shape.points.exists(at =>
                  if imported || explicitOnly then
                    math.abs(Place.Lat.rawOf(at.lat) - Place.Lat.rawOf(point.lat)) < 1e-7 &&
                    math.abs(Place.Lon.rawOf(at.lon) - Place.Lon.rawOf(point.lon)) < 1e-7
                  else Radius.contains(tolerance, Event.FindingRef.Km.between(from = point, to = at))
                )
              else !imported && shape.areas.exists(area => covered(point, area))
            }
          case None =>
            !imported && finding.name.exists(name =>
              state.names.exists(n =>
                n.placeId == id && Place.Name.Value.rawOf(n.name).equalsIgnoreCase(Place.Name.Value.rawOf(name)) &&
                  finding.period.forall(_.overlaps(n.period))
              )
            ))
      }
      .map(finding => Finding.Id.rawOf(finding.id) -> id)
      .toSet
    state.modify(_.placements).setTo(retained ++ located)

  private def covered(point: Place.Point, rings: Vector[Vector[Place.Point]]): Boolean =
    val x = Place.Lon.rawOf(point.lon)
    val y = Place.Lat.rawOf(point.lat)
    def boundary(ring: Vector[Place.Point]): Boolean = ring.sliding(2).exists {
      case Vector(a, b) =>
        val ax = Place.Lon.rawOf(a.lon)
        val ay = Place.Lat.rawOf(a.lat)
        val bx = Place.Lon.rawOf(b.lon)
        val by = Place.Lat.rawOf(b.lat)
        (x - ax) * (by - ay) == (y - ay) * (bx - ax) &&
        x >= ax.min(bx) && x <= ax.max(bx) && y >= ay.min(by) && y <= ay.max(by)
      case _ => false
    }
    def inside(ring: Vector[Place.Point]): Boolean = ring.sliding(2).count {
      case Vector(a, b) =>
        val ax = Place.Lon.rawOf(a.lon)
        val ay = Place.Lat.rawOf(a.lat)
        val bx = Place.Lon.rawOf(b.lon)
        val by = Place.Lat.rawOf(b.lat)
        (ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax
      case _ => false
    } % 2 == 1
    rings.exists(boundary) || rings.headOption.exists(inside) && !rings.drop(1).exists(inside)
