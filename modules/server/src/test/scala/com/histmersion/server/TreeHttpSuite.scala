package com.histmersion
package server

import hearth.kindlings.optics.syntax.*

import ox.supervised
import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.api.catalogue.{Lpf, Place}
import com.histmersion.db.TestDb
import com.histmersion.config.ServerConfig
import com.histmersion.util.database.TestPermits.given
import com.histmersion.util.database.TestCreators.given
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class TreeHttpSuite extends munit.FunSuite:
  private val testDb = TestDb.url
  override def munitIgnore: Boolean = testDb.isEmpty

  private val client = java.net.http.HttpClient.newHttpClient()

  private def send(req: java.net.http.HttpRequest) =
    val r = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofString())
    (r.statusCode, r.body)

  private def get(url: String) =
    send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).build())

  private def post(url: String, body: String) =
    send(
      java.net.http.HttpRequest
        .newBuilder(java.net.URI.create(url))
        .header("Content-Type", "application/json")
        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
        .build()
    )

  private def put(url: String, body: String) =
    send(
      java.net.http.HttpRequest
        .newBuilder(java.net.URI.create(url))
        .header("Content-Type", "application/json")
        .PUT(java.net.http.HttpRequest.BodyPublishers.ofString(body))
        .build()
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val places = Lpf.render(
    List(
      Place.Input(
        Place(
          Place.Id("zzg_world"),
          Place.Label("Zzg World"),
          Place.KindValue(domain.catalogue.Place.Kind.Region)
        ),
        List(Place.Name(Place.Name.Value("Zzg World")))
      ),
      Place.Input(
        Place(
          Place.Id("zzg_land"),
          Place.Label("Zzg Land"),
          Place.KindValue(domain.catalogue.Place.Kind.Region)
        ),
        List(Place.Name(Place.Name.Value("Zzg Land"))),
        List(Place.Relation(Place.Relation.ChildId("zzg_land"), Place.Relation.ParentId("zzg_world")))
      )
    )
  )

  private val source =
    """{"title":"Tree HTTP fixture","authors":["T"],"year":2021,"status":"current",
      | "tags":["zzg-tree"],"periodStart":-1400,"periodEnd":-1350,
      | "findings":[
      |   {"claim":"Located claim","region":"Zzg Land","periodStart":-1400,"periodEnd":-1350},
      |   {"claim":"Unlocated claim","periodStart":-1400,"periodEnd":-1350}]}""".stripMargin

  test("by=time,region returns the nested tree; by=time keeps the flat strip"):
    val base = AppConfig.load()
    val cfg = base.modify(_.db).setTo(base.db.modify(_.url).setTo(TestDb.dbUrl.get))
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}"
      val filter = "tag=zzg-tree&from=-1600&to=-1200"

      assertEquals(post(s"$url/api/places/import", places.value)._1, 200)
      val (ps, pb) = put(s"$url/api/sources/zzg_tree_src", source)
      assertEquals(ps, 200, pb)

      val (ts, tb) = get(s"$url/api/aggregate?by=time&$filter")
      assertEquals(ts, 200, tb)
      assert(tb.contains("\"buckets\":["), tb)
      assert(tb.contains("\"by\":\"time\""), tb)
      assert(tb.contains("\"bucket\":10"), tb)
      assert(tb.contains("\"tree\":[]"), s"by=time alone stays the flat strip: $tb")
      val (ns, nb) = get(s"$url/api/aggregate?by=time&depth=0&$filter")
      assertEquals(ns, 200, nb)
      assert(nb.contains("\"kind\":\"time\""), s"by=time&depth=0 is the nested answer: $nb")

      val (gs, gb) = get(s"$url/api/aggregate?by=time,region&depth=2&samples=2&$filter")
      assertEquals(gs, 200, gb)
      assert(gb.contains("\"by\":\"time,region\""), gb)
      assert(gb.contains("\"depth\":2"), gb)
      assert(gb.contains("\"tree\":["), gb)
      assert(gb.contains("\"kind\":\"time\""), gb)
      assert(gb.contains("\"kind\":\"region\""), gb)
      assert(gb.contains("\"placeId\":\"zzg_land\""), s"the located finding places its source: $gb")
      assert(gb.contains("\"citekey\":\"zzg_tree_src\""), s"leaves carry sample sources: $gb")

      val (fus, fub) = get(s"$url/api/aggregate?by=region&unit=findings&depth=2&$filter")
      assertEquals(fus, 200, fub)
      assert(fub.contains("\"unlocated\""), s"the source's unlocated finding needs a home: $fub")
      assert(fub.contains("\"placeId\":\"zzg_land\""), s"…and the located one still has its own: $fub")
      assert(!gb.contains("\"asOf\":-"), s"each bucket reads the gazetteer at its OWN midpoint: $gb")

      val (rs, rb) = get(s"$url/api/aggregate?by=region&depth=3&asOf=-1400&$filter")
      assertEquals(rs, 200, rb)
      assert(rb.contains("\"by\":\"region\""), rb)
      assert(rb.contains("\"asOf\":-1400"), rb)
      assert(rb.contains("\"buckets\":[]"), s"no flat strip for a region-first axis: $rb")

      val (qs, qb) = get(s"$url/api/aggregate?by=region,time&$filter")
      assertEquals(qs, 200, qb)
      assert(qb.contains("\"by\":\"region,time\""), qb)

      val (fs, fb) = get(s"$url/api/aggregate?by=region&unit=findings&$filter")
      assertEquals(fs, 200, fb)
      assert(fb.contains("\"unit\":\"findings\""), fb)

      val (es, eb) = get(s"$url/api/aggregate?by=author&$filter")
      assertEquals(es, 400, eb)
      assert(eb.contains("time,region"), eb)
      val (us, _) = get(s"$url/api/aggregate?by=region&unit=nonsense&$filter")
      assertEquals(us, 400)

      b.stop()
    }
