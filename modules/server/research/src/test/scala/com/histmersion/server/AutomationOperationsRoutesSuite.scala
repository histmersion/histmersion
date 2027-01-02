package com.histmersion
package server

import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, Response, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class AutomationOperationsRoutesSuite extends FunSuite:
  import AutomationOperationsRoutesSuite.*

  private def at(value: Json, path: String*): Json =
    path.foldLeft(value)((json, name) => json.asObject.flatMap(_(name)).getOrElse(fail(s"no field $name")))

  private def text(value: Json, path: String*): String =
    at(value, path*).asString.getOrElse(fail(s"${path.mkString(".")} is not text"))

  private def items(value: Json, path: String*): Vector[Json] =
    at(value, path*).asArray.map(_.toVector).getOrElse(fail(s"${path.mkString(".")} is not a list"))

  private def answered(answer: Answer): Json =
    assertEquals(answer.status, 200, answer.text)
    readFromString(answer.text)(using JsonCodec.jsonValueCodec)

  private def refused(answer: Answer, status: Int, problem: String, saying: String): Unit =
    assertEquals(answer.status, status, answer.text)
    val first = items(readFromString(answer.text)(using JsonCodec.jsonValueCodec), "problems").headOption
      .getOrElse(fail(s"no problem in ${answer.text}"))
    assertEquals(s"${text(first, "group")}/${text(first, "case")}", problem, answer.text)
    assert(text(first, "text").contains(saying), answer.text)

  private def stamped: Json = Json.fromString(TestResearchDefaults.clock.instant().toString)

  test("a goal is created, read, patched and deleted over REST, and a refused write stores nothing"):
    served { server =>
      def absent(slug: String): Unit =
        refused(
          server.get(s"/api/goals/$slug"),
          status = 404,
          problem = "goal/Missing",
          saying = s"no goal slug '$slug'"
        )
      absent("zzm9_capture")
      val created = answered(server.put("/api/goals/zzm9_capture")("""{"title":"Capture goal"}"""))
      assertEquals(text(created, "slug"), "zzm9_capture")
      assertEquals(text(created, "title"), "Capture goal")
      assertEquals(text(created, "status"), "planned")
      assertEquals(at(created, "notes"), Json.Null)
      assertEquals(text(created, "creator", "surface"), "rest")
      assertEquals(at(created, "updatedAt"), stamped)
      assertEquals(at(created, "createdAt"), stamped)
      assertEquals(answered(server.get("/api/goals/zzm9_capture")), created)
      val patched = answered(server.patch("/api/goals/zzm9_capture")("""{"notes":"A deterministic fixture."}"""))
      assertEquals(text(patched, "notes"), "A deterministic fixture.")
      assertEquals(
        patched.asObject.map(_.fields.filterNot(_._1 == "notes").toVector),
        created.asObject.map(_.fields.filterNot(_._1 == "notes").toVector)
      )
      assertEquals(answered(server.get("/api/goals/zzm9_capture")), patched)
      refused(
        server.put("/api/goals/zzm9_bad")("""{"title":"Bad period","periodStart":20,"periodEnd":10}"""),
        status = 400,
        problem = "period/EndsBeforeStart",
        saying = "the period ends before it starts"
      )
      absent("zzm9_bad")
      refused(
        server.put("/api/goals/zzm9_bad")("""{"title":"Unknown input","unexpected":true}"""),
        status = 400,
        problem = "request/Unparsable",
        saying = "unknown key 'unexpected'"
      )
      absent("zzm9_bad")
      val deleted = answered(server.delete("/api/goals/zzm9_capture"))
      assertEquals(text(deleted, "slug"), "zzm9_capture")
      assertEquals(at(deleted, "deleted"), Json.fromBoolean(true))
      absent("zzm9_capture")
    }

  test("a task for a goal is added, listed with its goal, closed once with its stamp and deleted once"):
    served { server =>
      assertEquals(
        text(answered(server.put("/api/goals/zzm9_capture")("""{"title":"Capture goal"}""")), "slug"),
        "zzm9_capture"
      )
      val added = answered(server.post("/api/queue/tasks")("""{"text":"Fixture task","goal":"zzm9_capture"}"""))
      val id = at(added, "id")
      assertEquals(text(added, "list"), "tasks")
      assertEquals(text(added, "text"), "Fixture task")
      assertEquals(text(added, "status"), "open")
      assertEquals(text(added, "goal"), "zzm9_capture")
      assertEquals(text(added, "creator", "kind"), "manual")
      assertEquals(text(added, "creator", "surface"), "rest")
      assertEquals(at(added, "createdAt"), stamped)
      assertEquals(at(added, "doneAt"), Json.Null)
      val listed = answered(server.get("/api/queue/tasks"))
      assertEquals(items(listed, "items"), Vector(added))
      assertEquals(
        items(listed, "goals").map(link => (at(link, "item"), items(link, "goals").map(text(_, "slug")))),
        Vector((id, Vector("zzm9_capture")))
      )
      val item = s"/api/queue/items/${id.asNumber.flatMap(_.toInt).getOrElse(fail("an item id is a number"))}"
      val done = answered(server.patch(item)("""{"status":"done"}"""))
      assertEquals(text(done, "status"), "done")
      assertEquals(at(done, "doneAt"), stamped)
      assertEquals(at(done, "id"), id)
      refused(
        server.patch(item)("""{"status":"invalid"}"""),
        status = 400,
        problem = "queue/UnknownStatus",
        saying = "unknown queue item status 'invalid' (one of: open, done, note)"
      )
      assertEquals(answered(server.delete(item)), done)
      refused(server.delete(item), status = 404, problem = "queue/Missing", saying = "")
      assertEquals(items(answered(server.get("/api/queue/tasks")), "items"), Vector.empty)
    }

  test("the activity feed answers over REST with a worklog note filed under a goal, and refuses what it cannot read"):
    served { server =>
      val added = answered(server.post("/api/queue/log")("""{"text":"Fixture note","goal":"zzm9_capture"}"""))
      val page = answered(server.get("/api/activity?goal=zzm9_capture&limit=5"))
      val entries = items(page, "entries")
      assertEquals(entries.map(text(_, "kind")), Vector("log"))
      assertEquals(entries.map(text(_, "text")), Vector("Fixture note"))
      assertEquals(entries.map(at(_, "queueItem")), Vector(at(added, "id")))
      assertEquals(at(page, "next"), Json.Null)
      assertEquals(items(answered(server.get("/api/activity?show=yours")), "entries"), Vector.empty)
      refused(
        server.get("/api/activity?show=everything"),
        status = 400,
        problem = "activity/UnknownShow",
        saying = "unknown activity view: everything"
      )
      refused(
        server.get("/api/activity?before=nonsense"),
        status = 400,
        problem = "activity/UnreadableCursor",
        saying = "before takes the cursor"
      )
    }

  test("an agent-state document is stored as normalised JSON, read back, refused when not JSON and deleted once"):
    served { server =>
      def absent(key: String): Unit = refused(
        server.get(s"/api/agent-state/$key"),
        status = 404,
        problem = "agentState/Missing",
        saying = s"no agent state record key '$key'"
      )
      absent("zzm9_capture")
      refused(
        server.put("/api/agent-state/zzm9_invalid")("""{"value":"fixture value"}"""),
        status = 400,
        problem = "agentState/NotJson",
        saying = ""
      )
      absent("zzm9_invalid")
      val stored = answered(server.put("/api/agent-state/zzm9_capture")("""{"value":"{\"count\":1}"}"""))
      assertEquals(text(stored, "key"), "zzm9_capture")
      assertEquals(text(stored, "value"), """{"count": 1}""")
      assertEquals(at(stored, "updatedAt"), stamped)
      assertEquals(answered(server.get("/api/agent-state/zzm9_capture")), stored)
      refused(
        server.put("/api/agent-state/zzm9_capture")("""{"value":false}"""),
        status = 400,
        problem = "request/Unparsable",
        saying = "expected '\"'"
      )
      assertEquals(answered(server.get("/api/agent-state/zzm9_capture")), stored)
      val deleted = answered(server.delete("/api/agent-state/zzm9_capture"))
      assertEquals(text(deleted, "key"), "zzm9_capture")
      assertEquals(at(deleted, "deleted"), Json.fromBoolean(true))
      absent("zzm9_capture")
    }

object AutomationOperationsRoutesSuite:
  final case class Answer(status: Int, text: String)

  final class Server(client: SyncBackend, port: Int):
    private def request(method: Method, path: String) =
      basicRequest.method(method, Uri.unsafeParse(s"http://127.0.0.1:$port$path"))

    private def answer(response: Response[Either[String, String]]): Answer =
      Answer(response.code.code, response.body.merge)

    private def sent(method: Method, path: String)(body: String): Answer =
      answer(request(method, path).header("Content-Type", "application/json").body(body).send(client))

    def get(path: String): Answer = answer(request(Method.GET, path).send(client))
    def delete(path: String): Answer = answer(request(Method.DELETE, path).send(client))
    def put(path: String)(body: String): Answer = sent(Method.PUT, path)(body)
    def patch(path: String)(body: String): Answer = sent(Method.PATCH, path)(body)
    def post(path: String)(body: String): Answer = sent(Method.POST, path)(body)

  def served[A](use: Server -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(throw IllegalStateException("no loopback"))
    val composition =
      TestResearchComposition
        .Boot(TestResearchDefaults.bundled, Vector(loopback), TestResearchDefaults.owner)
        .composition
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try use(Server(client, binding.port))
      finally client.close()
    }
