package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.database.SharedState

import io.scalaland.chimney.dsl.*

trait PictureCatalogueService:
  def snapshot: Either[Problems, PictureCatalogue]

object PictureCatalogueService:
  def apply(transactor: Transactor, repository: PictureCatalogue.Repository): PictureCatalogueService =
    Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: PictureCatalogue.Repository)
      extends PictureCatalogueService:
    def snapshot: Either[Problems, PictureCatalogue] = transactor.read(repository.snapshot)

  final class InMemory(state: SharedState[CatalogueState], geometry: Event.Geometry.Codec)
      extends PictureCatalogueService:
    def snapshot: Either[Problems, PictureCatalogue] =
      val kept = state.get()
      val places = kept.places.values.toVector
        .sortBy(place => PictureCatalogue.Key.lift.carried(place.id))(using PictureCatalogue.Key.order)
        .map { place =>
          val parsed = kept.clippedPlaceGeometry
            .get(place.id)
            .orElse(place.geometry)
            .fold[Either[Problems, Option[Place.Point]]](Right(None))(value =>
              geometry.parse(Event.Geometry.lift.carried(value)).map(_.anchor)
            )
          parsed.map { point =>
            place
              .into[PictureCatalogue.Site]
              .withFieldConst(_.point, point)
              .withFieldUnused(_.geometry)
              .withFieldUnused(_.source)
              .withFieldUnused(_.properties)
              .withFieldUnused(_.importSource)
              .withFieldUnused(_.importRef)
              .withFieldUnused(_.importVersion)
              .withFieldUnused(_.dataset)
              .withFieldUnused(_.startUnknown)
              .withFieldUnused(_.provenance)
              .withFieldUnused(_.siteType)
              .withFieldUnused(_.siteTypeAsked)
              .transform
          }
        }
      val events = kept.events.values.toVector
        .sortBy(event => PictureCatalogue.Key.lift.carried(event.id))(using PictureCatalogue.Key.order)
        .map { event =>
          PictureCatalogue.Occurrence(
            event.id,
            event.label,
            event.wikidata,
            Place.Period(start = event.timeSpan.outer.map(_._1), end = event.timeSpan.outer.map(_._2))
          )
        }
      val names =
        kept.names
          .map(name => PictureCatalogue.Name(name.placeId, name.name))
          .distinct
          .sortBy(name =>
            (PictureCatalogue.Key.lift.carried(name.place), PictureCatalogue.Key.lift.carried(name.name))
          )(using Ordering.Tuple2(using PictureCatalogue.Key.order, PictureCatalogue.Key.order))
      val links = kept.links
        .map { link =>
          link
            .into[PictureCatalogue.Link]
            .withFieldRenamed(_.placeId, _.place)
            .withFieldUnused(_.importSource)
            .withFieldUnused(_.importRef)
            .withFieldUnused(_.importVersion)
            .transform
        }
        .sortBy(link =>
          (
            PictureCatalogue.Key.lift.carried(link.place),
            PictureCatalogue.Key.lift.carried(link.scheme),
            PictureCatalogue.Key.lift.carried(link.externalId)
          )
        )(using
          Ordering.Tuple3(using PictureCatalogue.Key.order, PictureCatalogue.Key.order, PictureCatalogue.Key.order)
        )
      val placements = kept.placements.toVector
        .map { (finding, place) =>
          PictureCatalogue.Placement(place, FindingPlaces.Finding.Id.lifted(finding))
        }
        .sortBy(placement =>
          (PictureCatalogue.Key.lift.carried(placement.place), PictureCatalogue.Key.lift.carried(placement.finding))
        )(using Ordering.Tuple2(using PictureCatalogue.Key.order, PictureCatalogue.Key.order))
      places
        .collectFirst { case Left(problems) => problems }
        .toLeft(PictureCatalogue(places.collect { case Right(site) => site }, events, names, links, placements))
