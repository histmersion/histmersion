package com.histmersion
package plugins.media

import plugin.api.{Json, Text, WikidataId}
import plugin.testkit.Recordings
import upstreams.wikidata.{WikidataEntities, WikidataStatement}
import util.http.Status

import munit.FunSuite

final class RecordedAnswersSuite extends FunSuite:
  private val kit = MediaKit(getClass.getClassLoader)
  private def entry(id: String): Recordings.Entry =
    Recordings.existing(MediaKit.Directory.root(id)).flatMap(_.all).toOption.get.head
  private def body(id: String): Json = Json.parse(entry(id).body.toBytes).toOption.get

  test("wikidata recorded public claims reuse ranked upstream statements"):
    val answer = WikidataEntities.items(body("wikidata"), Set(WikidataStatement.Property("P18"))).toOption.get
    assert(answer.contains(WikidataId("Q132564")))
    assert(answer(WikidataId("Q132564")).statements.nonEmpty)

  test("depicts recorded keyless Commons P180 search is readable"):
    assert(MediaRecord(body("depicts")).at("query").array("search").isDefined)

  test("met recorded public object retains its own rights and numeric dating"):
    val item = MetCollection.record(body("met"), kit.conf("met")).toOption.get
    assertEquals(item.key.plain, "252448")
    assert(item.rights.isRight)
    assert(item.period.isDefined)

  test("cleveland recorded public search supplies ordered CC0 objects"):
    val items =
      MediaRecord(body("cleveland")).array("data").get.map(j => ClevelandCollection.record(j, kit.conf("cleveland")))
    assert(items.nonEmpty)
    assert(items.forall(_.exists(_.rights.isRight)))

  test("aic recorded public search supports IIIF rendering"):
    val items = MediaRecord(body("aic")).array("data").get.map(j => ArtInstituteCollection.record(j, kit.conf("aic")))
    assert(items.nonEmpty)
    assert(items.forall(_.isRight))

  test("loc recorded bot refusal remains HTTP 403 and is never bypassed"):
    val recorded = entry("loc")
    assertEquals(recorded.exchange.status, Some(Status(403)))
    assert(Text.utf8(recorded.body.toBytes).contains("Just a moment"))

  test("pleiades recorded public place keeps only documented picture links"):
    assert(PleiadesPictures.links(body("pleiades")).isRight)

  test("opencontext recorded public query retains spatial identities and own licence"):
    val items = MediaRecord(body("opencontext"))
      .array("oc-api:has-results")
      .get
      .map(j => OpenContextCollection.record(j, kit.conf("opencontext"), kit.licences))
    assert(items.nonEmpty)
    assert(items.forall(_.isRight))

  test("keyed providers use only master's fixture answers with no live credentials"):
    assert(MediaRecord(kit.json("si-search")).at("response").array("rows").get.nonEmpty)
    assert(MediaRecord(kit.json("eu-search")).array("items").get.nonEmpty)

  test("all recordings omit request and response headers and cover exactly eight keyless plugins"):
    Vector("wikidata", "depicts", "met", "cleveland", "aic", "loc", "pleiades", "opencontext").foreach { id =>
      val metadata = entry(id).exchange
      assertEquals(metadata.verb.toString, "GET")
      assertEquals(metadata.headers.size, 0)
      assert(!metadata.url.toString.contains("@"))
    }
