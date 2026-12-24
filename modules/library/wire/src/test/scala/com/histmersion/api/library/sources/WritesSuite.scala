package com.histmersion.api.library.sources

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.findings.Finding
import munit.FunSuite
import scala.util.Try

class WritesSuite extends FunSuite:
  private def patch(json: String): Either[String, Patch] =
    Try(readFromString[Patch](json)).toEither.left.map(_.getMessage)

  private def put(json: String): Either[String, Put] =
    Try(readFromString[Put](json)).toEither.left.map(_.getMessage)

  test("a patch refuses an unknown key, at the top and nested"):
    assert(patch("""{"nope":1}""").left.exists(_.contains("nope")), patch("""{"nope":1}"""))
    assert(patch("""{"metadata":{"stauts":"current"}}""").left.exists(_.contains("stauts")))
    assert(patch("""{"tags":{"items":["x"]}}""").left.exists(_.contains("items")))

  test("a put refuses an unknown key"):
    assert(put("""{"title":"T","citekey":"x"}""").left.exists(_.contains("citekey")))

  test("a finding input keeps strict decoding inside its owning companion"):
    val valid = Try(readFromString[Finding.Input]("""{"claim":"found"}"""))
    assertEquals(valid.map(_.claim).toOption, Some(Finding.Claim("found")))
    val unknown = Try(readFromString[Finding.Input]("""{"claim":"found","nope":1}"""))
    assert(unknown.failed.toOption.exists(_.getMessage.contains("nope")))
    assert(patch("""{"findings":{"add":[{"claim":"found","nope":1}]}}""").left.exists(_.contains("nope")))

  test("period and regions: null clears, absence keeps"):
    assertEquals(
      patch("""{"period":null,"regions":null}""").map(found => (found.period, found.regions)),
      Right((Some(None), Some(None)))
    )
    assertEquals(patch("""{}""").map(found => (found.period, found.regions)), Right((None, None)))
    assertEquals(
      patch("""{"period":{"start":-1450,"end":-1200},"regions":["Zqland"]}""").map(found =>
        (found.period, found.regions)
      ),
      Right((Some(Some(Patch.Span(Year(-1450), Year(-1200)))), Some(Some(Vector(Source.Region("Zqland"))))))
    )

  test("metadata: null is not absent"):
    assertEquals(patch("""{"metadata":{"year":null}}""").map(_.metadata.flatMap(_.year)), Right(Some(None)))
    assertEquals(patch("""{"metadata":{}}""").map(_.metadata.flatMap(_.year)), Right(None))
    assertEquals(
      patch("""{"metadata":{"year":-1200}}""").map(_.metadata.flatMap(_.year)),
      Right(Some(Some(Year(-1200))))
    )
    assertEquals(patch("""{"metadata":{"authors":null}}""").map(_.metadata.flatMap(_.authors)), Right(Some(None)))
