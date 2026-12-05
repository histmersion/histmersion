package com.histmersion.domain.catalogue.places

import com.histmersion.domain.catalogue.CatalogueState
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Period
import com.histmersion.kernel.Words
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec

trait PlaceScopeService:
  def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope]
  def named(parts: Vector[Place.Name]): Either[Problems, Map[Place.Name, Vector[Place.Id]]]
  def labelled(ids: Vector[Place.Id]): Either[Problems, Vector[Place]]
  def called(names: Vector[Place.Name]): Either[Problems, Map[Place.Name, Place.Called]]
  def gazetteer(ids: Vector[Place.Id]): Either[Problems, Place.Gazetteer]

object PlaceScopeService:
  def apply(transactor: Transactor, repository: Place.Scope.Repository): PlaceScopeService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Place.Scope.Repository)
      extends PlaceScopeService:
    def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope] =
      if asked.isEmpty then Right(Place.Scope.empty) else transactor.read(repository.scopeOf(asked.distinct, period))

    def named(parts: Vector[Place.Name]): Either[Problems, Map[Place.Name, Vector[Place.Id]]] =
      if parts.isEmpty then Right(Map.empty) else transactor.read(repository.named(parts.distinct))

    def labelled(ids: Vector[Place.Id]): Either[Problems, Vector[Place]] =
      if ids.isEmpty then Right(Vector.empty) else transactor.read(repository.labelled(ids.distinct))

    def called(names: Vector[Place.Name]): Either[Problems, Map[Place.Name, Place.Called]] =
      if names.isEmpty then Right(Map.empty) else transactor.read(repository.called(names.distinct))

    def gazetteer(ids: Vector[Place.Id]): Either[Problems, Place.Gazetteer] =
      if ids.isEmpty then Right(Place.Gazetteer.empty) else transactor.read(repository.gazetteer(ids.distinct))

  final class InMemory(state: AtomicReference[CatalogueState]) extends PlaceScopeService:
    def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope] =
      val catalogue = state.get()
      Right(Place.Scope(asked.distinct.flatMap(id => reach(catalogue, id, period).map(id -> _)).toMap))

    def named(parts: Vector[Place.Name]): Either[Problems, Map[Place.Name, Vector[Place.Id]]] =
      val catalogue = state.get()
      Right(
        parts.distinct.map { part =>
          part -> catalogue.names.toVector
            .filter((_, names) => Words.whole(part).found(names)(name => Vector(Words.text(name))).nonEmpty)
            .map((id, _) => id)
            .sorted
        }.toMap
      )

    def labelled(ids: Vector[Place.Id]): Either[Problems, Vector[Place]] =
      val catalogue = state.get()
      Right(ids.distinct.flatMap(catalogue.places.get).sortBy(place => (Words.text(place.label), place.id)))

    def called(names: Vector[Place.Name]): Either[Problems, Map[Place.Name, Place.Called]] =
      val catalogue = state.get()
      Right(
        names.distinct.flatMap { name =>
          val asked = Words.text(name)
          catalogue.names.toVector
            .filter((_, known) => known.exists(one => Ordering[Words.Text].equiv(Words.text(one), asked)))
            .flatMap((id, _) => catalogue.places.get(id))
            .sortBy(place => (!Ordering[Words.Text].equiv(Words.text(place.label), asked), place.id))
            .headOption
            .map(place =>
              name -> Place.Called(
                id = place.id,
                standing =
                  if catalogue.contested.contains(place.id) then Place.Standing.Contested else Place.Standing.Settled
              )
            )
        }.toMap
      )

    def gazetteer(ids: Vector[Place.Id]): Either[Problems, Place.Gazetteer] =
      val catalogue = state.get()
      val start = ids.distinct.filter(catalogue.places.contains).toSet
      val reached = ancestors(catalogue, frontier = start, reached = start)
      Right(
        Place.Gazetteer(
          nodes = reached.toVector.sorted.flatMap(catalogue.places.get).map(place => node(catalogue, place)),
          links = catalogue.relations
            .filter(relation => reached.contains(relation.child) && reached.contains(relation.parent))
            .sortBy(relation => (relation.child, relation.parent))
            .map(relation =>
              Place.Link(child = relation.child, parent = relation.parent, bounds = Place.Bounds.of(relation.span))
            )
        )
      )

    private def node(catalogue: CatalogueState, place: Place): Place.Node =
      Place.Node(
        id = place.id,
        label = place.label,
        kind = catalogue.kinds.getOrElse(place.id, Place.Kind.region),
        bounds = Place.Bounds.of(catalogue.spans.getOrElse(place.id, Place.Span.open)),
        standing = if catalogue.contested.contains(place.id) then Place.Standing.Contested else Place.Standing.Settled,
        withdrawal =
          if catalogue.withdrawn.contains(place.id) then Place.Withdrawal.Withdrawn else Place.Withdrawal.Current
      )

    @tailrec private def ancestors(
        catalogue: CatalogueState,
        frontier: Set[Place.Id],
        reached: Set[Place.Id]
    ): Set[Place.Id] =
      val parents = catalogue.relations.iterator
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
      val children = catalogue.relations.iterator
        .filter(relation => frontier.contains(relation.parent))
        .filter(relation => period.forall(relation.span.meets))
        .map(_.child)
        .filter(child => catalogue.places.get(child).exists(_.provenance == Place.Provenance.Curated))
        .filterNot(reached.contains)
        .toSet
      if children.isEmpty then reached
      else descendants(catalogue, frontier = children, reached = reached ++ children, period)
