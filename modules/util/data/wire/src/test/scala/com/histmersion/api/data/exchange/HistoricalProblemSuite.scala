package com.histmersion
package api.data.exchange

import api.kernel.problem.Problem
import kernel.Newtype

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class HistoricalProblemSuite extends FunSuite:
  private def read(group: String, kind: String, json: String): Option[HistoricalProblem.Data] =
    HistoricalProblem.Payload.read(
      Problem.Group.lift.carried(Input.text(group)),
      Problem.Case.lift.carried(Input.text(kind)),
      HistoricalProblem.Payload.lift.carried(Input.text(json))
    )

  test("historical sentences retain structured text and strict object decoding"):
    val json = """{"text":"ę😀\n\n"}"""
    Vector("Unclassified" -> "Unclassified", "Stored" -> "Unrecognised").foreach { (group, kind) =>
      assertEquals(
        read(group = group, kind = kind, json = json),
        Some(HistoricalProblem.Data.Message(HistoricalProblem.Text(Merge.Text("ę😀\n\n"))))
      )
      assertEquals(read(group = group, kind = kind, json = """{"text":"kept","unexpected":true}"""), None)
    }

  test("held choices retain their nested conditional payload instead of describing JSON implementation classes"):
    val data = read(
      group = "Conflict",
      kind = "Held",
      json = """{"subject":"O-one","hold":{"Conditional":{"on":"S-parent","when":"both","now":"map:left"}}}"""
    )
      .getOrElse(fail("held payload"))
    assertEquals(
      data,
      HistoricalProblem.Data.Held(
        HistoricalProblem.Held(
          Merge.Text("O-one"),
          HistoricalProblem.Hold
            .Conditional(on = Merge.Text("S-parent"), when = Merge.Text("both"), now = Some(Merge.Text("map:left")))
        )
      )
    )
    assertEquals(readFromString[HistoricalProblem.Data](writeToString(data)), data)
    val schema = summon[KindlingsSchema[HistoricalProblem.Data]].schema
    assert(!schema.toString.contains("JsonNumber"))

  test("unknown-choice diagnostics retain declaration order and field context"):
    val data = read(
      group = "Invalid",
      kind = "Unknown",
      json = """{"typeName":"choice","raw":"bad","known":["keep-right","keep-left"],"at":["S-one"]}"""
    )
    assertEquals(
      data,
      Some(
        HistoricalProblem.Data.Unknown(
          HistoricalProblem.Unknown(
            typeName = Merge.Text("choice"),
            raw = Merge.Text("bad"),
            known = Vector(Merge.Text("keep-right"), Merge.Text("keep-left")),
            at = Vector(Merge.Text("S-one"))
          )
        )
      )
    )

  test("unknown or damaged historical payloads cannot become an empty diagnostic"):
    assertEquals(read(group = "Plugin", kind = "Arbitrary", json = """{"anything":[true,null,3]}"""), None)
    assertEquals(read(group = "Conflict", kind = "Held", json = """{"subject":"one","hold":{"Unknown":{}}}"""), None)
    assertEquals(read(group = "Invalid", kind = "Unknown", json = "{}"), None)

  private object Input extends Newtype[String, Pure]:
    def text(value: String): T = carry(value)
