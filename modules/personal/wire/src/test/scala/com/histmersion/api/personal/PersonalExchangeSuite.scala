package com.histmersion.api.personal

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.api.kernel.operation.{Answer, Asked, Input}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import munit.FunSuite

final class PersonalExchangeSuite extends FunSuite:
  test("the note filters retain their order, names and wire spelling in both directions"):
    val operation = PersonalOperations.operation(PersonalOperations.Notes)
    val input =
      (Some(Target.Kind.Period), Some(Target.Key("bronze")), Some(Note.Words("collapse")), Some(Note.Limit(20)))
    val written = operation.exchange.input.write(input)
    assertEquals(
      written,
      Input.Written(
        Vector("api", "notes"),
        Vector("kind" -> "period", "id" -> "bronze", "q" -> "collapse", "limit" -> "20"),
        None
      )
    )
    assertEquals(Asked(Vector.empty, written.parameters, written.body).input(operation), Some(input))
    assertEquals(Asked(Vector.empty, Vector.empty, None).input(operation), Some((None, None, None, None)))
    assertEquals(Asked(Vector.empty, Vector("limit" -> "20", "limit" -> "30"), None).input(operation), None)
    assertEquals(Asked(Vector.empty, Vector("kind" -> "unknown"), None).input(operation), None)

  test("a note edit retains the UUID capture and its JSON body"):
    val operation = PersonalOperations.operation(PersonalOperations.EditNote)
    val id = readFromString[Note.Id]("\"0190a2b4-0000-7000-8000-000000000002\"")
    val input = (id, Note.Edit(Note.Text("later"), None))
    val written = operation.exchange.input.write(input)
    assertEquals(written.segments, Vector("api", "notes", "0190a2b4-0000-7000-8000-000000000002"))
    assertEquals(written.parameters, Vector.empty)
    assertEquals(written.body, Some("""{"text":"later","ifUpdatedAt":null}"""))
    assertEquals(Asked(Vector(written.segments.last), written.parameters, written.body).input(operation), Some(input))
    assertEquals(Asked(Vector("invalid"), Vector.empty, written.body).input(operation), None)
    assertEquals(Asked(Vector(written.segments.last), Vector.empty, Some("{}")).input(operation), None)

  test("a seen mark is posted to its board's path, with no time or one, as master's page sends it"):
    val operation = PersonalOperations.operation(PersonalOperations.MarkSeen)
    val at = readFromString[Seen.At]("\"2026-12-04T09:30:00Z\"")
    val written = operation.exchange.input.write((Seen.Board("tasks"), Seen.Mark(at = Some(at))))
    assertEquals(written.segments, Vector("api", "ui", "seen", "tasks"))
    assertEquals(written.body, Some("""{"at":"2026-12-04T09:30:00Z"}"""))
    assertEquals(
      Asked(Vector("tasks"), Vector.empty, Some("{}")).input(operation),
      Some((Seen.Board("tasks"), Seen.Mark(at = None)))
    )
    assertEquals(Asked(Vector("tasks"), Vector.empty, Some("""{"at":"yesterday"}""")).input(operation), None)

  test("a personal list decodes as its declared vector and rejects another JSON shape"):
    val operation = PersonalOperations.operation(PersonalOperations.Notes)
    assertEquals(Answer.of(operation, 200, "[]"), Answer.Answered(Vector.empty))
    assertEquals(Answer.of(operation, 200, "{}"), Answer.Garbled)
