package com.histmersion
package plugin.api

import munit.FunSuite

final class GazetteerSpiSuite extends FunSuite:
  test("periods keep astronomical years and refuse an inverted range"):
    val period = Period.from(start = Year(-1600), end = Year(-1500)).toOption.get
    assertEquals(period.start, Year(-1600))
    assertEquals(period.end, Year(-1500))
    assertEquals(Period.point(Year(0)).start, Year(0))
    assertEquals(
      Period.from(start = Year(1), end = Year(-1)),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("period")))
    )

  test("gazetteers carry names, hierarchy, open periods, geometry and provenance without judging licences"):
    val period = Period.point(Year(-1600))
    val name = GazetteerName(
      GazetteerName.Name("Crafted name"),
      GazetteerName.Lang("en"),
      Some(period),
      Some(GazetteerOpenSide.End)
    )
    val relation = GazetteerRelation(
      GazetteerRelation.ChildId("child"),
      GazetteerRelation.ParentId("parent"),
      period = Some(period),
      open = Some(GazetteerOpenSide.Start)
    )
    val place = GazetteerPlace(
      GazetteerPlace.Id("child"),
      GazetteerPlace.Label("Crafted place"),
      GazetteerPlace.Kind("site"),
      geometry = Some(GazetteerPlace.Geometry("{\"type\":\"Point\",\"coordinates\":[1,2]}")),
      period = Some(period),
      source = Some(GazetteerPlace.Source("Crafted source")),
      properties = Some(GazetteerPlace.Properties("{}")),
      names = Vector(name),
      relations = Vector(relation)
    )
    assertEquals(place.names.headOption.map(_.open), Some(Some(GazetteerOpenSide.End)))
    assertEquals(place.relations.headOption.map(_.kind), Some(GazetteerRelation.Kind("part_of")))
    assertEquals(place.period, Some(period))
    assertEquals(
      GazetteerRights(Licence("provider's own terms"), GazetteerRights.Credit("Crafted")).licence.plain,
      "provider's own terms"
    )
