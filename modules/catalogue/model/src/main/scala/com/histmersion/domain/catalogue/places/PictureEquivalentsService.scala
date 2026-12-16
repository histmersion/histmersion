package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.catalogue.gazetteer.Geocode
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

trait PictureEquivalentsService:
  def equivalents(
      place: Place.Id,
      distance: PictureEquivalentsService.Kilometres
  ): Either[Problems, PictureEquivalentsService.Equivalents]

object PictureEquivalentsService:
  final case class Equivalents(places: Vector[Place.Id], items: Vector[Item])

  type Item = Item.T
  object Item extends Newtype[String, Pure]:
    private[places] def ofPlace(id: Place.Id): Option[Item] =
      val value: Item = lift.carried(id)
      Option.when(unwrap(value).matches("wikidata_q[1-9][0-9]*"))(carry("Q" + unwrap(value).drop(10)))
    private[places] def ordered(items: Vector[Item]): Vector[Item] =
      items.distinct.sortBy(PictureCatalogue.Key.lift.carried(_))(using PictureCatalogue.Key.order)

  type Kilometres = Kilometres.T
  object Kilometres extends Newtype[Double, Pure]:
    def degrees(distance: Kilometres): Degrees = Degrees.of(unwrap(distance).max(0) / 111.32)

  type Degrees = Degrees.T
  object Degrees extends Newtype[Double, Pure]:
    private[places] def of(value: Double): Degrees = carry(value)
    private[places] def near(distance: Degrees, left: Place.Point, right: Place.Point): Boolean =
      val x = Place.Lon.rawOf(left.lon) - Place.Lon.rawOf(right.lon)
      val y = Place.Lat.rawOf(left.lat) - Place.Lat.rawOf(right.lat)
      unwrap(distance) > 0 && x * x + y * y <= unwrap(distance) * unwrap(distance)

  trait Repository:
    def equivalents(place: Place.Id, distance: Degrees)(using ReadTx): Either[Problems, Equivalents]

  def apply(transactor: Transactor, repository: Repository): PictureEquivalentsService =
    Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends PictureEquivalentsService:
    def equivalents(place: Place.Id, distance: Kilometres): Either[Problems, Equivalents] =
      transactor.read(repository.equivalents(place, Kilometres.degrees(distance)))

  final class InMemory(state: SharedState[CatalogueState], geometry: Event.Geometry.Codec)
      extends PictureEquivalentsService:
    private def points(place: Place): Either[Problems, Vector[Place.Point]] =
      place.geometry.fold[Either[Problems, Vector[Place.Point]]](Right(Vector.empty))(document =>
        geometry
          .parse(Event.Geometry.lift.carried(document))
          .map(shape => if shape.lines.isEmpty && shape.areas.isEmpty then shape.points else Vector.empty)
      )

    def equivalents(id: Place.Id, distance: Kilometres): Either[Problems, Equivalents] =
      val kept = state.get()
      val asked = kept.places.get(id)
      val candidates = kept.places.values.toVector
        .sortBy(place => PictureCatalogue.Key.lift.carried(place.id))(using PictureCatalogue.Key.order)
      val located = candidates.map(place => points(place).map(place -> _))
      val failures = located.collect { case Left(problems) => problems.toVector }.flatten
      NonEmptyVector.from(failures).toLeft {
        val own =
          located.collectFirst { case Right((place, points)) if place.id == id => points }.getOrElse(Vector.empty)
        val nearby = located.collect {
          case Right((place, points))
              if asked.exists(value => Geocode.Key.ofLabel(value.label) == Geocode.Key.ofLabel(place.label)) &&
                own.exists(left =>
                  points.exists(right => Degrees.near(Kilometres.degrees(distance), left = left, right = right))
                ) =>
            place.id
        }
        val aliases = kept.aliases.collect {
          case (alias, target) if target == id => Place.Id.lift.carried(alias)
        }.toVector
        val places = (asked.map(_.id).toVector ++ aliases ++ nearby).distinct
          .sortBy(PictureCatalogue.Key.lift.carried(_))(using PictureCatalogue.Key.order)
        val items = kept.links.collect {
          case link
              if places.contains(link.placeId) && link.scheme == Place.Link.Scheme("wikidata") &&
                link.relation == Place.Link.Relation("exact_match") =>
            Item.lift.carried(link.externalId)
        } ++ places.flatMap(Item.ofPlace)
        Equivalents(places, Item.ordered(items))
      }
