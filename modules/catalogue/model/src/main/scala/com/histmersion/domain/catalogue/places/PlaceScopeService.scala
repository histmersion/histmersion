package com.histmersion.domain.catalogue.places

import com.histmersion.domain.catalogue.CatalogueState
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Period
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec

trait PlaceScopeService:
  def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope]

object PlaceScopeService:
  def apply(transactor: Transactor, repository: Place.Scope.Repository): PlaceScopeService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Place.Scope.Repository)
      extends PlaceScopeService:
    def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope] =
      if asked.isEmpty then Right(Place.Scope.empty) else transactor.read(repository.scopeOf(asked.distinct, period))

  final class InMemory(state: AtomicReference[CatalogueState]) extends PlaceScopeService:
    def scopeOf(asked: Vector[Place.Id], period: Option[Period]): Either[Problems, Place.Scope] =
      val catalogue = state.get()
      Right(Place.Scope(asked.distinct.flatMap(id => reach(catalogue, id, period).map(id -> _)).toMap))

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
