package com.histmersion
package util.plugins.guard

import plugin.api.{
  GazetteerName,
  GazetteerOpenSide,
  GazetteerPlace,
  GazetteerRelation,
  GazetteerRights,
  GazetteerSource,
  Http,
  Licence,
  Period,
  Plugin,
  Registry,
  Year
}
import util.plugins.{ProviderCalled, Staged}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class GazetteerCallSuite extends FunSuite:
  private val place =
    GazetteerPlace(GazetteerPlace.Id("place"), GazetteerPlace.Label("Place"), GazetteerPlace.Kind("site"))
  private val credit = GazetteerRights.Credit(" Dataset credit ")
  private def http: Http = new Http:
    def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] = Left(
      Plugin.Failure.Unreachable
    )

  test("places require ids, kinds, JSON objects and consistent periods on every dated component"):
    val invalid = Vector(
      place.modify(_.id).setTo(GazetteerPlace.Id(" ")),
      place.modify(_.kind).setTo(GazetteerPlace.Kind(" ")),
      place.modify(_.geometry).setTo(Some(GazetteerPlace.Geometry("{broken"))),
      place.modify(_.geometry).setTo(Some(GazetteerPlace.Geometry("[]"))),
      place.modify(_.properties).setTo(Some(GazetteerPlace.Properties("null"))),
      place.modify(_.open).setTo(Some(GazetteerOpenSide.Start)),
      place.modify(_.period).setTo(Some(Period.point(Year(0)))),
      place
        .modify(_.names)
        .setTo(Vector(GazetteerName(GazetteerName.Name("Name"), open = Some(GazetteerOpenSide.End)))),
      place
        .modify(_.relations)
        .setTo(Vector(GazetteerRelation(GazetteerRelation.ChildId("child"), GazetteerRelation.ParentId(" ")))),
      place
        .modify(_.relations)
        .setTo(
          Vector(
            GazetteerRelation(
              GazetteerRelation.ChildId("child"),
              GazetteerRelation.ParentId("parent"),
              open = Some(GazetteerOpenSide.Start)
            )
          )
        )
    )
    invalid.foreach(input => assert(GazetteerCall.checked(input, credit).isLeft))
    val valid = place
      .modify(_.geometry)
      .setTo(Some(GazetteerPlace.Geometry("{}")))
      .modify(_.properties)
      .setTo(Some(GazetteerPlace.Properties("{}")))
      .modify(_.period)
      .setTo(Some(Period.point(Year(-1))))
      .modify(_.open)
      .setTo(Some(GazetteerOpenSide.Start))
    assert(GazetteerCall.checked(valid, credit).isRight)

  test("dataset credit is trimmed, absent when blank and never replaces an explicit source"):
    assertEquals(
      GazetteerCall.checked(place, credit).map(_.source),
      Right(Some(GazetteerPlace.Source("Dataset credit")))
    )
    assertEquals(GazetteerCall.checked(place, GazetteerRights.Credit(" ")).map(_.source), Right(None))
    val own = place.modify(_.source).setTo(Some(GazetteerPlace.Source("Own credit")))
    assertEquals(GazetteerCall.checked(own, credit), Right(own))

  test("the production runner refuses malformed places individually and returns the valid credited places"):
    val source = new GazetteerSource:
      def title: GazetteerSource.Title = GazetteerSource.Title("Crafted")
      def rights: GazetteerRights = GazetteerRights(Licence("CC0-1.0"), credit)
      def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]] = Right(
        Vector(
          place.modify(_.geometry).setTo(Some(GazetteerPlace.Geometry("not json"))),
          place
        )
      )
    val clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC)
    val guarded = Guarded(Duration.ofSeconds(5L), clock, ProviderCalled.Journal.none)
    val report =
      guarded.gazetteer(Staged.Contribution(Plugin.Info.Id("fixture"), Registry.Id("places"), source)).read(http)
    assertEquals(report.refused.size, 1)
    assertEquals(report.accepted.map(_.source), Vector(Some(GazetteerPlace.Source("Dataset credit"))))
    assertEquals(report.failure, None)
