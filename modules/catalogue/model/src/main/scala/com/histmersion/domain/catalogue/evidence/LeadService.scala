package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{Event, EventService}
import domain.catalogue.places.CatalogueState
import domain.kernel.database.Transactor
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year

import java.util.concurrent.atomic.AtomicReference

trait LeadService:
  def leads(
      query: Event.Query,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years,
      limit: EventService.Limit,
      offset: EventService.Offset
  )(using Granted.CatalogueRead): Either[Problems, Event.Lead.Page]

object LeadService:
  def apply(
      transactor: Transactor,
      repository: EventService.Repository,
      sources: Event.Query.SourceFilter
  ): LeadService =
    Implementation(transactor = transactor, repository = repository, sources = sources)

  final private class Implementation(
      transactor: Transactor,
      repository: EventService.Repository,
      sources: Event.Query.SourceFilter
  ) extends LeadService:
    def leads(
        query: Event.Query,
        km: EventService.Tolerance.Km,
        years: EventService.Tolerance.Years,
        limit: EventService.Limit,
        offset: EventService.Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Event.Lead.Page] =
      transactor.read(repository.leads(query.normalized, sources, km, years, limit, offset))

  final class InMemory(
      state: AtomicReference[CatalogueState],
      geometry: Event.Geometry.Codec,
      proximity: EventService.Proximity,
      catalogues: Vector[Event.CatalogueInfo] = Vector.empty,
      sources: Event.Query => Option[Vector[Event.Citekey]] = _ => None,
      source: Event.Citekey => Option[(Option[Event.SourceRef.Title], Option[Year])] = _ => None
  ) extends LeadService:
    private val events =
      EventService.InMemory(state, geometry, proximity, catalogues, sources, source)

    def leads(
        query: Event.Query,
        km: EventService.Tolerance.Km,
        years: EventService.Tolerance.Years,
        limit: EventService.Limit,
        offset: EventService.Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Event.Lead.Page] =
      events.leads(query, km, years, limit, offset)
