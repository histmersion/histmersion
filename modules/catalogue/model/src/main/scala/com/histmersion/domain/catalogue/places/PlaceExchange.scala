package com.histmersion
package domain.catalogue.places

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried, Kind}
import util.identity.Record
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

trait PlaceExchange:
  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[PlaceExchange.Recorded]]

object PlaceExchange:
  final case class Recorded(
      place: Place,
      period: Option[Place.Period],
      names: Vector[Place.Name],
      relations: Vector[Place.Relation],
      links: Vector[Place.Link],
      types: Vector[Place.Type],
      mark: Carried.Mark
  )

  trait Repository:
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]]

  def apply(repository: Repository): PlaceExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends PlaceExchange:
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] = repository.records(scope, after, size)

  final class InMemory(state: AtomicReference[CatalogueState]) extends PlaceExchange:
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] =
      val current = state.get()
      val local = current.places.values.toVector.filter(_.dataset.contains(Place.Dataset("local")))
      if local.exists(place => !current.placeMarks.contains(place.id)) then
        Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Place.entry, Bundle.File.Lines(1))))
      else
        val selected = local
          .flatMap(place => current.placeMarks.get(place.id).map(place -> _))
          .filter((_, mark) =>
            after.forall(_.precedes(mark.uid)) && Bundle.Time.newer(mark, mark.updated, scope.since).nonEmpty
          )
          .sortWith((a, b) => a._2.uid.precedes(b._2.uid))
          .map { (place, mark) =>
            Recorded(
              place,
              current.placePeriods.getOrElse(place.id, Some(place.period)),
              current.names
                .filter(name => name.placeId == place.id && name.importSource == Place.Name.ImportSource("")),
              current.relations.filter(_.childId == place.id),
              current.links.filter(_.placeId == place.id),
              current.types.filter(_.placeId == place.id),
              mark
            )
          }
        Right(Bundle.PageSize.first(size, selected))
