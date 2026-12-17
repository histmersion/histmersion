package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.events.Event
import domain.catalogue.places.{CatalogueState, FindingPlaces, Place}
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.exchange.Bundle
import util.database.SharedState

import hearth.kindlings.optics.syntax.*

import java.time.Clock
import java.util.Locale

import scala.annotation.tailrec

trait FindingCheckService:
  def moves()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Move]]
  def placements()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Placement]]
  def placeholders()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Placeholder]]
  def regeocode()(using Granted.CatalogueWrite): Either[Problems, FindingCheck.Count]
  def place()(using Granted.CatalogueWrite): Either[Problems, FindingCheck.Count]

object FindingCheckService:
  trait Repository:
    def legacyPoints(using ReadTx): Either[Problems, Vector[FindingCheck.Located]]
    def unplaced(using ReadTx): Either[Problems, Vector[FindingCheck.Named]]
    def placeholders(using ReadTx): Either[Problems, Vector[FindingCheck.Placeholder]]
    def moved(moves: Vector[FindingCheck.Move], at: Bundle.Time, tolerance: GazetteerService.ToleranceKm)(using
        WriteTx
    ): Either[Problems, FindingCheck.Count]
    def placed(
        placements: Vector[FindingCheck.Placement],
        at: Bundle.Time,
        tolerance: GazetteerService.ToleranceKm
    )(using WriteTx): Either[Problems, FindingCheck.Count]

  def apply(
      transactor: Transactor,
      repository: Repository,
      gazetteer: GazetteerService.Repository,
      settings: FindingCheck.Settings,
      clock: Clock
  ): FindingCheckService = Implementation(transactor, repository, gazetteer, settings, clock)

  private def traversed[A, B](values: Vector[A])(step: A => Either[Problems, Option[B]]): Either[Problems, Vector[B]] =
    values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty)) { (done, value) =>
      done.flatMap(found => step(value).map(found ++ _))
    }

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      gazetteer: GazetteerService.Repository,
      settings: FindingCheck.Settings,
      clock: Clock
  ) extends FindingCheckService:
    private def resolved(name: FindingCheck.Name, hint: Geocode.KindHint, at: Option[Place.Period])(using
        ReadTx
    ): Either[Problems, Option[Geocode.Resolution]] =
      Geocoding.resolve(gazetteer, FindingCheck.Name.asked(name), hint, at, settings.placeholderMin)

    private def movesIn(using ReadTx): Either[Problems, Vector[FindingCheck.Move]] =
      repository.legacyPoints.flatMap(points =>
        traversed(points)(located =>
          resolved(located.name, Geocode.KindHint.Unknown, located.period)
            .map(_.map(FindingCheck.Move(located, _)).filter(_.worthMoving(settings.repairKm)))
        )
      )

    private def placementsIn(using ReadTx): Either[Problems, Vector[FindingCheck.Placement]] =
      repository.unplaced.flatMap(named =>
        traversed(named)(finding =>
          resolved(finding.name, Geocode.KindHint.Unknown, finding.period)
            .map(_.map(FindingCheck.Placement(finding, _)))
        )
      )

    def moves()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Move]] = transactor.read(movesIn)

    def placements()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Placement]] =
      transactor.read(placementsIn)

    def placeholders()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Placeholder]] =
      transactor.read(
        repository.placeholders.flatMap(found =>
          traversed(found)(placeholder =>
            placeholder.name.fold(Right(Some(placeholder)))(name =>
              resolved(name, Geocode.KindHint.Region, placeholder.period).map(_.fold(Some(placeholder))(_ => None))
            )
          )
        )
      )

    def regeocode()(using Granted.CatalogueWrite): Either[Problems, FindingCheck.Count] =
      transactor.write(movesIn.flatMap(repository.moved(_, Bundle.Time.now(clock), settings.tolerance)))

    def place()(using Granted.CatalogueWrite): Either[Problems, FindingCheck.Count] =
      transactor.write(placementsIn.flatMap(repository.placed(_, Bundle.Time.now(clock), settings.tolerance)))

  final class InMemory(
      state: SharedState[CatalogueState],
      geometry: Event.Geometry.Codec,
      settings: FindingCheck.Settings
  ) extends FindingCheckService:
    private def shapeOf(place: Place): Option[Event.Geometry.Shape] =
      place.geometry.flatMap(value => geometry.parse(Event.Geometry.lift.carried(value)).toOption)

    private def anchorOf(place: Place): Option[Place.Point] = shapeOf(place).flatMap(_.anchor)

    private def imported(place: Place): Boolean =
      place.importSource.exists(source => Set("wikidata", "geonames", "tgn").contains(Place.ImportSource.rawOf(source)))

    private def pointOnly(place: Place): Boolean = shapeOf(place).exists(_.kind == Event.Geometry.Shape.Kind.Point)

    private def kindOf(place: Place): String = Place.Kind.rawOf(place.kind)

    private def explicitOnly(place: Place): Boolean =
      pointOnly(place) && !Set("site", "feature").contains(kindOf(place))

    private def resolved(
        current: CatalogueState,
        name: FindingCheck.Name,
        hint: Geocode.KindHint,
        at: Option[Place.Period]
    ): Option[Geocode.Resolution] =
      Geocoding.inMemoryResolve(current, FindingCheck.Name.asked(name), hint, at, settings.placeholderMin)

    private def legacyChoice(current: CatalogueState, name: FindingCheck.Name): Option[Place.Point] =
      val wanted = FindingCheck.Name.rawOf(name).toLowerCase(Locale.ROOT)
      val named = current.names
        .filter(n => Place.Name.Value.rawOf(n.name).toLowerCase(Locale.ROOT) == wanted)
        .map(_.placeId)
        .toSet
      current.places.values.toVector
        .filter(p => Place.Label.rawOf(p.label).toLowerCase(Locale.ROOT) == wanted || named.contains(p.id))
        .filter(_.geometry.isDefined)
        .sortBy(p =>
          (
            kindOf(p) match
              case "site"    => 0
              case "feature" => 1
              case "polity"  => 2
              case _         => 3
            ,
            if pointOnly(p) then 0 else 1,
            Place.Id.rawOf(p.id)
          )
        )
        .headOption
        .flatMap(anchorOf)

    private def legacy(current: CatalogueState): Vector[FindingCheck.Located] =
      ordered(current.findings).flatMap(finding =>
        for
          point <- finding.point
          raw <- finding.name
          name = FindingCheck.Name.lifted(Place.Name.Value.rawOf(raw))
          if FindingCheck.Name.rawOf(name).nonEmpty
          chosen <- legacyChoice(current, name)
          if FindingCheck.sameSpot(one = chosen, other = point)
        yield FindingCheck.Located(
          finding.id,
          FindingCheck.Citekey.of(finding.id),
          name,
          Some(name),
          point,
          finding.period
        )
      )

    private def ordered(findings: Vector[FindingPlaces.Finding]): Vector[FindingPlaces.Finding] =
      findings.sortBy(finding =>
        (
          FindingCheck.Citekey.rawOf(FindingCheck.Citekey.of(finding.id)),
          FindingPlaces.Finding.Id.rawOf(finding.id)
        )
      )

    private def movesIn(current: CatalogueState): Vector[FindingCheck.Move] =
      legacy(current).flatMap(located =>
        resolved(current, located.name, Geocode.KindHint.Unknown, located.period)
          .map(FindingCheck.Move(located, _))
          .filter(_.worthMoving(settings.repairKm))
      )

    private def placementsIn(current: CatalogueState): Vector[FindingCheck.Placement] =
      ordered(current.findings)
        .filter(_.point.isEmpty)
        .flatMap(finding =>
          finding.name
            .map(raw => FindingCheck.Name.lifted(Place.Name.Value.rawOf(raw)))
            .filter(name => FindingCheck.Name.rawOf(name).nonEmpty)
            .map(name => FindingCheck.Named(finding.id, FindingCheck.Citekey.of(finding.id), name, finding.period))
        )
        .flatMap(named =>
          resolved(current, named.name, Geocode.KindHint.Unknown, named.period).map(FindingCheck.Placement(named, _))
        )

    private def placeholderPoint(current: CatalogueState, point: Place.Point): Boolean =
      FindingCheck.gridCentre(point) || current.places.values.exists { place =>
        !imported(place) && (
          if pointOnly(place) then
            explicitOnly(place) && anchorOf(place).exists(at => FindingCheck.sameSpot(one = at, other = point))
          else kindOf(place) != "site" && anchorOf(place).exists(at => FindingCheck.sameSpot(one = at, other = point))
        )
      }

    def moves()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Move]] =
      Right(movesIn(state.get()))

    def placements()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Placement]] =
      Right(placementsIn(state.get()))

    def placeholders()(using Granted.CatalogueRead): Either[Problems, Vector[FindingCheck.Placeholder]] =
      val current = state.get()
      Right(
        ordered(current.findings)
          .flatMap(finding =>
            finding.point
              .filter(placeholderPoint(current, _))
              .map(point =>
                FindingCheck.Placeholder(
                  finding.id,
                  FindingCheck.Citekey.of(finding.id),
                  finding.name
                    .map(raw => FindingCheck.Name.lifted(Place.Name.Value.rawOf(raw)))
                    .filter(name => FindingCheck.Name.rawOf(name).nonEmpty),
                  point,
                  finding.period
                )
              )
          )
          .filter(found =>
            found.name.forall(name => resolved(current, name, Geocode.KindHint.Region, found.period).isEmpty)
          )
      )

    private def rematched(current: CatalogueState): CatalogueState =
      @tailrec
      def loop(rest: List[Place.Id], done: CatalogueState): CatalogueState = rest match
        case id :: more => loop(more, FindingPlaces.materialise(done, id, geometry, settings.tolerance))
        case Nil        => done
      loop(current.places.keys.toList.sortBy(Place.Id.rawOf), current)

    private def relocated(
        current: CatalogueState,
        moved: Map[FindingPlaces.Finding.Id, (Place.Point, Option[FindingCheck.Name])]
    ): CatalogueState =
      rematched(
        current
          .modify(_.findings)
          .using(_.map { finding =>
            moved.get(finding.id).fold(finding) { (point, name) =>
              finding
                .modify(_.point)
                .setTo(Some(point))
                .modify(_.name)
                .using(old => name.map(asked => Place.Name.Value.lifted(FindingCheck.Name.rawOf(asked))).orElse(old))
            }
          })
      )

    def regeocode()(using Granted.CatalogueWrite): Either[Problems, FindingCheck.Count] =
      state.atomically {
        val current = state.get()
        val found = movesIn(current)
        val _ = CatalogueState.updated(state)(before =>
          relocated(
            before,
            found
              .map(move =>
                move.located.finding -> (Place.Point(lat = move.to.lat, lon = move.to.lon), Some(move.asked))
              )
              .toMap
          )
        )
        Right(FindingCheck.Count.lifted(found.size))
      }

    def place()(using Granted.CatalogueWrite): Either[Problems, FindingCheck.Count] =
      state.atomically {
        val current = state.get()
        val found = placementsIn(current)
        val _ = CatalogueState.updated(state)(before =>
          relocated(
            before,
            found
              .map(placement =>
                placement.named.finding -> (Place.Point(lat = placement.to.lat, lon = placement.to.lon), None)
              )
              .toMap
          )
        )
        Right(FindingCheck.Count.lifted(found.size))
      }
