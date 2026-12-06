package com.histmersion.kernel.boundary.json

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonKeyCodec, JsonReaderException}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.json.Specimens.{Catalogued, Copies, Shelfmark}
import java.time.LocalDate
import munit.FunSuite
import org.scalacheck.{Arbitrary, Gen, Prop, Test}
import scala.util.Try
import sttp.tapir.{Codec, CodecFormat, DecodeResult, Schema}

final class NewtypeJsonLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  private val anyText: Gen[String] = Arbitrary.arbitrary[String]
  private val anyLong: Gen[Long] = Gen.oneOf(Arbitrary.arbitrary[Long], Gen.choose(-3L, 3L))

  test("a Pure newtype's JSON is its base's, and every value reads back as written"):
    holds(Prop.forAll(anyText) { raw =>
      Shelfmark.parse(raw).toOption.forall { shelfmark =>
        val json = writeToString(shelfmark)
        json == writeToString(raw) && readFromString[Shelfmark](json) == shelfmark
      }
    })

  test("a day newtype is written as its ISO date and every day reads back as written"):
    holds(Prop.forAll(Gen.choose(-200000L, 200000L)) { epochDay =>
      Catalogued.parse(LocalDate.ofEpochDay(epochDay)).toOption.forall { day =>
        readFromString[Catalogued](writeToString[Catalogued](day)) == day
      }
    })
    assertEquals(
      Catalogued.parse(LocalDate.of(2026, 1, 2)).map(day => writeToString[Catalogued](day)),
      Right("\"2026-01-02\"")
    )

  test("a constrained newtype reads exactly the values its constraint admits, through parse"):
    holds(Prop.forAll(anyLong) { raw =>
      val json = writeToString(raw)
      Copies.parse(raw) match
        case Right(copies) => readFromString[Copies](json) == copies && writeToString(copies) == json
        case Left(_)       => Try(readFromString[Copies](json)).isFailure
    })

  test("a refused value names the newtype and the constraint's reason"):
    val error = intercept[JsonReaderException](readFromString[Copies]("0"))
    assert(error.getMessage.contains("Copies"), error.getMessage)

  test("a string newtype refuses a JSON null and a number"):
    assert(Try(readFromString[Shelfmark]("null")).isFailure)
    assert(Try(readFromString[Shelfmark]("12")).isFailure)

  test("a newtype as an object key reads back as written and is refused when its constraint is"):
    val keyed = Keyed(summon[JsonKeyCodec[Copies]])
    holds(Prop.forAll(anyLong) { raw =>
      val read = Try(readFromString(s"""{"$raw":1}""")(using keyed))
      Copies.parse(raw) match
        case Right(copies) =>
          read.toOption.contains(Some(copies)) && writeToString(Some(copies): Option[Copies])(using
            keyed
          ) == s"""{"$raw":1}"""
        case Left(_) => read.isFailure
    })

  test("a newtype's schema is its base type's"):
    assertEquals[Any, Any](summon[Schema[Shelfmark]].schemaType, Schema.schemaForString.schemaType)
    assertEquals[Any, Any](summon[Schema[Copies]].schemaType, Schema.schemaForLong.schemaType)

  test("a Pure newtype reads and writes a path or query parameter as its base does"):
    val codec = summon[Codec[String, Shelfmark, CodecFormat.TextPlain]]
    assertEquals(codec.decode("KBo 1.1"), DecodeResult.Value(Shelfmark("KBo 1.1")))
    assertEquals(codec.encode(Shelfmark("KBo 1.1")), "KBo 1.1")

  test("a constrained newtype has no parameter codec: the client carries Pure values only"):
    val errors = compileErrors("summon[Codec[String, Copies, CodecFormat.TextPlain]]")
    assert(errors.nonEmpty, errors)
