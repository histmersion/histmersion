package com.histmersion.fixtures.testkitprobe

import scala.language.experimental.captureChecking
import com.histmersion.plugin.api.{CatalogueEvent, CataloguePage, CatalogueQuery, EventCatalogue, Http, Licence, Plugin}

final class CatalogueProbe(entry: Http.Url, other: Http.Url, retained: Http^) extends EventCatalogue:
  def title: EventCatalogue.Title = EventCatalogue.Title("Crafted events")
  def licence: Licence = Licence("CC0-1.0")
  def citation: EventCatalogue.Citation = EventCatalogue.Citation("Crafted fixture")
  def home: EventCatalogue.Home = EventCatalogue.Home.of(entry.plain)
  def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] = Vector(EventCatalogue.ReadPart("one"))
  def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
    val path = if part == EventCatalogue.ReadPart("ungranted") then other else entry
    retained
      .get(path, Vector.empty)
      .flatMap(_ => http.get(path, Vector.empty))
      .map(_ => CataloguePage(Vector(CatalogueProbe.event(entry)), Some(CataloguePage.Next("two"))))
  override def reread(stored: CatalogueEvent): Option[CatalogueEvent] = Some(stored)

object CatalogueProbe:
  def event(url: Http.Url): CatalogueEvent = CatalogueEvent(
    CatalogueEvent.Id("fixture"),
    CatalogueEvent.Url.of(url.plain),
    CatalogueEvent.Label("Crafted event"),
    CatalogueEvent.Kind("eruption"),
    notBefore = None,
    notAfter = None,
    raw = Some(CatalogueEvent.Raw("{}"))
  )
