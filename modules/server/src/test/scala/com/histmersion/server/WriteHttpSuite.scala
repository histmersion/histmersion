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
import com.histmersion.util.json.RawJson
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.database.TestCreators.given

class WriteHttpSuite extends munit.FunSuite:
  private val testDb = TestDb.url
  override def munitIgnore: Boolean = testDb.isEmpty

  private def testConfig: AppConfig =
    val base = AppConfig.load()
    base.modify(_.db).setTo(base.db.modify(_.url).setTo(TestDb.dbUrl.get))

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

  private val ck = "zz_http_writes"

  test("put → get → patch → export over HTTP, with 412 on a stale precondition"):
    val cfg = testConfig
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}"

      val (ps, pb) = put(
        s"$url/api/sources/$ck",
        s"""{"title":"HTTP writes","authors":["A"],"year":2020,"status":"current",
            |"tags":["adna"],"summary":"s","notes":"# article",
            |"findings":[{"claim":"one","lon":32.0,"lat":39.0,"periodStart":-1800,"periodEnd":-1700}]}""".stripMargin
      )
      assertEquals(ps, 200, pb)
      assert(pb.contains("HTTP writes"), pb)

      val (gs, gb) = get(s"$url/api/sources/$ck")
      assertEquals(gs, 200)
      assert(gb.contains("\"notes\""), gb)
      val token = """"updatedAt":"([^"]+)"""".r.findFirstMatchIn(gb).map(_.group(1)).get

      val (as, ab) = patch(s"$url/api/sources/$ck", """{"tags":{"add":["sea-peoples"]}}""")
      assertEquals(as, 200, ab)
      assert(ab.contains("sea-peoples"), ab)
      assert(ab.contains("\"one\""), "the finding must survive a tags-only patch: " + ab)

      val (fs, fb) = patch(s"$url/api/sources/$ck", s"""{"summary":"x","ifUpdatedAt":"$token"}""")
      assertEquals(fs, 412, fb)
      assert(fb.contains("has moved on"), fb)

      assertEquals(patch(s"$url/api/sources/zz_nope", """{"summary":"x"}""")._1, 404)
      assertEquals(get(s"$url/api/sources/zz_nope/export")._1, 404)

      assertEquals(patch(s"$url/api/sources/$ck", """{"period":{"start":-100,"end":-900}}""")._1, 400)

      val (es, eb) = get(s"$url/api/sources/$ck/export")
      assertEquals(es, 200)
      assert(eb.startsWith("---\n"), eb.take(80))
      assert(eb.contains(s"citekey: $ck"), eb.take(200))
      assert(eb.contains("# article"), eb)

      val (ks, kb) = get(s"$url/api/citekeys")
      assertEquals(ks, 200)
      assert(kb.contains(ck), kb.take(200))

      val note = "---\ncitekey: zz_http_import\ntitle: Imported\n---\nthe article\n"
      val (is, ib) = post(s"$url/api/sources/import", s"""{"text":${quote(note)},"mtime":1,"force":true}""")
      assertEquals(is, 200, ib)
      assert(ib.contains("\"imported\":1"), ib)

      val (ss, sb) = post(s"$url/api/sources/import", s"""{"text":${quote(note)},"mtime":1}""")
      assertEquals(ss, 200, sb)
      assert(sb.contains("\"imported\":0"), sb)
      assert(sb.contains("zz_http_import"), sb)

      val (rs, rb) = post(s"$url/api/sources/import", s"""{"text":${quote(note)},"mtime":1,"force":true}""")
      assertEquals(rs, 200, rb)
      assert(rb.contains("\"imported\":1"), rb)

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

  test("patch over HTTP: a foreign edge src is a 400, null clears metadata, calibreId re-links"):
    val cfg = testConfig
    val k = "zz_http_patch_rules"
    val dst = "zz_http_patch_dst"
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}"
      try
        assertEquals(put(s"$url/api/sources/$dst", """{"title":"Target","authors":["B"]}""")._1, 200)
        val (ps, pb) = put(
          s"$url/api/sources/$k",
          """{"title":"Rules","authors":["A"],"year":2001,"doi":"10.1/zzrules","venue":"V","calibreId":"1805"}"""
        )
        assertEquals(ps, 200, pb)

        val (es, eb) = patch(
          s"$url/api/sources/$k",
          s"""{"edges":{"add":[{"src":"zz_someone_else","dst":"$dst","kind":"refutes"}]}}"""
        )
        assertEquals(es, 400, eb)
        assert(eb.contains("is stored on '"), eb)

        val (os, ob) = patch(s"$url/api/sources/$k", s"""{"edges":{"add":[{"dst":"$dst","kind":"refutes"}]}}""")
        assertEquals(os, 200, ob)
        val (_, nb0) = get(s"$url/api/neighbors/$k?kind=refutes")
        assert(nb0.contains(dst), "the edge is stored FROM the patched source: " + nb0)
        assert(!nb0.contains("zz_someone_else"), nb0)

        val (ns, nb) = patch(s"$url/api/sources/$k", """{"metadata":{"doi":null,"year":null,"calibreId":"1806"}}""")
        assertEquals(ns, 200, nb)
        val (_, gb) = get(s"$url/api/sources/$k")
        assert(!gb.contains("10.1/zzrules"), "doi:null must clear the DOI: " + gb.take(400))
        assert(!gb.contains("\"year\":2001"), "year:null must clear the year: " + gb.take(400))
        assert(gb.contains("\"venue\":\"V\""), "an absent field is left alone: " + gb.take(400))
        val (_, mb) = get(s"$url/api/acquire/calibre/meta?citekey=$k")
        assert(mb.contains("\"calibreId\":\"1806\""), "metadata.calibreId must re-link: " + mb)
        assertEquals(patch(s"$url/api/sources/$k", """{"metadata":{"title":null}}""")._1, 400)
      finally b.stop()
    }

  private def mcp(url: String, tool: String, args: String): (Int, String) =
    send(
      json(s"$url/mcp")
        .header("accept", "application/json, text/event-stream")
        .POST(
          HttpRequest.BodyPublishers
            .ofString(s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":$args}}""")
        )
        .build()
    )

  test("strict writes over HTTP and MCP: an unknown or misplaced key is a 400 naming it, and nothing is written"):
    val cfg = testConfig
    val k = "zz_http_strict"
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}"
      try
        assertEquals(put(s"$url/api/sources/$k", """{"title":"Strict","authors":["A"],"tags":["keep"]}""")._1, 200)

        val (s1, b1) = patch(s"$url/api/sources/$k", """{"status":"contested","tags":{"add":["x"]}}""")
        assertEquals(s1, 400, b1)
        assert(b1.contains("unknown key 'status'"), b1)
        assert(b1.contains("metadata.status"), b1)
        val (s2, b2) = patch(s"$url/api/sources/$k", """{"tags":{"items":["x"]}}""")
        assertEquals(s2, 400, b2)
        assert(b2.contains("unknown key 'items'"), b2)
        val (s3, b3) = put(s"$url/api/sources/$k", """{"title":"Strict","tag":["x"]}""")
        assertEquals(s3, 400, b3)
        assert(b3.contains("unknown key 'tag'"), b3)
        val (s4, b4) =
          put(s"$url/api/articles/zz-http-strict", """{"title":"T","kind":"concept","body":"b","tagz":[]}""")
        assertEquals(s4, 400, b4)
        assert(b4.contains("unknown key 'tagz'"), b4)

        val (_, gb) = get(s"$url/api/sources/$k")
        assert(gb.contains("\"status\":\"unassessed\""), "a refused patch writes nothing: " + gb.take(300))
        assert(!gb.contains("\"x\""), gb.take(300))

        val (_, m1) =
          mcp(url, "patch_source", s"""{"citekey":"$k","patch":{"findings":{"add":[{"claim":"c","date":1}]}}}""")
        assert(m1.contains("unknown key 'date'"), m1)
        val (_, m2) = mcp(url, "patch_source", s"""{"citekey":"$k","patch":{},"tags":{"add":["x"]}}""")
        assert(m2.contains("unknown key 'tags'"), m2)
        val (_, gb2) = get(s"$url/api/sources/$k")
        assert(!gb2.contains("\"x\""), gb2.take(300))
      finally b.stop()
    }

  test(
    "an attestation with an unknown target type is a 400 naming the five, a missing source a 404 — over HTTP and MCP"
  ):
    val cfg = testConfig
    val k = "zz_http_attest"
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}"
      try
        assertEquals(put(s"$url/api/sources/$k", """{"title":"Attested"}""")._1, 200)
        val (s1, b1) = post(s"$url/api/attestations", s"""{"citekey":"$k","targetType":"bogus","targetId":"x"}""")
        assertEquals(s1, 400, b1)
        assert(
          b1.contains("unknown attestation target 'bogus' (one of: finding, event, event_dating, place, edge)"),
          b1
        )
        val (s2, b2) =
          post(s"$url/api/attestations", """{"citekey":"zz_http_attest_none","targetType":"event","targetId":"x"}""")
        assertEquals(s2, 404, b2)
        val (m1s, m1) = mcp(url, "put_attestation", s"""{"citekey":"$k","targetType":"bogus","targetId":"x"}""")
        assertEquals(m1s, 200, m1)
        assert(m1.contains("unknown attestation target") && !m1.contains("Internal server error"), m1)
        val (s3, b3) = post(s"$url/api/attestations", s"""{"citekey":"$k","targetType":" Event ","targetId":"zz_e"}""")
        assertEquals(s3, 200, b3)
        assert(b3.contains("\"targetType\":\"event\""), b3)
        val id = "\"id\":(\\d+)".r.findFirstMatchIn(b3).map(_.group(1)).getOrElse(fail(b3))
        assertEquals(send(json(s"$url/api/attestations/$id").DELETE().build())._1, 200)
      finally b.stop()
    }

  test("put over HTTP: a foreign edge src is a 400; an omitted src or an old citekey of the source is accepted"):
    val cfg = testConfig
    val k = "zz_http_put_edges"
    val dst = "zz_http_put_edges_dst"
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}"
      try
        assertEquals(put(s"$url/api/sources/$dst", """{"title":"Target"}""")._1, 200)
        val (s1, b1) = put(
          s"$url/api/sources/$k",
          s"""{"title":"P","edges":[{"src":"zz_someone_else","dst":"$dst","kind":"refutes"}]}"""
        )
        assertEquals(s1, 400, b1)
        assert(b1.contains("is stored on '"), b1)
        val (s2, b2) = put(s"$url/api/sources/$k", s"""{"title":"P","edges":[{"dst":"$k","kind":"refutes"}]}""")
        assertEquals(s2, 400, b2)
        assert(b2.contains("src, dst must differ"), b2)
        val (s3, b3) =
          put(s"$url/api/sources/$k", s"""{"title":"P","edges":[{"src":"$k","dst":"$dst","kind":"refutes"}]}""")
        assertEquals(s3, 200, b3)
        val (_, nb) = get(s"$url/api/neighbors/$k?kind=refutes")
        assert(nb.contains(dst), nb)

        val k2 = k + "_renamed"
        get(s"$url/api/sources/$k2") match
          case (200, _) => ()
          case _        =>
            assertEquals(post(s"$url/api/sources/$k/rename", s"""{"newCitekey":"$k2"}""")._1, 200)
        val (s4, b4) =
          put(s"$url/api/sources/$k2", s"""{"title":"P2","edges":[{"src":"$k","dst":"$dst","kind":"challenges"}]}""")
        assertEquals(s4, 200, b4)
        val (_, nb2) = get(s"$url/api/neighbors/$k2?kind=challenges")
        assert(nb2.contains(dst), nb2)
      finally b.stop()
    }

  private def toolResult(body: String): (Boolean, Option[hearth.kindlings.jsoniterjson.Json]) =
    val result = RawJson.parse(body).toOption.flatMap(_.cursor.downField("result").focus)
    (
      result.flatMap(_.cursor.downField("isError").focus).flatMap(_.asBoolean).contains(true),
      result.flatMap(_.cursor.downField("structuredContent").focus)
    )

  test("over MCP a refusal is flagged as an error and carries the typed problem; an agent stays on the legal chain"):
    val cfg = testConfig
    supervised {
      val b = Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0)).start()
      val url = s"http://127.0.0.1:${b.port}"
      try
        val refusals = List(
          "get_source" -> """{"citekey":"zz_no_such_source"}""" -> "Entity",
          "queue" -> """{"action":"frobnicate"}""" -> "Unknown",
          "merges" -> """{"action":"show"}""" -> "Missing",
          "ingest_doi" -> """{"id":"10.1038/zztest001","legalOnly":false}""" -> "LegalOnly",
          "config" -> """{"action":"set","key":"acquire.allow-unauthorised","value":"true"}""" -> "PersonHeldSetting",
          "config" -> """{"action":"set","key":"acquire.agents-may-use-unauthorised","value":"true"}""" ->
            "PersonHeldSetting"
        )
        refusals.foreach { case ((tool, args), kind) =>
          val (s, body) = mcp(url, tool, args)
          assertEquals(s, 200, body)
          val (isError, structured) = toolResult(body)
          assert(isError, s"$tool $args: $body")
          val problems = structured.flatMap(_.cursor.downField("problems").focus).map(_.noSpaces).getOrElse("")
          assert(problems.contains(kind), s"$tool $args: $problems")
        }
        val (_, ok) = mcp(url, "ping", "{}")
        assert(!toolResult(ok)._1, ok)
      finally b.stop()
    }
