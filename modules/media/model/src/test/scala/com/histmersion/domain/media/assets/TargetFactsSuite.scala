package com.histmersion
package domain.media.assets

import domain.catalogue.places.Place
import domain.kernel.time.Year

import munit.FunSuite

final class TargetFactsSuite extends FunSuite:
  test("every target kind round trips through its stored word and key"):
    val targets = Vector(
      PictureTarget.Place(PictureTarget.Id("zq_place")),
      PictureTarget.Event(PictureTarget.Id("zq_event")),
      PictureTarget.Source(Asset.Source("zqfig2001_tell"))
    )
    targets.foreach(target => assertEquals(PictureTarget.from(target.word, target.key), Some(target)))
    assertEquals(PictureTarget.from("unknown", PictureTarget.Id("zq_place")), None)

  test("every displayed role uses the adopted schema's exact word"):
    assertEquals(
      MediaRole.values.toVector.map(_.word),
      Vector(
        "image",
        "aerial-view",
        "plan",
        "locator-map",
        "route-map",
        "depiction",
        "object",
        "map",
        "cover",
        "illustration"
      )
    )

  test("target fixtures retain partial dates and refuse an absent target"):
    val target = PictureTarget.Place(PictureTarget.Id("zq_place"))
    val location = TargetFacts.Location(
      Asset.Period.from(start = Some(Year(-1600L)), end = None).getOrElse(fail("period")),
      Some(Asset.Geometry.point(Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.5))))
    )
    val facts = TargetFacts.Known[Unit](Map(target -> location))
    assertEquals(facts.current((), target), Right(location))
    assert(facts.current((), PictureTarget.Event(PictureTarget.Id("zq_absent"))).isLeft)
