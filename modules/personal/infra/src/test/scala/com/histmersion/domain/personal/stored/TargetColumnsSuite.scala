package com.histmersion.domain.personal.stored

import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.personal.Target
import com.histmersion.util.identity.Reference
import munit.FunSuite

final class TargetColumnsSuite extends FunSuite:
  private def columns(
      kind: String,
      key: Option[Target.Key],
      latitude: Option[Latitude],
      longitude: Option[Longitude],
      bounds: (Option[Year], Option[Year])
  ): TargetColumns =
    TargetColumns(
      kind = kind,
      key = key,
      uid = None,
      latitude = latitude,
      longitude = longitude,
      zoom = None,
      start = bounds._1,
      end = bounds._2,
      state = None
    )

  private def unbounded: (Option[Year], Option[Year]) = (None, None)

  private def bronzeAgeBounds: (Option[Year], Option[Year]) = (Some(Year(-3300L)), Some(Year(-1200L)))

  private def bronzeAge: Period = Period.from(start = Year(-3300L), end = Year(-1200L)).getOrElse(fail("a period"))

  private def troy: LatLon = LatLon(Latitude(39.96), Longitude(26.24))

  test("every stored kind reads into its target shape"):
    val item = columns("source", Some(Target.Key("hittite2003")), None, None, unbounded)
    assertEquals(item.target, Right(Target.Item(Reference.Kind.Source, Target.Key("hittite2003"), None)))
    val goal = columns("goal", Some(Target.Key("g1")), None, None, unbounded)
    assertEquals(goal.target, Right(Target.Item(Reference.Kind.Goal, Target.Key("g1"), None)))
    val point = columns("point", None, Some(Latitude(39.96)), Some(Longitude(26.24)), unbounded)
    assertEquals(point.target, Right(Target.Point(troy, None, None)))
    val view = columns("view", None, None, None, bronzeAgeBounds)
    assertEquals(view.target, Right(Target.View(state = None, at = None, zoom = None, period = Some(bronzeAge))))
    val span = columns("period", None, None, None, bronzeAgeBounds)
    assertEquals(span.target, Right(Target.Span(bronzeAge)))

  test("a target written to its columns reads back as itself"):
    val targets = Reference.Kind.values.toVector.map(kind => Target.Item(kind, Target.Key("k"), None)) ++ Vector(
      Target.Point(troy, Some(Target.Zoom(24.0)), Some(bronzeAge)),
      Target.View(state = Some(Target.State("s")), at = Some(troy), zoom = Some(Target.Zoom(0.0)), period = None),
      Target.View(state = None, at = None, zoom = None, period = None),
      Target.Span(bronzeAge)
    )
    assertEquals(targets.map(target => TargetColumns.of(target).target), targets.map(Right(_)))

  test("every stored kind has its wire spelling, each once"):
    assertEquals(
      StoredTarget.values.map(_.wire).toList,
      List("source", "article", "event", "place", "picture", "goal", "view", "point", "period")
    )
    assertEquals(
      StoredTarget.values.toList.map(stored => StoredTarget.of(stored.wire)),
      StoredTarget.values.toList.map(Some(_))
    )

  test("a row that does not hold its kind's shape is malformed, with the reason"):
    assertEquals(columns("map", None, None, None, unbounded).target, Left(Malformed.UnknownKind))
    assertEquals(columns("article", None, None, None, unbounded).target, Left(Malformed.MissingKey))
    assertEquals(columns("point", None, None, None, unbounded).target, Left(Malformed.MissingPoint))
    assertEquals(columns("period", None, None, None, unbounded).target, Left(Malformed.MissingPeriod))
    assertEquals(columns("view", None, Some(Latitude(1.0)), None, unbounded).target, Left(Malformed.HalfPoint))
    assertEquals(columns("view", None, None, None, (Some(Year(5L)), None)).target, Left(Malformed.HalfPeriod))
    assertEquals(
      columns("period", None, None, None, (Some(Year(5L)), Some(Year(-5L)))).target,
      Left(Malformed.EndsBeforeStart)
    )

  test("a read mark's target is an item"):
    val item: Either[Malformed, Target.Item] = columns("article", Some(Target.Key("troy")), None, None, unbounded).item
    assertEquals(item.map(_.key), Right(Target.Key("troy")))
    assertEquals(item.map(_.kind), Right(Reference.Kind.Article))
    assertEquals(columns("period", None, None, None, bronzeAgeBounds).item.map(_.key), Left(Malformed.NotAnItem))

  test("the count tallies read, removed and malformed rows per reason"):
    val judged = Iterator(
      PersonalTables.Judged(None, removed = false),
      PersonalTables.Judged(None, removed = true),
      PersonalTables.Judged(Some(Malformed.HalfPeriod), removed = false),
      PersonalTables.Judged(Some(Malformed.HalfPeriod), removed = true),
      PersonalTables.Judged(Some(Malformed.UnknownKind), removed = false)
    )
    assertEquals(
      PersonalTables.counted(judged, (row: PersonalTables.Judged) => row),
      PersonalTables.Count(
        read = 2L,
        removed = 2L,
        malformed = Map(Malformed.HalfPeriod -> 2L, Malformed.UnknownKind -> 1L)
      )
    )
