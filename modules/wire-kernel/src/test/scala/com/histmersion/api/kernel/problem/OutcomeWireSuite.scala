package com.histmersion.api.kernel.problem

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite
import scala.util.Try
import sttp.tapir.Validator

final class OutcomeWireSuite extends FunSuite:
  test("every outcome is written as its case's name and reads back"):
    Outcome.values.foreach { outcome =>
      val json = writeToString(outcome)
      assertEquals(json, s"\"${outcome.productPrefix}\"")
      assertEquals(readFromString[Outcome](json), outcome)
    }

  test("a word that names no outcome is refused"):
    assert(Try(readFromString[Outcome]("\"Teapot\"")).isFailure)

  test("the schema enumerates exactly the strings the codec writes"):
    val enumerated = summon[KindlingsSchema[Outcome]].schema.validator match
      case Validator.Enumeration(values, encode, _) =>
        values.map(value => encode.flatMap(_(value)).fold(value.toString)(_.toString))
      case other => fail(s"not an enumeration: ${other.show.getOrElse("no validator")}")
    assertEquals(enumerated.toSet, Outcome.values.map(_.productPrefix).toSet)
