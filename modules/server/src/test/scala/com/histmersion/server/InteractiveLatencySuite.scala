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
class InteractiveLatencySuite extends munit.FunSuite:
  private val testDb = TestDb.url
  override def munitIgnore: Boolean = testDb.isEmpty
  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private val Slack = 10
  private val Runs = 9

  private val client = java.net.http.HttpClient.newHttpClient()
  private def get(url: String): (Int, String) =
    val r = client.send(
      java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).build(),
      java.net.http.HttpResponse.BodyHandlers.ofString()
    )
    (r.statusCode, r.body)
  private def post(url: String, body: String): (Int, String) =
    val r = client.send(
      java.net.http.HttpRequest
        .newBuilder(java.net.URI.create(url))
        .header("Content-Type", "application/json")
        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
        .build(),
      java.net.http.HttpResponse.BodyHandlers.ofString()
    )
    (r.statusCode, r.body)

  private def p50(url: String): Double =
    val ms = (1 to Runs).map { _ =>
      val t0 = System.nanoTime()
      val (s, b) = get(url)
      assertEquals(s, 200, s"$url: $b")
      (System.nanoTime() - t0) / 1e6
    }.sorted
    ms(ms.size / 2)

  private def within(budgetMs: Int, url: String): Unit =
    val m = p50(url)
    assert(m <= budgetMs * Slack, f"$url: p50 $m%.1f ms over $budgetMs ms × $Slack")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val doc = Lpf.render(
    List(
      Place.Input(
        Place(
          Place.Id("zzl_world"),
          Place.Label("Zzl World"),
          Place.KindValue(domain.catalogue.Place.Kind.Region)
        ),
        List(Place.Name(Place.Name.Value("Zzl World")))
      ),
      Place.Input(
        Place(
          Place.Id("zzl_land"),
          Place.Label("Zzl Land"),
          Place.KindValue(domain.catalogue.Place.Kind.Region),
          Some(
            Place.Geometry(
              """{"type":"Polygon","coordinates":[[[60.0,-50.0],[70.0,-50.0],[70.0,-40.0],[60.0,-40.0],[60.0,-50.0]]]}"""
            )
          )
        ),
        List(Place.Name(Place.Name.Value("Zzl Land")), Place.Name(Place.Name.Value("Zzlandia"), Place.Name.Lang("xx"))),
        List(Place.Relation(Place.Relation.ChildId("zzl_land"), Place.Relation.ParentId("zzl_world")))
      )
    )
  )

  test("hover cards, suggestions and a filter change stay within their budgets (loosely)"):
    val base = AppConfig.load()
    val cfg = base.modify(_.db).setTo(base.db.modify(_.url).setTo(TestDb.dbUrl.get))
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}/api"
      try
        assertEquals(post(s"$url/places/import", doc.value)._1, 200)
        val span = "from=-3000&to=-1000"
        within(50, s"$url/places/zzl_land?asOf=-1500&counts=true")
        within(50, s"$url/places/zzl_world?asOf=-1500&counts=true")
        within(50, s"$url/ui/counters")
        List("Z", "Zz", "Zzl", "Zzla", "Zzl Land").foreach(q =>
          within(50, s"$url/places?q=${java.net.URLEncoder.encode(q, "UTF-8")}&asOf=-2000&limit=12")
        )
        within(50, s"$url/facets?field=tags&prefix=b&$span")
        val f = s"place=zzl_land&place=zzl_world&$span"
        within(150, s"$url/findings?$f")
        within(150, s"$url/sources?$f&limit=20")
        within(150, s"$url/articles?$f&limit=200")
        within(150, s"$url/events?$f&limit=200")
        within(150, s"$url/aggregate?by=time&unit=sources&$f&size=2")
        within(150, s"$url/places/geo?kind=polity&asOf=-1200&limit=400")
        within(50, s"$url/places/geo?kind=polity&from=-2000&to=-1000&pick=earliest&limit=2000")
        within(50, s"$url/places/geo?kind=polity&from=-3000&to=2000&pick=latest&limit=2000")
      finally b.stop()
    }
