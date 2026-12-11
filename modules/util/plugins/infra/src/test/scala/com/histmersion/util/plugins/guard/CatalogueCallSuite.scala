package com.histmersion
package util.plugins.guard

import plugin.api.{
  CatalogueEvent,
  CataloguePage,
  CatalogueQuery,
  EventCatalogue,
  Http,
  Latitude,
  Licence,
  Longitude,
  Plugin,
  Registry,
  WikidataId,
  Year
}
import util.plugins.{ProviderCalled, Staged}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class CatalogueCallSuite extends FunSuite:
  private val event = CatalogueEvent(
    CatalogueEvent.Id("event"),
    CatalogueEvent.Url("https://example.org/event"),
    CatalogueEvent.Label("Event"),
    CatalogueEvent.Kind("event"),
    notBefore = None,
    notAfter = None
  )
  private val present = Year(2026)
  private val query = CatalogueQuery(None, present)
  private val owner = Plugin.Info.Id("fixture")
  private def http: Http = new Http:
    def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] = Left(
      Plugin.Failure.Unreachable
    )
  private val clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC)

  private def call(
      initial: Vector[EventCatalogue.ReadPart],
      pages: Map[EventCatalogue.ReadPart, Either[Plugin.Failure, CataloguePage]],
      floor: Option[Year] = None
  ): CatalogueCall =
    val catalogue = new EventCatalogue:
      def title: EventCatalogue.Title = EventCatalogue.Title("Crafted")
      def licence: Licence = Licence("CC0-1.0")
      def citation: EventCatalogue.Citation = EventCatalogue.Citation("Crafted")
      def home: EventCatalogue.Home = EventCatalogue.Home("https://example.org")
      override def floorYear: Option[Year] = floor
      def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] = initial
      def read(
          part: EventCatalogue.ReadPart,
          query: CatalogueQuery,
          http: Http^
      ): Either[Plugin.Failure, CataloguePage] = pages.getOrElse(part, Left(Plugin.Failure.NotFound))
    Guarded(Duration.ofSeconds(5L), clock, ProviderCalled.Journal.none)
      .catalogue(Staged.Contribution(owner, Registry.Id("events"), catalogue))

  test("imports enumerate distinct parts, follow pages, stop cycles and continue after failed pages"):
    val one = EventCatalogue.ReadPart("one")
    val two = EventCatalogue.ReadPart("two")
    val three = EventCatalogue.ReadPart("three")
    val failed = EventCatalogue.ReadPart("failed")
    val report = call(
      Vector(one, one, two, failed, three),
      Map(
        one -> Right(CataloguePage(Vector(event), Some(CataloguePage.Next("two")))),
        two -> Right(CataloguePage(Vector(event), Some(CataloguePage.Next("one")))),
        failed -> Left(Plugin.Failure.Unreachable),
        three -> Right(CataloguePage(Vector(event), Some(CataloguePage.Next("three"))))
      )
    ).imported(query, http, present)
    assertEquals(report.parts, Vector(one, two, failed, three))
    assertEquals(report.pages.map(_.part), Vector(one, two, failed, three))
    assertEquals(report.pages.map(_.result.isRight), Vector(true, true, false, true))
    assertEquals(report.accepted.size, 3)
    assertEquals(report.failure, None)

  test("record failures stay per record while optional invalid values are left out"):
    val malformed = Vector(
      event.modify(_.id).setTo(CatalogueEvent.Id(" ")),
      event.modify(_.label).setTo(CatalogueEvent.Label(" ")),
      event.modify(_.historicity).setTo(CatalogueEvent.Historicity("invented")),
      event.modify(_.notBefore).setTo(Some(Year(0))),
      event.modify(_.central).setTo(Some(Year(-10000001))),
      event.modify(_.notBefore).setTo(Some(Year(100))).modify(_.notAfter).setTo(Some(Year(99)))
    )
    malformed.foreach(input => assert(CatalogueCall.checked(input, present, None).isLeft))
    val optional = event
      .modify(_.lat)
      .setTo(Some(Latitude.of(Double.NaN)))
      .modify(_.lon)
      .setTo(Some(Longitude(30.0)))
      .modify(_.wikidata)
      .setTo(Some(WikidataId("bad")))
    val kept = CatalogueCall.checked(optional, present, None).fold(f => fail(f.toString), identity)
    assertEquals(kept.record.lat, None)
    assertEquals(kept.record.lon, None)
    assertEquals(kept.record.wikidata, None)
    assertEquals(
      kept.leftOut,
      Vector(Plugin.Failure.Field("lat"), Plugin.Failure.Field("position"), Plugin.Failure.Field("wikidata"))
    )
    val part = EventCatalogue.ReadPart("one")
    val report =
      call(Vector(part), Map(part -> Right(CataloguePage(malformed :+ optional)))).imported(query, http, present)
    assertEquals(report.refused.size, malformed.size)
    assertEquals(report.accepted.size, 1)
    assertEquals(report.leftOut.size, 3)

  test("imports apply the catalogue floor and injected present to dated records"):
    val input = event
      .modify(_.central)
      .setTo(Some(Year(2026)))
      .modify(_.plusMinus)
      .setTo(Some(CatalogueEvent.PlusMinus(2L)))
    val part = EventCatalogue.ReadPart("one")
    val report = call(Vector(part), Map(part -> Right(CataloguePage(Vector(input)))), Some(Year(2025)))
      .imported(query, http, present)
    assertEquals(
      report.accepted.map(record => (record.record.notBefore, record.record.notAfter)),
      Vector((Some(Year(2025)), Some(Year(2026))))
    )
    assertEquals(report.accepted.map(_.record.central), Vector(Some(Year(2026))))
    assertEquals(report.accepted.map(_.record.plusMinus), Vector(Some(CatalogueEvent.PlusMinus(2L))))

  test("central years derive once across BCE and CE, with floor and present clamping"):
    val stated =
      event.modify(_.central).setTo(Some(Year(79))).modify(_.plusMinus).setTo(Some(CatalogueEvent.PlusMinus(2L)))
    val dated = CatalogueCall.checked(stated, present, None).fold(f => fail(f.toString), _.record)
    assertEquals(
      (dated.notBefore, dated.beginBy, dated.endFrom, dated.notAfter),
      (Some(Year(77)), None, None, Some(Year(81)))
    )
    assertEquals(CatalogueCall.checked(dated, present, None).map(_.record), Right(dated))
    val crossing =
      stated.modify(_.central).setTo(Some(Year(-1))).modify(_.plusMinus).setTo(Some(CatalogueEvent.PlusMinus(1L)))
    assertEquals(
      CatalogueCall.checked(crossing, present, None).map(r => (r.record.notBefore, r.record.notAfter)),
      Right((Some(Year(-2)), Some(Year(1))))
    )
    val future = stated.modify(_.central).setTo(Some(Year(2026)))
    assertEquals(
      CatalogueCall.checked(future, present, Some(Year(2025))).map(r => (r.record.notBefore, r.record.notAfter)),
      Right((Some(Year(2025)), Some(Year(2026))))
    )
    val precise = stated.modify(_.notBefore).setTo(Some(Year(70))).modify(_.notAfter).setTo(Some(Year(90)))
    assertEquals(
      CatalogueCall.checked(precise, present, None).map(r => (r.record.notBefore, r.record.notAfter)),
      Right((Some(Year(70)), Some(Year(90))))
    )

  test("record normalization retains stated values and refines the host's event vocabulary"):
    val input = event
      .modify(_.id)
      .setTo(CatalogueEvent.Id(" event "))
      .modify(_.label)
      .setTo(CatalogueEvent.Label(" Volcano event "))
      .modify(_.kind)
      .setTo(CatalogueEvent.Kind("natural_disaster"))
      .modify(_.names)
      .setTo(
        Vector(CatalogueEvent.Names(" Volcano event "), CatalogueEvent.Names(" Other "), CatalogueEvent.Names("Other"))
      )
      .modify(_.description)
      .setTo(Some(CatalogueEvent.Description(" ")))
      .modify(_.plusMinus)
      .setTo(Some(CatalogueEvent.PlusMinus(-1L)))
    val kept = CatalogueCall.checked(input, present, None).fold(f => fail(f.toString), identity)
    assertEquals(kept.input, input)
    assertEquals(kept.record.id, CatalogueEvent.Id("event"))
    assertEquals(kept.record.kind, CatalogueEvent.Kind("eruption"))
    assertEquals(kept.record.names, Vector(CatalogueEvent.Names("Other")))
    assertEquals(kept.record.description, None)
    assertEquals(kept.record.plusMinus, None)
