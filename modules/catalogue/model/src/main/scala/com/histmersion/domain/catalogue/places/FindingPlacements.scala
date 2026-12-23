package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.database.SharedState
import util.runtime.Live

trait FindingPlacements:
  def replaced(source: FindingPlaces.Source)(using Granted.LibraryWrite): Either[Problems, Unit]

object FindingPlacements:
  def apply(
      transactor: Transactor,
      repository: FindingPlaces.Repository,
      tolerance: Live[GazetteerService.ToleranceKm]
  ): FindingPlacements =
    Implementation(transactor, repository, tolerance)

  final private class Implementation(
      transactor: Transactor,
      repository: FindingPlaces.Repository,
      tolerance: Live[GazetteerService.ToleranceKm]
  ) extends FindingPlacements:
    def replaced(source: FindingPlaces.Source)(using Granted.LibraryWrite): Either[Problems, Unit] =
      transactor.write(repository.materialiseSources(Vector(source.uid), tolerance.current))

  final class InMemory(
      state: SharedState[CatalogueState],
      codec: Event.Geometry.Codec,
      tolerance: Live[GazetteerService.ToleranceKm]
  ) extends FindingPlacements:
    def replaced(source: FindingPlaces.Source)(using Granted.LibraryWrite): Either[Problems, Unit] =
      state.joined {
        val _ =
          CatalogueState.updated(state)(before => FindingPlaces.replaced(before, source, codec, tolerance.current))
        Right(())
      }
