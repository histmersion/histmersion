package com.histmersion
package web.kernel.map

import web.kernel.map.JsValueLawSuite.Bare

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.compiletime.asMatchable
import scala.scalajs.js.{native, Any as JsAny, Array as JsArray, Dictionary as JsDictionary, JSON, Object as JsObject}
import scala.scalajs.js.annotation.JSGlobal

final class JsValueLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val name: Gen[String] = Gen.oneOf("id", "label", "kind", "a b", "名", "", "periodStart", "x")

  private def value(depth: Int): Gen[JsValue] =
    val leaf = Gen.oneOf(
      Gen.alphaNumStr.map(JsValue.Text(_)),
      Gen.choose(-1e6, 1e6).map(JsValue.Number(_)),
      Gen.oneOf(true, false).map(JsValue.Flag(_))
    )
    if depth <= 0 then leaf
    else
      Gen.frequency(
        3 -> leaf,
        1 -> Gen.listOfN(3, value(depth - 1)).map(items => JsValue.Listed(items.toVector)),
        1 -> Gen.listOfN(3, Gen.zip(name, value(depth - 1))).map(fields => JsValue.Record(fields.toMap))
      )

  test("a value without absences reads back from the JavaScript it writes"):
    holds(Prop.forAll(value(3))(written => JsValue.of(written.toJs) == written))

  test("a value reads back from its JSON text"):
    holds(Prop.forAll(value(3))(written => JsValue.parsed(JSON.stringify(written.toJs)) == written))

  test("null and undefined read as absent, wherever they stand"):
    assertEquals(JsValue.parsed("null"), JsValue.Absent)
    assertEquals(JsValue.of(JSON.parse("null")), JsValue.Absent)
    assertEquals(
      JsValue.parsed("""{"label":"Rome","basis":null,"period":{"start":null,"end":-27}}"""),
      JsValue.record("label" -> JsValue.Text("Rome"), "period" -> JsValue.record("end" -> JsValue.Number(-27)))
    )
    assertEquals(
      JsValue.parsed("""[1,null,"a"]"""),
      JsValue.listed(JsValue.Number(1), JsValue.Absent, JsValue.Text("a"))
    )

  test("a field of an absent, null or non-record value is absent"):
    assertEquals(JsValue.parsed("null").field("properties"), JsValue.Absent)
    assertEquals(JsValue.parsed("3").field("properties"), JsValue.Absent)
    assertEquals(JsValue.parsed("""{"properties":null}""").field("properties"), JsValue.Absent)

  test("a member read shallowly copes with null objects and null members"):
    assertEquals(JsValue.member(JSON.parse("null"), "properties"), JsValue.Absent)
    assertEquals(JsValue.member(JSON.parse("""{"properties":null}"""), "properties"), JsValue.Absent)
    assertEquals(
      JsValue.members(JSON.parse("""[{"properties":{"id":"p1"}},null,{"geometry":{}}]"""), "properties"),
      Vector(JsValue.record("id" -> JsValue.Text("p1")), JsValue.Absent, JsValue.Absent)
    )

  test("malformed JSON reads as absent"):
    assertEquals(JsValue.parsed("{"), JsValue.Absent)
    assertEquals(JsValue.parsed(""), JsValue.Absent)

  test("updating a record field and removing it by absence"):
    val start = JsValue.record("a" -> JsValue.Number(1))
    assertEquals(start.updated("b", JsValue.Flag(flag = true)).field("b"), JsValue.Flag(flag = true))
    assertEquals(start.updated("a", JsValue.Absent), JsValue.Record(Map.empty))
    assertEquals(JsValue.Text("x").updated("a", JsValue.Number(1)), JsValue.Text("x"))

  test("a number reads as text without a trailing fraction, and numeric text as a number"):
    assertEquals(JsValue.Number(12).asText, Some("12"))
    assertEquals(JsValue.Text(" -27 ").asNumber, Some(-27.0))
    assertEquals(JsValue.of(new JsObject()), JsValue.Record(Map.empty))

  test("a record without a prototype, as MapLibre gives a tile feature's properties, reads like any other"):
    holds(Prop.forAll(Gen.listOfN(4, Gen.zip(name, value(2)))) { fields =>
      val written = JsValue.Record(fields.toMap)
      val bare = Bare.assign(target = Bare.create(JSON.parse("null")), source = written.toJs)
      val feature =
        Bare.assign(target = Bare.create(JSON.parse("null")), source = JsDictionary[JsAny]("properties" -> bare))
      JsValue.of(bare) == written && JsValue.member(feature, "properties") == written &&
      JsValue.features(JsArray(feature)) == Vector(JsValue.record("properties" -> written))
    })

  test("rendered features read inherited geometry and ignore cyclic renderer internals"):
    val properties = JsValue.record("id" -> JsValue.Text("site"))
    val geometry = JsValue.record(
      "type" -> JsValue.Text("Point"),
      "coordinates" -> JsValue.listed(JsValue.Number(20), JsValue.Number(40))
    )
    val raw: Any = JsValue.record("properties" -> properties, "geometry" -> geometry).toJs
    val prototype = raw.asMatchable match
      case record: JsObject => record
      case _                => fail("not a JavaScript object")
    val feature = JsObject.create(prototype)
    val cyclic = JsDictionary[JsAny]("properties" -> properties.toJs, "geometry" -> geometry.toJs)
    cyclic("renderer") = cyclic
    assertEquals(JsValue.member(feature, "properties"), properties)
    assertEquals(
      JsValue.features(JsArray(feature, cyclic)),
      Vector.fill(2)(JsValue.record("properties" -> properties, "geometry" -> geometry))
    )

object JsValueLawSuite:
  @native
  @JSGlobal("Object")
  private[map] object Bare extends JsObject:
    def create(prototype: Any): JsAny = native
    def assign(target: Any, source: Any): JsAny = native
