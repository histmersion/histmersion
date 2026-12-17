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
  private def served[A](role: Roles.Name = TestComposition.owner)(work: ((Method, String) => (Int, String)) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), role).composition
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
    "media-licence",
    "event-correction-conflict"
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

  test("an unknown rule is refused with every unknown name; a registered rule nobody serves yet is unavailable"):
    served() { send =>
      val (unknown, refusal) = send(Method.GET, "/api/lint?rule=no-such-rule&rule=dangling-edges")
      assertEquals(unknown, 400, refusal)
      assert(refusal.contains("unknown lint rule(s): no-such-rule"), refusal)
      val (unserved, answer) = send(Method.GET, "/api/lint?rule=place-kind")
      assertEquals(unserved, 503, answer)
      assert(answer.contains("place-kind"), answer)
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
      val (named, refusal) = send(Method.POST, "/api/lint/fix?rule=place-kind")
      assertEquals(named, 503, refusal)
    }

  test("a reader may not run the safe fixes, and one without research read may not read the corpus report"):
    served(TestComposition.reader) { send =>
      val (fix, refused) = send(Method.POST, "/api/lint/fix")
      assertEquals(fix, 403, refused)
      val (report, denied) = send(Method.GET, "/api/lint")
      assertEquals(report, 403, denied)
    }
