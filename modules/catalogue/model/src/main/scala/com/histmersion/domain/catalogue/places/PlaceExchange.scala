package com.histmersion
package domain.catalogue.places

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried, Kind}
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

trait PlaceExchange:
  def imported(values: Vector[PlaceExchange.Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit]
  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Place.Id]]
  def candidates(using ReadTx): Either[Problems, Vector[Place]]
  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[PlaceExchange.Recorded]]

object PlaceExchange:
  enum Match derives CanEqual:
    case Same, Different

  enum Choice derives CanEqual:
    case Local, Incoming

  final case class Recorded(
      place: Place,
      period: Option[Place.Period],
      names: Vector[Place.Name],
      relations: Vector[Place.Relation],
      links: Vector[Place.Link],
      types: Vector[Place.Type],
      mark: Carried.Mark
  ):
    def equivalent(other: Recorded, geometry: Place.Geometry.Equality): Either[Problems, Match] =
      geometry.same(one = place.geometry, other = other.place.geometry).map { same =>
        if same && period == other.period then Match.Same else Match.Different
      }

    def matches(other: Recorded, spatial: Match): Match =
      place.matches(other.place, spatial)

    def chosen(other: Recorded, choice: Choice): Recorded = choice match
      case Choice.Local    => this
      case Choice.Incoming => other.modify(_.mark).setTo(mark).modify(_.place.id).setTo(place.id).folded(this)

    def folded(other: Recorded): Recorded =
      this
        .modify(_.place.source)
        .setTo(place.source.orElse(other.place.source))
        .modify(_.place.properties)
        .setTo(place.properties.orElse(other.place.properties))
        .modify(_.names)
        .setTo(
          (names ++ other.names.filterNot(value =>
            names.exists(kept => kept.name == value.name && kept.lang == value.lang)
          ))
            .map(_.modify(_.placeId).setTo(place.id))
            .sortBy(value => (Bundle.Cursor.lift.carried(value.name), value.lang.map(Bundle.Cursor.lift.carried(_))))(
              using Ordering.Tuple2(using Bundle.Cursor.codepoint, Ordering.Option(using Bundle.Cursor.codepoint))
            )
        )
        .modify(_.relations)
        .setTo(
          (relations ++ other.relations.filterNot(value =>
            relations.exists(kept => kept.parentId == value.parentId && kept.kind == value.kind)
          ))
            .map(_.modify(_.childId).setTo(place.id))
            .sortBy(value => (Bundle.Cursor.lift.carried(value.parentId), Bundle.Cursor.lift.carried(value.kind)))(using
              Ordering.Tuple2(using Bundle.Cursor.codepoint, Bundle.Cursor.codepoint)
            )
        )
        .modify(_.links)
        .setTo(
          (links ++ other.links.filterNot(value =>
            links.exists(kept => kept.scheme == value.scheme && kept.externalId == value.externalId)
          ))
            .map(_.modify(_.placeId).setTo(place.id))
            .sortBy(value => (Bundle.Cursor.lift.carried(value.scheme), Bundle.Cursor.lift.carried(value.externalId)))(
              using Ordering.Tuple2(using Bundle.Cursor.codepoint, Bundle.Cursor.codepoint)
            )
        )
        .modify(_.types)
        .setTo(
          (types ++ other.types.filterNot(value => types.exists(_.typeLabel == value.typeLabel)))
            .map(_.modify(_.placeId).setTo(place.id))
            .sortBy(value => Bundle.Cursor.lift.carried(value.typeLabel))(using Bundle.Cursor.codepoint)
        )

  trait Repository:
    def imported(values: Vector[Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit]
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Place.Id]]
    def candidates(using ReadTx): Either[Problems, Vector[Place]]
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]]

  def apply(repository: Repository): PlaceExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends PlaceExchange:
    def imported(values: Vector[Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
      repository.imported(values, at)
    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Place.Id]] =
      repository.labels(uids)
    def candidates(using ReadTx): Either[Problems, Vector[Place]] = repository.candidates
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] = repository.records(scope, after, size)

  final class InMemory(state: SharedState[CatalogueState]) extends PlaceExchange:
    def imported(values: Vector[Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit] = state.joined {
      val _ = at
      val _ = CatalogueState.updated(state) { current =>
        val ids = values.map(_.place.id).toSet
        val places = current.places ++ values.map(value => value.place.id -> value.place)
        current
          .modify(_.places)
          .setTo(places)
          .modify(_.placeMarks)
          .using(_ ++ values.map { value =>
            value.place.id -> current.placeMarks
              .get(value.place.id)
              .fold(value.mark)(previous => value.mark.modify(_.creator).setTo(previous.creator))
          })
          .modify(_.placePeriods)
          .using(
            _ ++ values.map(value =>
              value.place.id -> Some(value.period.getOrElse(Place.Period(start = None, end = None)))
            )
          )
          .modify(_.names)
          .using(
            _.filterNot(value => ids(value.placeId) && value.importSource == Place.Name.ImportSource("")) ++
              values.flatMap(_.names)
          )
          .modify(_.relations)
          .using(
            _.filterNot(value => ids(value.childId)) ++
              values.flatMap(_.relations).filter(value => places.contains(value.parentId))
          )
          .modify(_.links)
          .using(_.filterNot(value => ids(value.placeId)) ++ values.flatMap(_.links))
          .modify(_.types)
          .using(_.filterNot(value => ids(value.placeId)) ++ values.flatMap(_.types))
      }
      Right(())
    }

    def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Place.Id]] =
      val current = state.get()
      Right(
        current.placeMarks.toVector
          .filter((id, mark) => current.places.contains(id) && uids(mark.uid))
          .map((id, mark) => mark.uid -> id)
          .toMap
      )
    def candidates(using ReadTx): Either[Problems, Vector[Place]] = Right(
      state
        .get()
        .places
        .values
        .toVector
        .sortBy(value => Bundle.Cursor.lift.carried(value.id))(using Bundle.Cursor.codepoint)
    )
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
            val overrideOf = current.overrides.find(_.placeId == place.id)
            val effective = place
              .modify(_.kind)
              .setTo(overrideOf.flatMap(_.kind).getOrElse(place.kind))
              .modify(_.geometry)
              .setTo(overrideOf.flatMap(_.point).orElse(place.geometry))
              .modify(_.period)
              .setTo(overrideOf.flatMap(_.period).getOrElse(place.period))
            Recorded(
              effective,
              overrideOf
                .flatMap(_.period)
                .map(Some(_))
                .getOrElse(current.placePeriods.getOrElse(place.id, Some(place.period))),
              current.names
                .filter(name => name.placeId == place.id && name.importSource == Place.Name.ImportSource(""))
                .sortBy(name =>
                  (
                    Bundle.Cursor.lift.carried(name.name),
                    name.lang.map(Bundle.Cursor.lift.carried(_)),
                    Bundle.Cursor.lift.carried(name.importRef)
                  )
                )(using
                  Ordering.Tuple3(using
                    Bundle.Cursor.codepoint,
                    Ordering.Option(using Bundle.Cursor.codepoint),
                    Bundle.Cursor.codepoint
                  )
                ),
              current.relations.filter(_.childId == place.id),
              current.links.filter(_.placeId == place.id),
              current.types.filter(_.placeId == place.id),
              mark
            )
          }
        Right(Bundle.PageSize.first(size, selected))
