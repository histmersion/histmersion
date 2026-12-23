package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

object FindingPlaces:
  trait Repository:
    def materialiseSources(sources: Vector[Id[Record]], tolerance: GazetteerService.ToleranceKm)(using
        WriteTx
    ): Either[Problems, Unit]

  trait Holding:
    def located(findings: Vector[Finding.Id]): Vector[Place.Id]
    def replaced(previous: Vector[Finding.Id], findings: Vector[Finding]): Unit

  final class InMemory(
      state: SharedState[CatalogueState],
      codec: Event.Geometry.Codec,
      tolerance: GazetteerService.ToleranceKm
  ) extends Holding:
    def located(findings: Vector[Finding.Id]): Vector[Place.Id] =
      val known = findings.map(Finding.Id.rawOf).toSet
      state.get().placements.toVector.collect { case (id, place) if known.contains(id) => place }

    def replaced(previous: Vector[Finding.Id], findings: Vector[Finding]): Unit =
      val _ = CatalogueState.updated(state)(before => replace(before, previous, findings, codec, tolerance))

  def replace(
      state: CatalogueState,
      previous: Vector[Finding.Id],
      findings: Vector[Finding],
      codec: Event.Geometry.Codec,
      tolerance: GazetteerService.ToleranceKm
  ): CatalogueState =
    val removed = (previous ++ findings.map(_.id)).toSet
    val removedIds = removed.map(Finding.Id.rawOf)
    val all = state.findings.filterNot(finding => removed.contains(finding.id)) ++ findings
    val rewritten = state
      .modify(_.findings)
      .setTo(findings)
      .modify(_.placements)
      .using(_.filterNot((id, _) => removedIds.contains(id)))
    @tailrec def loop(rest: List[Place.Id], done: CatalogueState): CatalogueState = rest match
      case id :: more => loop(more, materialise(done, id, codec, tolerance))
      case Nil        => done
    loop(rewritten.places.keys.toList.sorted, rewritten).modify(_.findings).setTo(all)

  final case class Source(uid: Id[Record], key: Source.Key, findings: Vector[Finding])
  object Source:
    type Key = Key.T
    object Key extends Newtype[String, Pure]:
      private[places] def owns(key: Key, finding: Finding.Id): Boolean =
        Finding.Id.rawOf(finding).startsWith(unwrap(key) + "#")

  def replaced(
      state: CatalogueState,
      source: Source,
      codec: Event.Geometry.Codec,
      tolerance: GazetteerService.ToleranceKm
  ): CatalogueState =
    val placed = state.placements.toVector.map((finding, _) => finding).sorted.map(Finding.Id.lifted)
    val owned = (state.findings.map(_.id) ++ placed).distinct.filter(Source.Key.owns(source.key, _))
    replace(state, owned, source.findings, codec, tolerance)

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
      private[catalogue] def rawOf(value: Id): String = unwrap(value)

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
                    (Place.Lat.rawOf(at.lat) - Place.Lat.rawOf(point.lat)).abs < 1e-7 &&
                    (Place.Lon.rawOf(at.lon) - Place.Lon.rawOf(point.lon)).abs < 1e-7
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
