package com.histmersion
package fixtures.testkitprobe

import plugin.api.{
  CatalogueEvent,
  CataloguePage,
  CatalogueQuery,
  Credential,
  EventCatalogue,
  Http,
  Licence,
  Plugin,
  Year
}

import scala.language.experimental.captureChecking

final class CatalogueProbe(entry: Http.Url, other: Http.Url, credential: Option[Credential]) extends EventCatalogue:
  def title: EventCatalogue.Title = EventCatalogue.Title("Crafted events")
  def licence: Licence = Licence("CC0-1.0")
  def citation: EventCatalogue.Citation = EventCatalogue.Citation("Crafted fixture")
  def home: EventCatalogue.Home = EventCatalogue.Home.of(entry.plain)
  def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] = Vector(EventCatalogue.ReadPart("one"))
  def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
    val path = if part == EventCatalogue.ReadPart("ungranted") then other else entry
    http
      .get(
        path,
        credential.toVector.map(key => Http.Header(Http.Header.Name("authorization"), Http.Header.Value.Bearer(key)))
      )
      .map(_ =>
        if part == EventCatalogue.ReadPart("two") then
          CataloguePage(
            Vector(CatalogueProbe.event(entry, CatalogueEvent.Id("dated"), Some(Year(79)))),
            Some(CataloguePage.Next("one"))
          )
        else
          CataloguePage(
            Vector(CatalogueProbe.event(entry), CatalogueProbe.event(entry, CatalogueEvent.Id(" "))),
            Some(CataloguePage.Next("two"))
          )
      )
  override def reread(stored: CatalogueEvent): Option[CatalogueEvent] = Some(stored)

object CatalogueProbe:
  def event(
      url: Http.Url,
      id: CatalogueEvent.Id = CatalogueEvent.Id("fixture"),
      central: Option[Year] = None
  ): CatalogueEvent = CatalogueEvent(
    id,
    CatalogueEvent.Url.of(url.plain),
    CatalogueEvent.Label("Crafted event"),
    CatalogueEvent.Kind("eruption"),
    notBefore = None,
    notAfter = None,
    raw = Some(CatalogueEvent.Raw("{}")),
    central = central,
    plusMinus = central.map(_ => CatalogueEvent.PlusMinus(2L))
  )
