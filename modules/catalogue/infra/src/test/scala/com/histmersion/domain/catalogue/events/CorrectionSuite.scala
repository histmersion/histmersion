package com.histmersion
package domain.catalogue.events

import domain.catalogue.stored.CorrectionJson
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.database.Schema

import munit.FunSuite

final class CorrectionSuite extends FunSuite:
  private val codec = GeometryCodec()

  private val point = Event.Geometry.lifted("""{"type":"Point","coordinates":[25.4,36.4]}""")
  private val samePointSpelledApart = Event.Geometry.lifted("""{ "coordinates": [25.4, 36.4], "type": "Point" }""")
  private val otherPoint = Event.Geometry.lifted("""{"type":"Point","coordinates":[25.5,36.4]}""")

  private def label(text: String): Event.Correction.Value = Event.Correction.Value.Label(Event.Label.lifted(text))

  private def correction(
      value: Event.Correction.Value,
      upstreamValue: Event.Correction.Value,
      status: Event.Correction.Status,
      id: Long
  ): Event.Correction =
    Event.Correction(
      id = Event.Correction.Id.lifted(id),
      targetKind = Event.Correction.TargetKind.Event,
      targetId = Event.Correction.TargetId.lifted("gvp_13879"),
      value = value,
      upstream = Some(Event.Catalogue("gvp")),
      upstreamValue = upstreamValue,
      upstreamNow = None,
      status = status,
      label = None,
      createdAt = Event.Correction.CreatedAt.lifted("2026-12-01T10:00:00Z"),
      checkedAt = None
    )

  test("reconcile: upstream now agreeing with the person retires, unchanged keeps, changed elsewhere conflicts"):
    def outcome(now: String): Either[Problems, Event.Correction.Outcome] =
      Event.Correction.reconcile(
        value = label("Minoan eruption"),
        upstreamThen = label("Eruption of Santorini"),
        upstreamNow = label(now),
        codec = codec
      )
    assertEquals(outcome("Minoan eruption"), Right(Event.Correction.Outcome.Retire))
    assertEquals(outcome("Eruption of Santorini"), Right(Event.Correction.Outcome.Keep))
    assertEquals(outcome("Thera"), Right(Event.Correction.Outcome.Conflict))

  test("geometry is compared by its shape, not its spelling"):
    assertEquals(
      Event.Correction.reconcile(
        value = Event.Correction.Value.Geometry(Some(otherPoint)),
        upstreamThen = Event.Correction.Value.Geometry(Some(point)),
        upstreamNow = Event.Correction.Value.Geometry(Some(samePointSpelledApart)),
        codec = codec
      ),
      Right(Event.Correction.Outcome.Keep)
    )
    assertEquals(
      Event.Correction.reconcile(
        value = Event.Correction.Value.Geometry(Some(samePointSpelledApart)),
        upstreamThen = Event.Correction.Value.Geometry(None),
        upstreamNow = Event.Correction.Value.Geometry(Some(point)),
        codec = codec
      ),
      Right(Event.Correction.Outcome.Retire)
    )
    assert(
      Event.Correction
        .reconcile(
          value = Event.Correction.Value.Geometry(Some(Event.Geometry.lifted("not json"))),
          upstreamThen = Event.Correction.Value.Geometry(None),
          upstreamNow = Event.Correction.Value.Geometry(Some(point)),
          codec = codec
        )
        .isLeft
    )

  test("applied re-checks active and conflicting corrections, skips agreed ones, and keeps what is not retired"):
    val span = Event.TimeSpan(notBefore = Some(Year(-1620L)), notAfter = Some(Year(-1600L)))
    val corrections = Vector(
      correction(
        value = label("Minoan eruption"),
        upstreamValue = label("Eruption of Santorini"),
        status = Event.Correction.Status.Active,
        id = 1L
      ),
      correction(
        value = Event.Correction.Value.TimeSpan(span),
        upstreamValue = Event.Correction.Value.TimeSpan(Event.TimeSpan()),
        status = Event.Correction.Status.Conflict,
        id = 2L
      ),
      correction(
        value = Event.Correction.Value.Historicity(Event.Historicity("legendary")),
        upstreamValue = Event.Correction.Value.Historicity(Event.Historicity("attested")),
        status = Event.Correction.Status.Agreed,
        id = 3L
      )
    )
    val upstream = Vector(
      label("Eruption of Santorini"),
      Event.Correction.Value.TimeSpan(span),
      Event.Correction.Value.Historicity(Event.Historicity("attested"))
    )
    val checkedAt = Event.Correction.CheckedAt.lifted("2026-12-12T10:00:00Z")
    val applied = Event.Correction
      .applied(corrections = corrections, upstream = upstream, checkedAt = checkedAt, codec = codec)
      .getOrElse(fail("applied"))
    assertEquals(
      applied.reconciled.map(r => (r.correction.id, r.outcome, r.correction.status)),
      Vector(
        (Event.Correction.Id.lifted(1L), Event.Correction.Outcome.Keep, Event.Correction.Status.Active),
        (Event.Correction.Id.lifted(2L), Event.Correction.Outcome.Retire, Event.Correction.Status.Agreed)
      )
    )
    assertEquals(applied.reconciled.map(_.correction.upstreamNow), Vector(Some(upstream(0)), Some(upstream(1))))
    assertEquals(applied.reconciled.map(_.correction.checkedAt), Vector(Some(checkedAt), Some(checkedAt)))
    assertEquals(applied.kept, Vector(label("Minoan eruption")))
    assertEquals(
      applied.counts,
      Event.Correction.Counts(
        Event.Correction.Counts.Kept.counted(1),
        Event.Correction.Counts.Retired.counted(1),
        Event.Correction.Counts.Conflicts.counted(0)
      )
    )

  test("written drops a value equal to upstream, upserts a different one and ignores a field upstream does not state"):
    val stated = Vector(
      label("Eruption of Santorini"),
      Event.Correction.Value.Description(Some(Event.Description.lifted("line one\n\tline two"))),
      Event.Correction.Value.Geometry(Some(samePointSpelledApart))
    )
    val upstream = Vector(
      label("Eruption of Santorini"),
      Event.Correction.Value.Description(None)
    )
    assertEquals(
      Event.Correction.written(stated = stated, upstream = upstream, codec = codec),
      Right(
        Vector(
          Event.Correction.Write.Drop(Event.Correction.Field.Label),
          Event.Correction.Write.Upsert(value = stated(1), upstreamValue = upstream(1))
        )
      )
    )

  test("conflictOrder keeps the conflicts by target id, then field"):
    def conflicting(target: String, value: Event.Correction.Value, id: Long): Event.Correction =
      val base = correction(value = value, upstreamValue = value, status = Event.Correction.Status.Conflict, id = id)
      Event.Correction(
        id = base.id,
        targetKind = base.targetKind,
        targetId = Event.Correction.TargetId.lifted(target),
        value = base.value,
        upstream = base.upstream,
        upstreamValue = base.upstreamValue,
        upstreamNow = base.upstreamNow,
        status = base.status,
        label = base.label,
        createdAt = base.createdAt,
        checkedAt = base.checkedAt
      )
    val b = conflicting("b", label("x"), 1L)
    val aLabel = conflicting("a", label("y"), 2L)
    val aKind = conflicting("a", Event.Correction.Value.Kind(Event.Kind("war")), 3L)
    val active =
      correction(value = label("z"), upstreamValue = label("z"), status = Event.Correction.Status.Active, id = 4L)
    assertEquals(
      Event.Correction.conflictOrder(Vector(b, active, aLabel, aKind)).map(_.id),
      Vector(aKind.id, aLabel.id, b.id)
    )

  private def column: Schema.Column = Schema.Column("value")

  test("stored values decode master's shapes: strings, null, the time span object and GeoJSON objects"):
    assertEquals(
      CorrectionJson.decoded(Event.Correction.Field.Label, "\"Minoan eruption\"", column),
      Right(label("Minoan eruption"))
    )
    assertEquals(
      CorrectionJson.decoded(Event.Correction.Field.Description, "null", column),
      Right(Event.Correction.Value.Description(None))
    )
    assertEquals(
      CorrectionJson.decoded(Event.Correction.Field.TimeSpan, """{"notBefore":-1620,"notAfter":-1600}""", column),
      Right(
        Event.Correction.Value.TimeSpan(Event.TimeSpan(notBefore = Some(Year(-1620L)), notAfter = Some(Year(-1600L))))
      )
    )
    val decodedPoint = CorrectionJson
      .decoded(Event.Correction.Field.Geometry, """{"type":"Point","coordinates":[25.4,36.4]}""", column)
      .getOrElse(fail("geometry"))
    assertEquals(
      Event.Correction.Value
        .same(one = decodedPoint, other = Event.Correction.Value.Geometry(Some(point)), codec = codec),
      Right(true)
    )

  test("every value survives a write and a read, text with newlines and tabs included"):
    val values = Vector(
      label("Eruption \"of\" Santorini"),
      Event.Correction.Value.Kind(Event.Kind("eruption")),
      Event.Correction.Value.Historicity(Event.Historicity("legendary")),
      Event.Correction.Value.Description(Some(Event.Description.lifted("line one\n\tline two"))),
      Event.Correction.Value.Description(None),
      Event.Correction.Value.TimeSpan(Event.TimeSpan(beginBy = Some(Year(-1610L)), endFrom = Some(Year(-1609L)))),
      Event.Correction.Value.Geometry(None),
      Event.Correction.Value.Geometry(Some(point))
    )
    values.foreach { value =>
      val document = CorrectionJson.written(value).getOrElse(fail("written"))
      assertEquals(CorrectionJson.decoded(value.field, document, column), Right(value), document)
    }

  test("a stored value of the wrong shape is unreadable, never a default"):
    Vector(
      (Event.Correction.Field.Label, "42"),
      (Event.Correction.Field.Description, "[]"),
      (Event.Correction.Field.TimeSpan, "\"1600 BCE\""),
      (Event.Correction.Field.Geometry, "true"),
      (Event.Correction.Field.Kind, "{broken")
    ).foreach { (field, document) =>
      assert(CorrectionJson.decoded(field, document, column).isLeft, document)
    }
