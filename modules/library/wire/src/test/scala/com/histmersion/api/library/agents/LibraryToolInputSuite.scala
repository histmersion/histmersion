package com.histmersion
package api.library.agents

import api.library.search.Search

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite
import sttp.tapir.SchemaType

final class LibraryToolInputSuite extends FunSuite:
  test("an empty search omits absent fields while retaining read-tool unknown-field tolerance"):
    val empty = readFromString[LibraryToolInput.Search]("{}").ensuring(_.topics.isEmpty)
    val unknown = readFromString[LibraryToolInput.Search]("""{"unknown":true}""")
    assertEquals(writeToString(empty), "{}")
    assertEquals(writeToString(unknown), "{}")

  test("empty and populated search collections round-trip without being defaulted or discarded"):
    val value = readFromString[LibraryToolInput.Search](
      """{"topics":[],"tags":["tin_trade"],"authors":["Zzagent"],"status":["current"]}"""
    )
    assertEquals(value.topics, Some(Vector.empty))
    assertEquals(value.tags, Some(Vector(Search.Tag("tin_trade"))))
    assertEquals(value.authors, Some(Vector(Search.Author("Zzagent"))))
    assertEquals(value.status, Some(Vector(Search.Status("current"))))
    val restored = readFromString[LibraryToolInput.Search](writeToString(value))
    assertEquals(restored.topics, value.topics)
    assertEquals(restored.tags, value.tags)
    assertEquals(restored.authors, value.authors)
    assertEquals(restored.status, value.status)

  test("derived search collections are omittable arrays with retained descriptions"):
    val product = summon[KindlingsSchema[LibraryToolInput.Search]].schema.schemaType match
      case value: SchemaType.SProduct[?] => value
      case _                             => fail("search is not a derived product")
    Vector("topics", "tags", "authors", "status").foreach { name =>
      val field = product.fields.find(_.name.encodedName == name).getOrElse(fail(name))
      assert(field.schema.isOptional)
      assert(field.schema.description.nonEmpty)
      field.schema.schemaType match
        case _: SchemaType.SArray[?, ?] => ()
        case _                          => fail(name + " is not an array schema")
    }

  test("model tool schema names retain the captured names"):
    assertEquals(summon[KindlingsSchema[LibraryToolInput.Search]].schema.name.map(_.fullName), Some("AgentSearchInput"))
    assertEquals(summon[KindlingsSchema[LibraryToolInput.Facets]].schema.name.map(_.fullName), Some("AgentFacetsInput"))
    assertEquals(
      summon[KindlingsSchema[LibraryToolInput.GetSource]].schema.name.map(_.fullName),
      Some("AgentGetSourceInput")
    )
