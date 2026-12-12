package com.histmersion
package api.library.acquisition

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

import scala.util.Try

final class IngestedSuite extends FunSuite:
  test("identifier ingest defaults to reusing an original on the legal chain and keeps every explicit option"):
    val minimal = readFromString[Requested.Ingest]("""{"id":"arxiv:2101.00001"}""")
    assertEquals(minimal, Requested.Ingest(Discovered.Text("arxiv:2101.00001"), None, None, None, None))
    val full = readFromString[Requested.Ingest](
      """{"id":"10.5555/zq.open","citekey":"zqa_fixture","arxiv":"2101.00001","refetch":true,"legalOnly":false}"""
    )
    assertEquals(full.citekey, Some(Discovered.Citekey("zqa_fixture")))
    assertEquals(full.arxiv, Some(Discovered.Text("2101.00001")))
    assertEquals(full.refetch, Some(Ingested.Refetch(literal = true)))
    assertEquals(full.legalOnly, Some(Ingested.LegalOnly(literal = false)))
    assertEquals(readFromString[Requested.Ingest](writeToString(full)), full)

  test("unknown keys, missing identifiers and malformed switches are refused at the wire boundary"):
    Vector(
      """{"id":"10.5555/zq.open","legal-only":false}""",
      """{"id":"10.5555/zq.open","legalOnly":"false"}""",
      """{"id":"10.5555/zq.open","refetch":"true"}""",
      """{}"""
    ).foreach(text => assert(Try(readFromString[Requested.Ingest](text)).isFailure, text))
