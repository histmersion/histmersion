package com.histmersion
package server

import api.data.checks.Lint
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class LintRoutesSuite extends FunSuite:
  private def served[A](role: Roles.Name = TestDataDefaults.owner)(work: ((Method, String) => (Int, String)) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestDataComposition.Boot(TestDataDefaults.bundled, Vector(loopback), role).composition
    val server = NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work((method, path) =>
          val response =
            basicRequest.method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path")).send(client)
          (response.code.code, response.body.merge)
        )
      finally client.close()
    }

  private def served: Vector[String] = Vector(
    "dangling-edges",
    "unresolved-short-citekeys",
    "no-findings",
    "no-period",
    "no-regions",
    "empty-summary",
    "unassessed-status",
    "duplicate-doi",
    "duplicate-sha256",
    "orphan-sources",
    "stale-chunks",
    "undated-findings",
    "unlocated-findings",
    "legacy-figure-links",
    "dangling-article-links",
    "non-canonical-tag",
    "missing-year",
    "year-citekey-mismatch",
    "author-pipe",
    "article-filler",
    "article-uncited-paragraph",
    "article-thin-summary",
    "article-critique-pairing",
    "superseded-without-edge",
    "article-markdown",
    "note-markdown",
    "finding-geocode",
    "finding-unplaced",
    "place-kind",
    "place-grid-point",
    "place-imported-point-area",
    "finding-placeholder",
    "media-licence",
    "event-correction-conflict",
    "source-places-current"
  )

  private def names(body: String): Vector[String] =
    readFromString[Lint](body).rules.map(rule => rule.rule.shown)

  test("an empty corpus reports every served rule clean, across the four owners in the registered order"):
    served() { send =>
      val (status, body) = send(Method.GET, "/api/lint")
      assertEquals(status, 200, body)
      assertEquals(names(body), served)
      assert(readFromString[Lint](body).rules.forall(_.items.isEmpty), body)
    }

  test("named rules come back in the order asked, once each, whatever their case and blanks"):
    served() { send =>
      val (status, body) = send(Method.GET, "/api/lint?rule=%20Media-Licence&rule=dangling-edges&rule=media-licence")
      assertEquals(status, 200, body)
      assertEquals(names(body), Vector("media-licence", "dangling-edges"))
    }

  test("an unknown rule is refused with every unknown name; every registered rule is served"):
    served() { send =>
      val (unknown, refusal) = send(Method.GET, "/api/lint?rule=no-such-rule&rule=dangling-edges")
      assertEquals(unknown, 400, refusal)
      assert(refusal.contains("unknown lint rule(s): no-such-rule"), refusal)
      val (placed, answer) = send(Method.GET, "/api/lint?rule=place-kind&rule=finding-geocode")
      assertEquals(placed, 200, answer)
      assertEquals(names(answer), Vector("place-kind", "finding-geocode"))
    }

  test("the safe fixes on an empty corpus change nothing and report every counter at zero"):
    served() { send =>
      val (status, body) = send(Method.POST, "/api/lint/fix")
      assertEquals(status, 200, body)
      val fixed = readFromString[Lint.Fixed](body)
      assertEquals(
        fixed.applied.map(_.shown),
        Vector("resolve-edges: 0 edge target(s) rewritten", "reindex: 0 source(s) → 0 chunk(s)")
      )
      val (again, repeated) = send(Method.POST, "/api/lint/fix?rule=unknown-rule")
      assertEquals(again, 200, repeated)
      assertEquals(readFromString[Lint.Fixed](repeated), fixed)
      val (named, kinds) = send(Method.POST, "/api/lint/fix?rule=place-kind&rule=finding-geocode")
      assertEquals(named, 200, kinds)
      assertEquals(
        readFromString[Lint.Fixed](kinds).applied.map(_.shown),
        fixed.applied.map(_.shown) ++ Vector(
          "finding-geocode: 0 finding(s) moved to the place the current geocoder chooses",
          "place-kind: 0 place(s) reclassified, 0 merged into their replacement"
        )
      )
    }

  private def tool(arguments: String): String =
    s"""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"lint","arguments":$arguments}}"""

  private def mcp(send: (Method, String, String) => (Int, String), arguments: String): String =
    val (status, body) = send(Method.POST, "/mcp", tool(arguments))
    assertEquals(status, 200, body)
    body

  private def posting[A](role: Roles.Name = TestDataDefaults.owner)(
      work: ((Method, String, String) => (Int, String)) -> A
  ): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestDataComposition.Boot(TestDataDefaults.bundled, Vector(loopback), role).composition
    val server = NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work((method, path, body) =>
          val response = basicRequest
            .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(body)
            .send(client)
          (response.code.code, response.body.merge)
        )
      finally client.close()
    }

  test("the memory twin reports what a write put in it, and a repeated safe fix changes nothing"):
    posting() { send =>
      val (put, written) =
        send(Method.PUT, "/api/sources/zzlint2001_tags", """{"title":"Tagged","tags":["Bad Tag"],"year":2001}""")
      assertEquals(put, 200, written)
      val (status, body) = send(Method.GET, "/api/lint?rule=non-canonical-tag", "")
      assertEquals(status, 200, body)
      val rule = readFromString[Lint](body).rules
      assertEquals(rule.map(_.count.shown), Vector("1"))
      assertEquals(
        rule.flatMap(_.items).map(item => s"${item.citekey.shown} ${item.detail.shown}"),
        Vector("zzlint2001_tags tag 'Bad Tag' → 'bad_tag'")
      )
      val (first, once) = send(Method.POST, "/api/lint/fix", "")
      val (second, twice) = send(Method.POST, "/api/lint/fix", "")
      assertEquals((first, second), (200, 200), s"$once\n$twice")
      assertEquals(readFromString[Lint.Fixed](twice), readFromString[Lint.Fixed](once))
    }

  test("the lint tool answers master's Markdown for named rules, repairs first with fix, and checks one subject"):
    posting() { send =>
      val clean = mcp(send, """{"rules":["media-licence"]}""")
      assert(clean.contains("""### Lint: clean (1 rule(s) checked)\n\n_clean: media-licence_"""), clean)
      val fixed = mcp(send, """{"rules":["dangling-edges"],"fix":true}""")
      assert(fixed.contains("""- fixed: resolve-edges: 0 edge target(s) rewritten"""), fixed)
      assert(fixed.contains("""_clean: dangling-edges_"""), fixed)
      val unknown = mcp(send, """{"rules":["no-such-rule"]}""")
      assert(unknown.contains("unknown lint rule(s): no-such-rule"), unknown)
      val source = mcp(send, """{"source":"zz_missing2026"}""")
      assert(source.contains("\"isError\":true"), source)
    }

  test("a reader may not run the safe fixes, and one without research read may not read the corpus report"):
    served(TestDataDefaults.reader) { send =>
      val (fix, refused) = send(Method.POST, "/api/lint/fix")
      assertEquals(fix, 403, refused)
      val (report, denied) = send(Method.GET, "/api/lint")
      assertEquals(report, 403, denied)
    }
