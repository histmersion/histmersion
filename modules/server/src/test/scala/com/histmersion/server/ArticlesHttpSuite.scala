package com.histmersion
package server

import hearth.kindlings.optics.syntax.*

import ox.supervised
import com.histmersion.config.AppConfig
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import com.histmersion.db.TestDb
import com.histmersion.config.ServerConfig
import com.histmersion.util.database.TestPermits.given
import com.histmersion.util.database.TestCreators.given

class ArticlesHttpSuite extends munit.FunSuite:
  private val testDb = TestDb.url
  override def munitIgnore: Boolean = testDb.isEmpty

  private val http = HttpClient.newHttpClient()
  private def send(req: HttpRequest): (Int, String) =
    val r = http.send(req, HttpResponse.BodyHandlers.ofString())
    (r.statusCode, r.body)

  private def json(url: String) = HttpRequest.newBuilder(URI.create(url)).header("content-type", "application/json")
  private def get(url: String) = send(HttpRequest.newBuilder(URI.create(url)).build())
  private def put(url: String, body: String) = send(json(url).PUT(HttpRequest.BodyPublishers.ofString(body)).build())
  private def post(url: String, body: String) = send(json(url).POST(HttpRequest.BodyPublishers.ofString(body)).build())
  private def patch(url: String, body: String) =
    send(json(url).method("PATCH", HttpRequest.BodyPublishers.ofString(body)).build())
  private def delete(url: String) = send(HttpRequest.newBuilder(URI.create(url)).DELETE().build())

  private val slug = "zz_http_article"
  private val ck = "zz_http_cited"

  test("put → get → patch → page → export → delete over HTTP"):
    val base = AppConfig.load()
    val cfg = base.modify(_.db).setTo(base.db.modify(_.url).setTo(TestDb.dbUrl.get))
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}"

      List(slug, "zz_http_other", "bronze_age_collapse").foreach(s => delete(s"$url/api/articles/$s"))

      val (ss, sb) = put(s"$url/api/sources/$ck", """{"title":"The Cited Paper","year":2014,"status":"foundational"}""")
      assertEquals(ss, 200, sb)

      val (ps, pb) = put(
        s"$url/api/articles/$slug",
        s"""{"title":"HTTP article","kind":"concept","summary":"a lede",
            |"tags":["sea-peoples"],"regions":["Levant"],"periodStart":-1220,"periodEnd":-1100,
            |"body":"# HTTP article\\n\\nMedinet Habu [[$ck]] and [[bronze_age_collapse]]."}""".stripMargin
      )
      assertEquals(ps, 200, pb)
      assert(pb.contains("\"sourcesCited\""), pb)
      assert(pb.contains(ck), pb)

      val (rs1, rb1) = get(s"$url/api/resolve/$ck")
      assertEquals(rs1, 200, rb1); assert(rb1.contains("\"title\":\"The Cited Paper\""), rb1)
      val (rs2, rb2) = get(s"$url/api/resolve/$slug")
      assertEquals(rs2, 200, rb2); assert(rb2.contains("\"title\":\"HTTP article\""), rb2)
      val (rs3, rb3) = get(s"$url/api/resolve/zz_names_nothing")
      assertEquals(rs3, 200, rb3); assert(!rb3.contains("\"title\""), rb3)

      val (gs, gb) = get(s"$url/api/articles/$slug")
      assertEquals(gs, 200)
      val token = """"updatedAt":"([^"]+)"""".r.findFirstMatchIn(gb).map(_.group(1)).get

      val (ls, lb) = get(s"$url/api/articles?kind=concept&title=http%20ART")
      assertEquals(ls, 200, lb)
      assert(lb.contains(slug), lb.take(400))
      assert(get(s"$url/api/articles?text=Medinet")._2.contains(slug))
      assert(!get(s"$url/api/articles?text=zzznothingmatchesthis")._2.contains(slug))
      assert(!get(s"$url/api/articles?title=zzznothingmatchesthis")._2.contains(slug))
      assert(get(s"$url/api/articles?status=foundational&limit=500")._2.contains(slug))
      assert(!get(s"$url/api/articles?status=debunked&limit=500")._2.contains(slug))
      assertEquals(get(s"$url/api/articles?tag=zz-nothing-tagged&kind=concept")._1, 200)
      assertEquals(get(s"$url/api/events?title=zzznothing&status=current&from=-1300&to=-1100")._1, 200)

      val (as, ab) = patch(s"$url/api/articles/$slug", """{"append":"## Later\n\nmore prose"}""")
      assertEquals(as, 200, ab)
      assert(ab.contains("Medinet Habu"), "the original prose survives an append: " + ab)
      assert(ab.contains("## Later"), ab)

      val (fs, fb) = patch(s"$url/api/articles/$slug", s"""{"summary":"x","ifUpdatedAt":"$token"}""")
      assertEquals(fs, 412, fb)

      assertEquals(patch(s"$url/api/articles/zz_nope", """{"summary":"x"}""")._1, 404)
      assertEquals(get(s"$url/api/articles/zz_nope")._1, 404)
      assertEquals(get(s"$url/api/articles/zz_nope/export")._1, 404)
      assertEquals(delete(s"$url/api/articles/zz_nope")._1, 404)
      assertEquals(
        put(
          s"$url/api/articles/$slug",
          """{"title":"T","kind":"concept","body":"b",
                                                     |"periodStart":-100,"periodEnd":-900}""".stripMargin
        )._1,
        400
      )

      val (hs0, hb0) = get(s"$url/article/$slug")
      assertEquals(hs0, 200)
      assert(
        hb0.contains("""<span class="dangling" title="unresolved link">bronze age collapse</span>"""),
        "an article that does not exist is not a link: " + hb0
      )

      val (cs, cb) = put(
        s"$url/api/articles/bronze_age_collapse",
        """{"title":"The Bronze Age Collapse","kind":"concept","body":"# The Bronze Age Collapse\n\nprose"}"""
      )
      assertEquals(cs, 200, cb)

      val (hs, hb) = get(s"$url/article/$slug")
      assertEquals(hs, 200)
      assert(hb.contains(s"""<a class="src-ref" data-ck="$ck" href="/source/$ck">"""), hb)
      assert(
        hb.contains("""<a class="art-ref" data-slug="bronze_age_collapse" href="/article/bronze_age_collapse">"""),
        hb
      )
      assert(hb.contains("""href="#cite-1">[1]</a>"""), "prose citations are numbered: " + hb)
      assert(hb.contains("Sources cited"), hb)
      assert(hb.contains("The Cited Paper"), "the footer carries title · year · status: " + hb)
      assert(hb.contains("2014"), hb)
      assert(hb.contains("<html"), "the standalone page is a whole document")
      assert(
        hb.contains("/web/app.bundle.js") && !hb.contains("/web/article.js"),
        "the standalone page loads the Scala.js bundle that exists, not the deleted scripts"
      )

      val (frs, frb) = get(s"$url/article/$slug?fragment=true")
      assertEquals(frs, 200)
      assert(!frb.contains("<html"), frb.take(200))
      assert(frb.contains(s"""<a class="src-ref" data-ck="$ck" href="/source/$ck">"""), frb)

      val (qs2, qb) = get(s"$url/article/$slug?q=Medinet")
      assertEquals(qs2, 200)
      assert(qb.contains("<mark"), qb)
      assert(qb.contains("match-nav"), qb)

      val (ns2, nb2) = get(s"$url/article/zz_nope")
      assertEquals(ns2, 404)
      assert(nb2.contains("No article"), nb2.take(300))

      val (bs, bb) = put(
        s"$url/api/articles/zz_http_other",
        s"""{"title":"Other","kind":"concept","body":"# Other\\n\\nsee [[$slug]]"}"""
      )
      assertEquals(bs, 200, bb)
      val (h2s, h2b) = get(s"$url/article/$slug")
      assertEquals(h2s, 200)
      assert(h2b.contains("Backlinks"), h2b)
      assert(h2b.contains("""<a class="art-ref" data-slug="zz_http_other" href="/article/zz_http_other">"""), h2b)

      val (es, eb) = get(s"$url/api/articles/$slug/export")
      assertEquals(es, 200)
      assert(eb.startsWith("---\ntype: concept\n"), eb.take(80))
      assert(eb.contains(s"slug: $slug"), eb.take(200))

      val (is, ib) = post(s"$url/api/articles/import", s"""{"text":${quote(eb)},"force":true}""")
      assertEquals(is, 200, ib)
      assert(ib.contains("\"imported\":1"), ib)
      assertEquals(get(s"$url/api/articles/$slug/export")._2, eb, "import → export is byte-stable")

      val (ks, kb) = post(s"$url/api/articles/import", s"""{"text":${quote(eb)},"mtime":1}""")
      assertEquals(ks, 200, kb)
      assert(kb.contains("\"imported\":0") && kb.contains(slug), kb)

      assert(get(s"$url/api/article-slugs")._2.contains(slug))

      assertEquals(delete(s"$url/api/articles/zz_http_other")._1, 200)
      assertEquals(delete(s"$url/api/articles/bronze_age_collapse")._1, 200)
      assertEquals(delete(s"$url/api/articles/$slug")._1, 200)
      assertEquals(get(s"$url/api/articles/$slug")._1, 404)

      b.stop()
    }

  private def quote(s: String): String =
    "\"" + s.flatMap {
      case '"'  => "\\\""
      case '\\' => "\\\\"
      case '\n' => "\\n"
      case '\r' => "\\r"
      case c    => c.toString
    } + "\""
