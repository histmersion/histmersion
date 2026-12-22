package com.histmersion
package domain.library.workflows.enrich

import domain.automation.agents.RunService
import domain.catalogue.gazetteer.{GazetteerService, Geocode}
import domain.catalogue.places.{Place, PlaceService}
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Period
import domain.library.LibraryControllers
import domain.library.findings.Finding
import domain.library.workflows.EnrichmentCheck
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector
import util.runtime.Live

final class Geography(
    gazetteer: GazetteerService,
    places: PlaceService,
    placeholder: Live[Geocode.PlaceholderMin],
    authorizer: Authorizer
):
  def checked(record: RunService.Record): Either[Problems, EnrichmentCheck.Places] =
    authorizer.lend(Grant.CatalogueRead, principal(record)) {
      new EnrichmentCheck.Places:
        def resolves(
            place: Finding.Region,
            kind: Option[EnrichmentCheck.Text],
            period: Option[Period]
        ): EnrichmentCheck.Located =
          found(record, place, kind, period).fold(
            _ => EnrichmentCheck.Located.No,
            hit => if hit.nonEmpty then EnrichmentCheck.Located.Yes else EnrichmentCheck.Located.No
          )
    }

  def found(
      record: RunService.Record,
      name: Finding.Region,
      kind: Option[EnrichmentCheck.Text],
      period: Option[Period]
  ): Either[Problems, Option[Geography.Hit]] =
    authorizer
      .lend(Grant.CatalogueRead, principal(record)) {
        val hint = kind
          .flatMap(value => Geocode.KindHint.parse(Geocode.KindHint.Wire.lift.carried(value)))
          .getOrElse(Geocode.KindHint.Unknown)
        gazetteer
          .geocode(
            Geocode.Attempt.Name.lift.carried(name),
            hint,
            period.map(span => Place.Period(start = Some(span.start), end = Some(span.end))),
            placeholder.current
          )
          .flatMap(_.fold[Either[Problems, Option[Geography.Hit]]](Right(None)) { hit =>
            places.get(hit.placeId, period.map(_.start)).flatMap { place =>
              if place.place.kind != Place.Kind("site") then Right(Some(Geography.Hit(hit, None)))
              else
                for
                  latitude <- Latitude.lift
                    .parsed(hit.lat)
                    .left
                    .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
                  longitude <- Longitude.lift
                    .parsed(hit.lon)
                    .left
                    .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
                yield Some(Geography.Hit(hit, Some(LatLon(latitude, longitude))))
            }
          })
      }
      .flatten

  private def principal(record: RunService.Record): Principal = record.row.starter.getOrElse(Principal.Anonymous)

object Geography:
  final case class Hit(resolution: Geocode.Resolution, point: Option[LatLon])
