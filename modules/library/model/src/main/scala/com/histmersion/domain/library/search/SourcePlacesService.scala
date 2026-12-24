package com.histmersion
package domain.library.search

import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.database.{SharedState, Writes}

trait SourcePlacesService:
  def drift: Either[Problems, Vector[SourcePlaces.Drift]]
  def rebuild(using Granted.LibraryRepair): Either[Problems, SourcePlaces.Rebuilt]
  def restored(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, SourcePlaces.Rebuilt]

object SourcePlacesService:
  def apply(transactor: Transactor, repository: SourcePlaces.Repository): SourcePlacesService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: SourcePlaces.Repository)
      extends SourcePlacesService:
    def drift: Either[Problems, Vector[SourcePlaces.Drift]] = transactor.read(repository.drift)

    def rebuild(using Granted.LibraryRepair): Either[Problems, SourcePlaces.Rebuilt] =
      transactor.write(repository.rebuild)

    def restored(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, SourcePlaces.Rebuilt] =
      summon[Writes.Quiet](transactor.write(repository.rebuild)).flatten

  final class InMemory(placed: SharedState[Vector[Search.Placed]]) extends SourcePlacesService:
    def drift: Either[Problems, Vector[SourcePlaces.Drift]] = Right(Vector.empty)

    def rebuild(using Granted.LibraryRepair): Either[Problems, SourcePlaces.Rebuilt] = Right(rebuilt)

    def restored(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, SourcePlaces.Rebuilt] =
      summon[Writes.Quiet](rebuilt)

    private def rebuilt: SourcePlaces.Rebuilt =
      SourcePlaces.Rebuilt(SourcePlaces.Count.of(SourcePlaces.of(placed.get())))
