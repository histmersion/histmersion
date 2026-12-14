package com.histmersion
package domain.catalogue.places

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import domain.kernel.time.Period
import kernel.Words
import util.database.SharedState

import scala.annotation.tailrec

trait PlaceScopeService:
  def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope]
  def named(parts: Vector[Place.Name.Value]): Either[Problems, Map[Place.Name.Value, Vector[Place.Id]]]
  def labelled(ids: Vector[Place.Id]): Either[Problems, Vector[Place]]
  def called(names: Vector[Place.Name.Value]): Either[Problems, Map[Place.Name.Value, Place.Called]]
  def gazetteer(ids: Vector[Place.Id]): Either[Problems, Place.Gazetteer]

object PlaceScopeService:
  def apply(transactor: Transactor, repository: Place.Scope.Repository): PlaceScopeService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Place.Scope.Repository)
      extends PlaceScopeService:
    def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope] =
      if asked.isEmpty then Right(Place.Scope.empty) else transactor.read(repository.scopeOf(asked.distinct, period))

    def named(parts: Vector[Place.Name.Value]): Either[Problems, Map[Place.Name.Value, Vector[Place.Id]]] =
      if parts.isEmpty then Right(Map.empty) else transactor.read(repository.named(parts.distinct))

    def labelled(ids: Vector[Place.Id]): Either[Problems, Vector[Place]] =
      if ids.isEmpty then Right(Vector.empty) else transactor.read(repository.labelled(ids.distinct))

    def called(names: Vector[Place.Name.Value]): Either[Problems, Map[Place.Name.Value, Place.Called]] =
      if names.isEmpty then Right(Map.empty) else transactor.read(repository.called(names.distinct))

    def gazetteer(ids: Vector[Place.Id]): Either[Problems, Place.Gazetteer] =
      if ids.isEmpty then Right(Place.Gazetteer.empty) else transactor.read(repository.gazetteer(ids.distinct))

  final class InMemory(state: SharedState[CatalogueState]) extends PlaceScopeService:
    def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope] = {
      val catalogue = state.get()
      Right(Place.Scope(asked.distinct.flatMap(id => reach(catalogue, id, period).map(id -> _)).toMap))
    }

    def named(parts: Vector[Place.Name.Value]): Either[Problems, Map[Place.Name.Value, Vector[Place.Id]]] = {
      val catalogue = state.get()
      Right(
        parts.distinct.map { part =>
          part -> Words
            .whole(part)
            .found(catalogue.names)(name => Vector(Words.text(name.name)))
            .map(_.placeId)
            .distinct
            .sorted
        }.toMap
      )
    }

    def labelled(ids: Vector[Place.Id]): Either[Problems, Vector[Place]] = {
      val catalogue = state.get()
      Right(ids.distinct.flatMap(catalogue.places.get).sortBy(place => (Words.text(place.label), place.id)))
    }

    def called(names: Vector[Place.Name.Value]): Either[Problems, Map[Place.Name.Value, Place.Called]] = {
      val catalogue = state.get()
      Right(
        names.distinct.flatMap { name =>
          val asked = Words.text(name)
          catalogue.names
            .filter(known => Ordering[Words.Text].equiv(Words.text(known.name), asked))
            .flatMap(known => catalogue.places.get(known.placeId))
            .sortBy(place => (!Ordering[Words.Text].equiv(Words.text(place.label), asked), place.id))
            .headOption
            .map(place =>
              name -> Place.Called(
                id = place.id,
                standing = place.standing
              )
            )
        }.toMap
      )
    }

    def gazetteer(ids: Vector[Place.Id]): Either[Problems, Place.Gazetteer] = {
      val catalogue = state.get()
      val start = ids.distinct.filter(catalogue.places.contains).toSet
      val reached = ancestors(catalogue, frontier = start, reached = start)
      Right(
        Place.Gazetteer(
          nodes = reached.toVector.sorted.flatMap(catalogue.places.get).map(node),
          links = catalogue.scopeRelations
            .filter(relation => reached.contains(relation.child) && reached.contains(relation.parent))
            .sortBy(relation => (relation.child, relation.parent))
            .map(relation =>
              Place.Gazetteer.Link(
                child = relation.child,
                parent = relation.parent,
                bounds = Place.Bounds(
                  start = relation.span.start.map(Place.Moment.lift.carried(_)),
                  end = relation.span.end.map(Place.Moment.lift.carried(_))
                )
              )
            )
        )
      )
    }

    private def node(place: Place): Place.Node =
      Place.Node(
        id = place.id,
        label = place.label,
        kind = place.kind,
        bounds = Place.Bounds(
          start = place.period.start.map(Place.Moment.lift.carried(_)),
          end = place.period.end.map(Place.Moment.lift.carried(_))
        ),
        standing = place.standing,
        withdrawal = place.withdrawal
      )

    @tailrec private def ancestors(
        catalogue: CatalogueState,
        frontier: Set[Place.Id],
        reached: Set[Place.Id]
    ): Set[Place.Id] =
      val parents = catalogue.scopeRelations.iterator
        .filter(relation => frontier.contains(relation.child))
        .map(_.parent)
        .filterNot(reached.contains)
        .toSet
      if parents.isEmpty then reached
      else ancestors(catalogue, frontier = parents, reached = reached ++ parents)

    private def reach(catalogue: CatalogueState, asked: Place.Id, period: Option[Period]): Option[Place.Scope.Reach] =
      val target = if catalogue.places.contains(asked) then Some(asked) else catalogue.renamed.get(asked)
      target
        .flatMap(catalogue.places.get)
        .map(place =>
          Place.Scope.Reach(
            place = place.id,
            label = place.label,
            within = descendants(catalogue, frontier = Set(place.id), reached = Set(place.id), period).toVector.sorted
          )
        )

    @tailrec private def descendants(
        catalogue: CatalogueState,
        frontier: Set[Place.Id],
        reached: Set[Place.Id],
        period: Option[Period]
    ): Set[Place.Id] =
      val children = catalogue.scopeRelations.iterator
        .filter(relation => frontier.contains(relation.parent))
        .filter(relation => period.forall(relation.span.meets))
        .map(_.child)
        .filter(child => catalogue.places.get(child).exists(_.provenance == Place.Provenance.Curated))
        .filterNot(reached.contains)
        .toSet
      if children.isEmpty then reached
      else descendants(catalogue, frontier = children, reached = reached ++ children, period)
