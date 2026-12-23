package com.histmersion
package api.library.agents

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite
import sttp.tapir.SchemaType

import scala.util.Try

final class EnrichmentAnswerSuite extends FunSuite:
  test("omitted and null classification collections retain absence without constructor defaults"):
    Vector(
      """{"summary":"tin","status":"current","statusEvidence":"the source"}""",
      """{"summary":"tin","status":"current","statusEvidence":"the source","topics":null,"regions":null,"tags":null}"""
    ).foreach { json =>
      val value = readFromString[EnrichmentAnswer.Classification](json)
      assertEquals((value.topics, value.regions, value.tags), (None, None, None))
      assert(!writeToString(value).contains("\"topics\""))
    }

  test("explicit empty and populated classification collections retain their presence"):
    val value = readFromString[EnrichmentAnswer.Classification](
      """{"summary":"tin","status":"current","statusEvidence":"the source","topics":[],"regions":["Anatolia"],"tags":["tin_trade"]}"""
    )
    assertEquals(value.topics, Some(Vector.empty))
    assertEquals(value.regions, Some(Vector(EnrichmentAnswer.Text("Anatolia"))))
    assertEquals(value.tags, Some(Vector(EnrichmentAnswer.Text("tin_trade"))))
    assert(writeToString(value).contains("\"topics\":[]"))

  test("finding collections and tags may be omitted while unknown fields remain refused"):
    assertEquals(readFromString[EnrichmentAnswer.Findings]("{}").findings, None)
    assertEquals(readFromString[EnrichmentAnswer.Findings]("""{"findings":[]}""").findings, Some(Vector.empty))
    val finding = readFromString[EnrichmentAnswer.Finding]("""{"claim":"tin","quote":"tin","confidence":"high"}""")
    assertEquals(finding.tags, None)
    assert(Try(readFromString[EnrichmentAnswer.Findings]("""{"unknown":[]}""")).isFailure)

  test("derived collection schemas are omittable arrays and preserve the original tag description"):
    val schema = summon[KindlingsSchema[EnrichmentAnswer.Classification]].schema
    val product = schema.schemaType match
      case value: SchemaType.SProduct[?] => value
      case _                             => fail("classification is not a derived product")
    Vector("topics", "regions", "tags").foreach { name =>
      val field = product.fields.find(_.name.encodedName == name).getOrElse(fail(name))
      assert(field.schema.isOptional)
      field.schema.schemaType match
        case _: SchemaType.SArray[?, ?] => ()
        case _                          => fail(name + " is not an array schema")
    }
    assertEquals(
      product.fields.find(_.name.encodedName == "tags").flatMap(_.schema.description),
      Some("lowercase_snake_case; prefer tags the facets tool lists")
    )
