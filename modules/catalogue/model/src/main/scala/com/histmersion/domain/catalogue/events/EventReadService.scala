package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.CatalogueState
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.problem.Problems
import util.database.SharedState

private[histmersion] trait EventReadService:
  def namesOf(id: Event.Id): Either[Problems, Option[Vector[String]]]
  def labelOf(id: Event.Id): Either[Problems, Option[Event.Label]]
  def renamedTo(id: Event.Id): Either[Problems, Option[Event.Id]]
  def nearFindings(
      id: Event.Id,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years,
      limit: EventService.Limit
  ): Either[Problems, Vector[Event.FindingRef]]

object EventReadService:
  trait Repository:
    def namesOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Vector[String]]]
    def labelOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Label]]
    def renamedTo(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]]
    def nearFindingsPublic(
        id: Event.Id,
        km: EventService.Tolerance.Km,
        years: EventService.Tolerance.Years,
        limit: EventService.Limit
    )(using ReadTx): Either[Problems, Vector[Event.FindingRef]]

  def apply(transactor: Transactor, repository: Repository): EventReadService = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends EventReadService:
    def namesOf(id: Event.Id): Either[Problems, Option[Vector[String]]] = transactor.read(repository.namesOf(id))
    def labelOf(id: Event.Id): Either[Problems, Option[Event.Label]] = transactor.read(repository.labelOf(id))
    def renamedTo(id: Event.Id): Either[Problems, Option[Event.Id]] = transactor.read(repository.renamedTo(id))
    def nearFindings(
        id: Event.Id,
        km: EventService.Tolerance.Km,
        years: EventService.Tolerance.Years,
        limit: EventService.Limit
    ): Either[Problems, Vector[Event.FindingRef]] =
      transactor.read(repository.nearFindingsPublic(id, km, years, limit))

  final class InMemory(state: SharedState[CatalogueState], geometry: Event.Geometry.Codec) extends EventReadService:
    def namesOf(id: Event.Id): Either[Problems, Option[Vector[String]]] =
      Right(
        state
          .get()
          .events
          .get(id)
          .map(event =>
            Event.Label
              .rawOf(event.label) +: event.names.map(Event.Names.rawOf).filterNot(_ == Event.Label.rawOf(event.label))
          )
      )
    def labelOf(id: Event.Id): Either[Problems, Option[Event.Label]] =
      Right(state.get().events.get(id).map(_.label))
    def renamedTo(id: Event.Id): Either[Problems, Option[Event.Id]] =
      Right(
        state.get().eventAliases.get(Event.Id.rawOf(id))
      )
    def nearFindings(
        id: Event.Id,
        km: EventService.Tolerance.Km,
        years: EventService.Tolerance.Years,
        limit: EventService.Limit
    ): Either[Problems, Vector[Event.FindingRef]] =
      EventService.nearFindingsIn(state.get(), geometry, id, km, years, limit)
