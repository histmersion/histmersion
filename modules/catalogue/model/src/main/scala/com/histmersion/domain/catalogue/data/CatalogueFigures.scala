package com.histmersion
package domain.catalogue.data

import domain.catalogue.events.EventService
import domain.catalogue.periods.PeriodService
import domain.catalogue.places.PlaceService
import domain.kernel.problem.Problems
import util.data.diagnostics.{Figure, Figures}
import util.data.registry.Contribution

final class CatalogueFigures(events: EventService, places: PlaceService, periods: PeriodService) extends Figures:
  def owner: Contribution.Owner = CatalogueProtocol.contribution.owner

  def counted(): Either[Problems, Vector[Figure]] =
    for
      eventCount <- events.counted
      placeCount <- places.counted
      dated <- periods.figures
    yield Vector(
      Figure(Figure.Noun("events"), eventCount),
      Figure(Figure.Noun("places"), placeCount),
      Figure(Figure.Noun("periods"), dated.periods),
      Figure(Figure.Noun("presets"), dated.presets)
    )
