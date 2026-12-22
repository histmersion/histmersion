package com.histmersion
package domain.library

import api.kernel.time.Year as WireYear
import api.library.findings.Finding as WireFinding
import api.library.search.Search as Wire
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.time.Year
import domain.library.search.Filter
import domain.library.sources.Source

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class SearchControllersSuite extends FunSuite:
  private def controllers: SearchControllers.type = SearchControllers

  private def asked: Wire.Asked = Wire.Asked(
    q = Some(Wire.Words("storm")),
    tag = List(Wire.Tag("bronze")),
    author = List(Wire.Author("Doe")),
    place = List(Wire.Place("zz_hill")),
    topic = List(Wire.Topic("war")),
    status = List(Wire.Status("contested")),
    yearFrom = Some(WireYear(1990L)),
    yearTo = Some(WireYear(2000L)),
    from = Some(WireYear(-1400L)),
    to = Some(WireYear(-1200L)),
    minLon = Some(WireFinding.Degrees(30.0)),
    minLat = Some(WireFinding.Degrees(35.0)),
    maxLon = Some(WireFinding.Degrees(40.0)),
    maxLat = Some(WireFinding.Degrees(42.0)),
    sort = Some(Wire.Sort("cited")),
    limit = None,
    offset = None,
    title = Some(Wire.TitlePart("god"))
  )

  test("every field of a search request reaches the filter the service is asked"):
    val parsed = controllers.parsed(asked)
    assertEquals(parsed.map(_.words), Right(Some(Filter.Words("storm"))))
    assertEquals(parsed.map(_.title), Right(Some(Filter.TitlePart("god"))))
    assertEquals(parsed.map(_.tags), Right(Vector(Filter.Tag("bronze"))))
    assertEquals(parsed.map(_.authors), Right(Vector(Filter.AuthorPart("Doe"))))
    assertEquals(parsed.map(_.places), Right(Vector(Filter.PlaceWord("zz_hill"))))
    assertEquals(parsed.map(_.topics), Right(Vector(Filter.Topic("war"))))
    assertEquals(parsed.map(_.statuses), Right(Vector(Source.Status.Contested)))
    assertEquals(parsed.map(_.years), Right(Filter.Bounds(lower = Some(Year(1990L)), upper = Some(Year(2000L)))))
    assertEquals(parsed.map(_.span), Right(Filter.Bounds(lower = Some(Year(-1400L)), upper = Some(Year(-1200L)))))
    assertEquals(
      parsed.map(_.box),
      Right(
        Some(Filter.Box(west = Longitude(30.0), south = Latitude(35.0), east = Longitude(40.0), north = Latitude(42.0)))
      )
    )
    assertEquals(parsed.map(_.sort), Right(Filter.Sort.Cited))

  test("an unknown status or sort is refused, and a box needs all four sides"):
    assert(controllers.parsed(asked.modify(_.status).setTo(List(Wire.Status("nonsense")))).isLeft)
    assert(controllers.parsed(asked.modify(_.sort).setTo(Some(Wire.Sort("nonsense")))).isLeft)
    assertEquals(controllers.parsed(asked.modify(_.minLat).setTo(None)).map(_.box), Right(None))
