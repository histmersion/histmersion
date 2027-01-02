package com.histmersion
package server

import api.kernel.creator.Creation
import domain.kernel.creator.Creator
import domain.research.articles.{ArticleService, ResearchState, Slug}
import kernel.boundary.text.Show.shown
import util.database.SharedState
import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class RequestAttributionSuite extends FunSuite:
  final private case class Sent(method: Method, path: String, body: String, creation: Option[String])

  private def served[A](articles: SharedState[ResearchState])(
      work: (Sent => (Int, String)) -> A
  ): (A, TestResearchComposition.Boot) =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val fixture = TestResearchComposition.Boot(
      "histmersion { server { port = 8000 } }",
      Vector(loopback),
      TestResearchDefaults.owner,
      articles = ArticleService.InMemory(articles)
    )
    val composition = fixture.composition
    val server = NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList)
    val result = Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work(sent =>
          val request = basicRequest
            .method(sent.method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}${sent.path}"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(sent.body)
          val headed = sent.creation.fold(request)(text => request.header(Creation.Requested.header, text))
          val response = headed.send(client)
          (response.code.code, response.body.merge)
        )
      finally client.close()
    }
    (result, fixture)

  private def sources[A](work: (Sent => (Int, String)) -> A): (A, TestResearchComposition.Boot) =
    served(SharedState(ResearchState.empty))(work)

  private def put(citekey: String, fields: String, creation: Option[String]): Sent =
    Sent(
      method = Method.PUT,
      path = s"/api/sources/$citekey",
      body = s"""{"title":"Zqtitle"$fields}""",
      creation = creation
    )

  private def creatorOf(fixture: TestResearchComposition.Boot, citekey: String): Option[Creator] =
    fixture.library.get().sources.values.filter(_.citekey.shown == citekey).map(_.creator).headOption

  private def code(surface: Creator.Surface): Creator =
    Creator.Automated(
      Creator.Part.Known(Creator.Plugin("fixture")),
      Creator.Part.Known(Creator.Workflow("enrich")),
      Creator.Part.Known(Creator.Agent.Code),
      Creator.Part.Known(surface)
    )

  private def mcp(arguments: String): Sent =
    Sent(
      method = Method.POST,
      path = "/mcp",
      body =
        s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"put_source","arguments":$arguments}}""",
      creation = None
    )

  test("REST without attribution is unattributed; the CLI and the web are the person; a body wins over the header"):
    val (statuses, fixture) = sources(send =>
      Vector(
        send(put(citekey = "zqa2001_plain", fields = "", creation = None)),
        send(put(citekey = "zqa2001_cli", fields = "", creation = Some("""{"via":"cli"}"""))),
        send(put(citekey = "zqa2001_web", fields = "", creation = Some("""{"via":"web"}"""))),
        send(put(citekey = "zqa2001_rest", fields = ""","via":"rest"""", creation = None)),
        send(put(citekey = "zqa2001_bodied", fields = ""","via":"web"""", creation = Some("""{"via":"cli"}"""))),
        send(
          put(
            citekey = "zqa2001_coded",
            fields = "",
            creation = Some("""{"via":"cli","createdBy":{"plugin":"fixture","workflow":"enrich"}}""")
          )
        )
      ).map(_._1)
    )
    assertEquals(statuses, Vector.fill(6)(200))
    assertEquals(creatorOf(fixture, "zqa2001_plain"), Some(Creator.Unattributed(Creator.Surface.Rest)))
    assertEquals(creatorOf(fixture, "zqa2001_cli"), Some(Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))))
    assertEquals(creatorOf(fixture, "zqa2001_web"), Some(Creator.Manual(Creator.Part.Known(Creator.Surface.Web))))
    assertEquals(creatorOf(fixture, "zqa2001_rest"), Some(Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))))
    assertEquals(creatorOf(fixture, "zqa2001_bodied"), Some(Creator.Manual(Creator.Part.Known(Creator.Surface.Web))))
    assertEquals(creatorOf(fixture, "zqa2001_coded"), Some(code(Creator.Surface.Cli)))

  test("an invalid partial attribution or an unreadable header is refused and writes nothing"):
    val (answers, fixture) = sources(send =>
      Vector(
        send(put(citekey = "zqb2001_partial", fields = ""","createdBy":{"plugin":"fixture"}""", creation = None)),
        send(
          put(
            citekey = "zqb2001_malformed",
            fields = ""","createdBy":{"plugin":"Bad Name","workflow":"enrich"}""",
            creation = None
          )
        ),
        send(
          put(
            citekey = "zqb2001_model",
            fields = ""","createdBy":{"plugin":"fixture","workflow":"enrich","agentDefinition":"reader"}""",
            creation = None
          )
        ),
        send(put(citekey = "zqb2001_header", fields = "", creation = Some("not json"))),
        send(put(citekey = "zqb2001_unknown", fields = "", creation = Some("""{"via":"fax"}"""))),
        send(put(citekey = "zqb2001_extra", fields = "", creation = Some("""{"via":"cli","who":"me"}""")))
      )
    )
    assertEquals(answers.map(_._1), Vector.fill(6)(400), answers.mkString("\n"))
    assert(answers.head._2.contains("createdBy requires workflow"), answers.head._2)
    assert(answers(3)._2.contains(Creation.Requested.header), answers(3)._2)
    assertEquals(
      Vector("partial", "malformed", "model", "header", "unknown", "extra").flatMap(name =>
        creatorOf(fixture, s"zqb2001_$name")
      ),
      Vector.empty
    )

  test("MCP without attribution is unattributed via the MCP; a named caller is automated via the MCP"):
    val (answers, fixture) = sources(send =>
      Vector(
        send(mcp("""{"citekey":"zqc2001_plain","body":{"title":"Zqtitle"}}""")),
        send(
          mcp(
            """{"citekey":"zqc2001_named","body":{"title":"Zqtitle","createdBy":{"plugin":"fixture","workflow":"enrich"}}}"""
          )
        )
      )
    )
    assertEquals(answers.map(_._1), Vector(200, 200), answers.mkString("\n"))
    assertEquals(creatorOf(fixture, "zqc2001_plain"), Some(Creator.Unattributed(Creator.Surface.Mcp)))
    assertEquals(creatorOf(fixture, "zqc2001_named"), Some(code(Creator.Surface.Mcp)))

  test("an article put and patch record the request's attribution on the article and its versions"):
    val articles = SharedState(ResearchState.empty)
    val article = """{"title":"Zqwalls","kind":"concept","body":"## Overview\n\nWalls.\n"}"""
    val (statuses, _) = served(articles)(send =>
      Vector(
        send(Sent(method = Method.PUT, path = "/api/articles/zq_walls", body = article, creation = None)),
        send(
          Sent(
            method = Method.PATCH,
            path = "/api/articles/zq_walls",
            body = """{"summary":"Walls, again."}""",
            creation = Some("""{"via":"cli"}""")
          )
        ),
        send(
          Sent(
            method = Method.PATCH,
            path = "/api/articles/zq_walls",
            body = """{"summary":"Walls, once more.","createdBy":{"plugin":"fixture"}}""",
            creation = None
          )
        )
      ).map(_._1)
    )
    assertEquals(statuses, Vector(200, 200, 400))
    val stored = articles.get()
    assertEquals(
      stored.articles.get(Slug("zq_walls")).map(_.creator),
      Some(Creator.Unattributed(Creator.Surface.Rest))
    )
    assertEquals(
      stored.versions.map(_.version.creator),
      Vector(Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)))
    )

  private def creationIn(answer: String): Option[String] =
    "\"creator\"\\s*:\\s*\\{[^}]*\\}".r.findFirstIn(answer).map(_.replaceAll("\\s", ""))

  test("a queue addition without a named creator is by hand on its surface; a named one is automated"):
    def queued(creation: Option[String]): Sent =
      Sent(
        method = Method.POST,
        path = "/api/queue/acquire",
        body = """{"text":"Get 10.5555/zq.attributed"}""",
        creation
      )
    val (answers, _) = sources(send =>
      Vector(
        send(queued(None)),
        send(queued(Some("""{"via":"cli"}"""))),
        send(queued(Some("""{"via":"web"}"""))),
        send(queued(Some("""{"via":"cli","createdBy":{"plugin":"fixture","workflow":"enrich"}}""")))
      )
    )
    assertEquals(answers.map(_._1), Vector.fill(4)(200), answers.mkString("\n"))
    val creations = answers.map(answer => creationIn(answer._2).getOrElse(fail(answer._2)))
    assert(creations(0).contains("\"kind\":\"manual\"") && creations(0).contains("\"surface\":\"rest\""), creations(0))
    assert(creations(1).contains("\"kind\":\"manual\"") && creations(1).contains("\"surface\":\"cli\""), creations(1))
    assert(creations(2).contains("\"kind\":\"manual\"") && creations(2).contains("\"surface\":\"web\""), creations(2))
    assert(
      creations(3).contains("\"kind\":\"automated\"") && creations(3).contains("\"plugin\":\"fixture\""),
      creations(3)
    )

  test("an event put from the CLI is the person's by the CLI, and from plain REST unattributed"):
    def put(id: String, creation: Option[String]): Sent =
      Sent(
        method = Method.PUT,
        path = s"/api/events/$id",
        body = """{"label":"A Zq event","kind":"event","timeSpan":{"notBefore":-900,"notAfter":-800}}""",
        creation = creation
      )
    def shown(id: String): Sent = Sent(method = Method.GET, path = s"/api/events/$id", body = "", creation = None)
    val (answers, _) = sources(send =>
      Vector(
        send(put("zq_cli_event", Some("""{"via":"cli"}"""))),
        send(put("zq_rest_event", None)),
        send(shown("zq_cli_event")),
        send(shown("zq_rest_event"))
      )
    )
    assertEquals(answers.map(_._1), Vector(200, 200, 200, 200), answers.mkString("\n"))
    val cli = creationIn(answers(2)._2).getOrElse(fail(answers(2)._2))
    val rest = creationIn(answers(3)._2).getOrElse(fail(answers(3)._2))
    assert(cli.contains("\"kind\":\"manual\"") && cli.contains("\"surface\":\"cli\""), cli)
    assert(rest.contains("\"kind\":\"unattributed\"") && rest.contains("\"surface\":\"rest\""), rest)
