package com.histmersion.domain.personal

import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.util.identity.Reference
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class TargetSuite extends FunSuite:
  private val hattusa = LatLon(Latitude(40.02), Longitude(34.62))

  private def bare(shape: Target.Shape): Target.Parts =
    Target.Parts(
      shape = shape,
      key = None,
      latitude = None,
      longitude = None,
      zoom = None,
      start = None,
      end = None,
      state = None
    )

  private def placed(shape: Target.Shape): Target.Parts =
    bare(shape).modify(_.latitude).setTo(Some(Latitude(40.02))).modify(_.longitude).setTo(Some(Longitude(34.62)))

  test("an item needs its key"):
    val source = bare(Target.Shape.Item(Reference.Kind.Source))
    assertEquals(Target.of(source), Left(NonEmptyVector.one(Target.Problem.MissingKey)))
    assertEquals(
      Target.of(source.modify(_.key).setTo(Some(Target.Key("bittel1970")))),
      Right(Target.Item(Reference.Kind.Source, Target.Key("bittel1970"), None))
    )

  test("a point needs both coordinates, and keeps its period"):
    assertEquals(
      Target.of(bare(Target.Shape.Point).modify(_.latitude).setTo(Some(Latitude(40.02)))),
      Left(NonEmptyVector.one(Target.Problem.MissingPoint))
    )
    val whole =
      placed(Target.Shape.Point).modify(_.start).setTo(Some(Year(-1650L))).modify(_.end).setTo(Some(Year(-1180L)))
    assertEquals(
      Target.of(whole),
      Period.from(start = Year(-1650L), end = Year(-1180L)).map(period => Target.Point(hattusa, None, Some(period)))
    )

  test("a period needs both years, in order"):
    val span = bare(Target.Shape.Span)
    assertEquals(Target.of(span), Left(NonEmptyVector.one(Target.Problem.MissingPeriod)))
    val begun = span.modify(_.start).setTo(Some(Year(-1180L)))
    assertEquals(Target.of(begun), Left(NonEmptyVector.one(Target.Problem.MissingPeriod)))
    assertEquals(
      Target.of(begun.modify(_.end).setTo(Some(Year(-1650L)))),
      Left(NonEmptyVector.one(Period.Problem.EndsBeforeStart(start = Year(-1180L), end = Year(-1650L))))
    )

  test("a view needs a map state or a place"):
    assertEquals(Target.of(bare(Target.Shape.View)), Left(NonEmptyVector.one(Target.Problem.EmptyView)))
    assertEquals(
      Target.of(bare(Target.Shape.View).modify(_.state).setTo(Some(Target.State("layers=sites")))),
      Right(Target.View(Some(Target.State("layers=sites")), None, None, None))
    )
    assertEquals(Target.of(placed(Target.Shape.View)), Right(Target.View(None, Some(hattusa), None, None)))
