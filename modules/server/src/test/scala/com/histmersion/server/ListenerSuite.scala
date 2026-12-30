package com.histmersion
package server

import api.kernel.BuildId
import api.kernel.operation.Operation
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.{query, stringToPath}
import sttp.tapir.server.netty.sync.NettySyncServer

final class ListenerSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  server {
      |    # The port.
      |    port = 8000
      |    port = ${?HISTMERSION_PORT}
      |  }
      |}
      |""".stripMargin

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def answers(
      paths: Vector[String],
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name = TestComposition.owner,
      settings: String = reference
  ): Vector[(Int, String)] =
    val endpoints = TestComposition(settings, trusted, trustedAs).composition.endpoints.toList
    Scope.supervised {
      val binding = summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        paths.map { path =>
          val answer = basicRequest
            .get(uri"http://127.0.0.1:${binding.port}/api/$path")
            .send(backend)
          (answer.code.code, answer.body.fold(identity, identity))
        }
      finally backend.close()
    }

  private def posted(
      paths: Vector[String],
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name
  ): Vector[(Int, String)] =
    val endpoints = TestComposition(reference, trusted, trustedAs).composition.endpoints.toList
    Scope.supervised {
      val binding = summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        paths.map { path =>
          val segments = path.split('/').toSeq
          val answer = basicRequest.post(uri"http://127.0.0.1:${binding.port}/api/$segments").send(backend)
          (answer.code.code, answer.body.fold(identity, identity))
        }
      finally backend.close()
    }

  test(
    "a reload over HTTP answers master's report; a restart under no service is unavailable; a reader may do neither"
  ):
    val found = posted(Vector("config/reload", "server/restart"), Vector(loopback), TestComposition.owner)
    assertEquals(found.map(_._1), Vector(200, 503))
    assertEquals(
      found(0)._2,
      """{"published":false,"generation":0,"applied":[],"restartOnly":[],"rebuilt":[],"plugins":[],"draining":[],""" +
        """"errors":[],"warnings":[],"file":null}"""
    )
    assert(found(1)._2.contains(""""case":"NoService""""), found(1)._2)
    val refused = posted(Vector("config/reload", "server/restart"), Vector(loopback), TestComposition.reader)
    assertEquals(refused.map(_._1), Vector(403, 403))

  test("the instance and settings operations answer over HTTP to the loopback"):
    val found = answers(Vector("version", "health", "session", "settings"), trusted = Vector(loopback))
    assertEquals(found.map(_._1), Vector(200, 200, 200, 200))
    assertEquals(found(0)._2, """{"name":"Histmersion","version":"test"}""")
    assert(found(1)._2.contains(""""schemaVersion":"116""""), found(1)._2)
    assert(found(2)._2.startsWith("""{"principal":"local","permissions":["instance.read","""), found(2)._2)
    assert(found(3)._2.contains(""""key":"histmersion.server.port""""), found(3)._2)

  test("a trusted request acts as trusted-as: a reader reads, its session lists only its permissions"):
    val found = answers(Vector("session", "settings"), trusted = Vector(loopback), trustedAs = TestComposition.reader)
    assertEquals(found.map(_._1), Vector(200, 200))
    assert(found(0)._2.contains(""""permissions":["instance.read","settings.read","catalogue.read"]"""), found(0)._2)
    assert(
      found(0)._2.contains(""""operations":["version","health","session","config","commands","about""""),
      found(0)._2
    )
    assert(!found(0)._2.contains(""""settings_write""""), found(0)._2)
    assert(!found(0)._2.contains(""""bookmarks""""), found(0)._2)

  test("a reader's settings write is refused"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.reader).composition
    val options = composition.options
    val endpoints = composition.endpoints.toList
    val found = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        val written = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/settings")
          .body(
            """{"changes":[{"key":"histmersion.server.port","value":"8001"}],"literalConsent":false,"reload":false}"""
          )
          .send(backend)
        (written.code.code, written.body.fold(identity, identity))
      finally backend.close()
    }
    assertEquals(found._1, 403, found._2)
    assert(found._2.contains(""""outcome":"Refused""""), found._2)

  test("the command line's commands are listed over HTTP, the listing itself not among them"):
    val found = answers(Vector("commands"), trusted = Vector(loopback))
    assertEquals(found.map(_._1), Vector(200))
    val listing = found(0)._2
    assert(listing.contains(""""words":["version"]"""), listing)
    assert(listing.contains(""""words":["config","set"],"""), listing)
    assert(listing.contains(""""words":["bookmarks","rm"],"""), listing)
    assert(listing.contains(""""words":["ui","config"],"""), listing)
    assert(listing.contains(""""words":["jobs","pause"],"""), listing)
    assert(listing.contains(""""words":["jobs","resume"],"""), listing)
    assert(listing.contains(""""words":["jobs","cancel"],"""), listing)
    assert(listing.contains(""""words":["data","credits"],"""), listing)
    assert(listing.contains(""""words":["data","storage"],"""), listing)
    assert(!listing.contains(""""words":["commands"]"""), listing)

  test("a reader is listed the commands its permissions allow, and no other"):
    val found = answers(Vector("commands"), trusted = Vector(loopback), trustedAs = TestComposition.reader)
    assertEquals(found.map(_._1), Vector(200))
    val listing = found(0)._2
    assert(listing.contains(""""words":["config","get"],"""), listing)
    assert(listing.contains(""""permission":"settings.read""""), listing)
    assert(!listing.contains(""""words":["config","set"],"""), listing)
    assert(!listing.contains(""""words":["jobs","pause"],"""), listing)
    assert(!listing.contains(""""words":["jobs","resume"],"""), listing)
    assert(!listing.contains(""""words":["jobs","cancel"],"""), listing)
    assert(!listing.contains(""""permission":"settings.write""""), listing)

  test("About answers the build, the health, the job counts and the configuration file over HTTP"):
    val found = answers(Vector("about"), trusted = Vector(loopback))
    assertEquals(found.map(_._1), Vector(200))
    assertEquals(
      found(0)._2,
      """{"name":"Histmersion","build":{"version":"test","gitCommit":null,"commitDate":null,"dirty":false,""" +
        """"licence":"AGPL-3.0-or-later","sourceUrl":"https://github.com/histmersion/histmersion"},""" +
        """"health":{"status":"ok","db":"ok","schemaVersion":"116","converter":null,"warnings":[]},""" +
        """"jobs":{"queued":0,"running":0,"done":0,"failed":0,"paused":0,"cancelled":0},""" +
        """"counts":{"sources":0,"findings":0,"articles":0,"events":0,"places":0,"periods":0,"presets":0},""" +
        """"problems":[],"configFile":{"path":null,"loaded":false,"unknownKeys":[]},""" +
        """"storage":{"measuring":false,"measuredAt":"2026-12-05T10:15:30Z","tookMillis":0,"ageSeconds":0,""" +
        """"entries":[{"key":"database","label":"database (Postgres)","group":"database","path":null,"bytes":0,""" +
        """"files":null,"exists":true,"partial":false,"within":null,"detail":"histmersion_memory",""" +
        """"shrink":"histmersion maintenance vacuum; agents.keep-messages-days trims the agents' message traces",""" +
        """"volume":null,"host":"server"}],"tables":[],"volumes":[],""" +
        """"backups":{"count":0,"bytes":0,"newest":null,"keep":2},"lowFreeBytes":10000000000,"hints":[],""" +
        """"problems":[]},""" +
        """"acquireRecheck":{"closedWeek":0,"due":0,"enabled":true,"everyDays":7,"fetchedToday":0,""" +
        """"fetchedWeek":0,"job":null,"nextPass":null,"note":"it runs on the managers' tick, which is not running on this server",""" +
        """"perDay":40,"triedToday":0,"withDoi":0},""" +
        """"upstreams":[{"blockedUntil":null,"blockedWhy":null,"dailyTokens":900,"day":"2026-12-05","lookupTokens":0,""" +
        """"observedAt":null,"perMinute":20,"rateLimit":null,"rateRemaining":null,"searchDailyTokens":600,""" +
        """"searchTokens":0,"upstream":"core"}],"agentLease":null}"""
    )

  test("About's re-check block is master's empty one while the re-check is off"):
    val off = reference + "histmersion.acquire.recheck.enabled = false\n"
    val found = answers(Vector("about"), trusted = Vector(loopback), settings = off)
    assertEquals(found.map(_._1), Vector(200))
    assert(
      found(0)._2.contains(
        """"acquireRecheck":{"closedWeek":0,"due":0,"enabled":false,"everyDays":0,"fetchedToday":0,""" +
          """"fetchedWeek":0,"job":null,"nextPass":null,"note":null,"perDay":0,"triedToday":0,"withDoi":0}"""
      ),
      found(0)._2
    )

  test("the web page's configuration answers the bundled UI settings, no key needed from a trusted network"):
    val found = answers(Vector("config"), trusted = Vector(loopback))
    assertEquals(found.map(_._1), Vector(200))
    val body = found(0)._2
    assert(
      body.startsWith("""{"tiles":"https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png","tilesMaxZoom":12,"""),
      body
    )
    assert(body.contains(""""time":{"min":-12000,"max":2026,"defaultFrom":-3500,"defaultTo":-500}"""), body)
    assert(body.contains(""""keyRequired":false"""), body)
    assert(body.contains(""""mapStart":{"mode":"last","lat":37.0,"lon":30.0,"zoom":5.0,"label":"Anatolia"}"""), body)
    assert(
      body.endsWith(
        """"setupDue":true,"buildId":"0123456789abcdef0123456789abcdef",""" +
          """"baseMapSource":"online","mapLanguage":"el","agentsEnabled":false}"""
      ),
      body
    )

  test("every answer names the server's web build, so an open page of another build asks to reload"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val endpoints = composition.endpoints.toList
    val found = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        Vector("version", "nothing").map(path =>
          basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/$path").send(backend).header(BuildId.header)
        )
      finally backend.close()
    }
    assertEquals(found, Vector.fill(2)(Some("0123456789abcdef0123456789abcdef")))

  test("a settings write over HTTP changes the file and the page reads it back"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val endpoints = composition.endpoints.toList
    val found = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        val written = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/settings")
          .body(
            """{"changes":[{"key":"histmersion.server.port","value":"8001"}],"literalConsent":false,"reload":false}"""
          )
          .send(backend)
        val page = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/settings").send(backend)
        (written.code.code, written.body.fold(identity, identity), page.body.fold(identity, identity))
      finally backend.close()
    }
    assertEquals(found._1, 200, found._2)
    assert(found._2.contains(""""changed":["histmersion.server.port"]"""), found._2)
    assert(found._2.contains(""""created":true"""), found._2)
    assert(found._3.contains(""""value":"8001""""), found._3)

  test("a bookmark is added, listed and removed over HTTP; removed twice, it is not found"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val endpoints = composition.endpoints.toList
    val found = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        val added = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/bookmarks")
          .body("""{"target":{"kind":"source","id":"beckman2003"},"label":"Hittite"}""")
          .send(backend)
        val body = added.body.fold(identity, identity)
        val id = body.drop(body.indexOf("\"id\":\"") + 6).takeWhile(_ != '"')
        val listed = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/bookmarks?kind=source").send(backend)
        val removed = basicRequest.delete(uri"http://127.0.0.1:${binding.port}/api/bookmarks/$id").send(backend)
        val again = basicRequest.delete(uri"http://127.0.0.1:${binding.port}/api/bookmarks/$id").send(backend)
        Vector(added, listed, removed, again).map(answer => (answer.code.code, answer.body.fold(identity, identity)))
      finally backend.close()
    }
    assertEquals(found.map(_._1), Vector(200, 200, 200, 404), found.toString)
    assert(found(0)._2.contains(""""target":{"kind":"source","id":"beckman2003""""), found(0)._2)
    assert(found(0)._2.contains(""""title":"beckman2003","label":"Hittite""""), found(0)._2)
    assertEquals(found(1)._2, s"[${found(0)._2}]")
    assertEquals(found(2)._2, found(0)._2)
    assert(found(3)._2.startsWith("""{"outcome":"NotFound","problems":[{"group":"bookmark","case":"Missing""""))

  test("a note is added and shown over HTTP; an edit on an older read is a conflict"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val endpoints = composition.endpoints.toList
    val found = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        val added = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/notes")
          .body("""{"target":{"kind":"place","id":"troy"},"text":"compare with Korfmann"}""")
          .send(backend)
        val body = added.body.fold(identity, identity)
        val id = body.drop(body.indexOf("\"id\":\"") + 6).takeWhile(_ != '"')
        val shown = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/notes/$id").send(backend)
        val stale = basicRequest
          .patch(uri"http://127.0.0.1:${binding.port}/api/notes/$id")
          .body("""{"text":"later","ifUpdatedAt":"2000-01-01T00:00:00Z"}""")
          .send(backend)
        Vector(added, shown, stale).map(answer => (answer.code.code, answer.body.fold(identity, identity)))
      finally backend.close()
    }
    assertEquals(found.map(_._1), Vector(200, 200, 409), found.toString)
    assertEquals(found(1)._2, found(0)._2)
    assert(found(0)._2.contains(""""text":"compare with Korfmann","title":"troy""""), found(0)._2)
    assert(found(2)._2.startsWith("""{"outcome":"Conflict","problems":[{"group":"note","case":"Changed""""))

  test("a source is marked read and listed over HTTP; a place is unreadable, a period no item"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val found = Scope.supervisedWith(composition) {
      val server = NettySyncServer(composition.options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lendingWith(composition)(server.addEndpoints(composition.endpoints.toList).start())
      val backend = DefaultSyncBackend()
      try
        val read = basicRequest
          .put(uri"http://127.0.0.1:${binding.port}/api/reading")
          .body("""{"kind":"source","id":"beckman2003","read":true,"title":"Hittite Diplomatic Texts"}""")
          .send(backend)
        val listed = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/reading?show=read").send(backend)
        val unread = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/reading/unread").send(backend)
        val place = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/reading/opened")
          .body("""{"kind":"place","id":"troy"}""")
          .send(backend)
        val period = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/reading/opened")
          .body("""{"kind":"period","id":"lba"}""")
          .send(backend)
        Vector(read, listed, unread, place, period).map(answer =>
          (answer.code.code, answer.body.fold(identity, identity))
        )
      finally backend.close()
    }
    assertEquals(found.map(_._1), Vector(200, 200, 200, 400, 400), found.toString)
    assert(
      found(0)._2.startsWith(
        """{"kind":"source","id":"beckman2003","title":"Hittite Diplomatic Texts","read":true,"readAt":"""
      ),
      found(0)._2
    )
    assertEquals(found(1)._2, s"[${found(0)._2}]")
    assertEquals(found(2)._2, """{"rows":[],"total":0,"offset":0}""")
    assert(found(3)._2.startsWith("""{"outcome":"Usage","problems":[{"group":"reading","case":"Unreadable""""))
    assert(found(4)._2.contains(""""case":"NotAnItem""""), found(4)._2)

  test("a place is added over HTTP by a writer, refused to a reader, and an invalid body is the caller's mistake"):
    val body = """{"label":"Zzhttp","kind":"site","lon":35.5,"lat":39.2,"source":"hand"}"""
    def post(as: Roles.Name, requestBody: String): (Int, String) =
      val composition = TestComposition(reference, Vector(loopback), as).composition
      val options = composition.options
      val endpoints = composition.endpoints.toList
      Scope.supervised {
        val server = NettySyncServer(options).host("127.0.0.1").port(0)
        val binding = summon[Scope].lending(server.addEndpoints(endpoints).start())
        val backend = DefaultSyncBackend()
        try
          val answered = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/places")
            .body(requestBody)
            .send(backend)
          (answered.code.code, answered.body.fold(identity, identity))
        finally backend.close()
      }
    val added = post(TestComposition.owner, body)
    assertEquals(added._1, 200, added._2)
    assert(added._2.contains(""""id":"local_zzhttp""""), added._2)
    assert(added._2.contains(""""kind":"site""""), added._2)
    val refused = post(TestComposition.reader, body)
    assertEquals(refused._1, 403, refused._2)
    assert(refused._2.contains(""""outcome":"Refused""""), refused._2)
    val invalid =
      post(TestComposition.owner, """{"label":"Zzhttp","kind":"castle","lon":35.5,"lat":39.2,"source":"hand"}""")
    assertEquals(invalid._1, 400, invalid._2)
    assert(
      invalid._2.startsWith("""{"outcome":"Usage","problems":[{"group":"place","case":"UnknownKind""""),
      invalid._2
    )

  test("a request whose input does not decode is answered as the caller's mistake, as an Error"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    val probe = Operation.answering.get.in("api" / "probe").in(query[Int]("limit")).handleSuccess(_ => ())
    val options = composition.options
    val found = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0).addEndpoint(probe)
      val binding = summon[Scope].lending(server.start())
      val backend = DefaultSyncBackend()
      try
        val answer = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/probe?limit=many").send(backend)
        (answer.code.code, answer.body.fold(identity, identity))
      finally backend.close()
    }
    assertEquals(
      found,
      (
        400,
        """{"outcome":"Usage","problems":[{"group":"request","case":"Unreadable",""" +
          """"text":"'many' is not a limit"}]}"""
      )
    )

  test("a board is marked seen over HTTP as master's page marks it, the mark only moving forward"):
    def marked(trustedAs: Roles.Name, marks: Vector[(String, String)]): Vector[(Int, String)] =
      val composition = TestComposition(reference, Vector(loopback), trustedAs).composition
      Scope.supervisedWith(composition) {
        val server = NettySyncServer(composition.options).host("127.0.0.1").port(0)
        val binding = summon[Scope].lendingWith(composition)(server.addEndpoints(composition.endpoints.toList).start())
        val backend = DefaultSyncBackend()
        try
          marks.map { (path, sent) =>
            val segments = path.split('/').toSeq
            val answer =
              basicRequest.post(uri"http://127.0.0.1:${binding.port}/api/ui/seen/$segments").body(sent).send(backend)
            (answer.code.code, answer.body.fold(identity, identity))
          }
        finally backend.close()
      }
    val found = marked(
      TestComposition.owner,
      Vector(
        "tasks" -> "{}",
        "tasks" -> """{"at":"2000-01-01T00:00:00.000000Z"}""",
        "tasks" -> """{"at":"2026-12-06T08:00:00.000000Z"}""",
        "jobs" -> "{}",
        "tasks" -> """{"at":"yesterday"}""",
        "tasks/x" -> "{}"
      )
    )
    assertEquals(found.map(_._1), Vector(200, 200, 200, 400, 400, 404), found.toString)
    def boards(tasks: String): String =
      """{"boards":[{"key":"goals","count":null,"latest":null,"seen":null,"fresh":false},""" +
        s"""{"key":"tasks","count":0,"latest":null,"seen":"$tasks","fresh":false},""" +
        """{"key":"approvals","count":0,"latest":null,"seen":null,"fresh":false},""" +
        """{"key":"acquire","count":0,"latest":null,"seen":null,"fresh":false},""" +
        """{"key":"log","count":null,"latest":null,"seen":null,"fresh":false}]}"""
    assertEquals(found(0)._2, boards("2026-12-05T10:15:30Z"))
    assertEquals(found(1)._2, boards("2026-12-05T10:15:30Z"))
    assertEquals(found(2)._2, boards("2026-12-06T08:00:00Z"))
    assert(
      found(3)._2.startsWith(
        """{"outcome":"Usage","problems":[{"group":"seen","case":"UnknownBoard",""" +
          """"text":"unknown board 'jobs' — one of: goals, tasks, approvals, acquire, log""""
      ),
      found(3)._2
    )
    assert(found(4)._2.startsWith("""{"outcome":"Usage","problems":[{"group":"""), found(4)._2)
    val refused = marked(TestComposition.reader, Vector("tasks" -> "{}"))
    assertEquals(refused.map(_._1), Vector(403), refused.toString)

  test("a request from a network the settings do not let in is refused with the outcome and its problem"):
    val found = answers(Vector("version"), trusted = Vector.empty)
    assertEquals(found.map(_._1), Vector(403))
    assert(
      found(0)._2.startsWith("""{"outcome":"Refused","problems":[{"group":"access","case":"RefusedNetwork""""),
      found(0)._2
    )

  test("a request a proxy forwarded from a network no proxy-networks declares is refused"):
    val endpoints = TestComposition(reference, Vector(loopback), TestComposition.owner).composition.endpoints.toList
    val answer = Scope.supervised {
      val binding = summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        basicRequest
          .get(uri"http://127.0.0.1:${binding.port}/api/version")
          .header("X-Forwarded-For", "127.0.0.5")
          .send(backend)
      finally backend.close()
    }
    assertEquals(answer.code.code, 403)
    assert(
      answer.body.fold(identity, identity).contains(""""case":"UndeclaredProxy""""),
      answer.body.fold(identity, identity)
    )

  test("the basemap queues fetches, refuses removal while queued and reports missing tiles"):
    val found = Scope.supervised {
      val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
      val endpoints = composition.endpoints.toList
      val binding = summon[Scope].lending(
        NettySyncServer().host("127.0.0.1").port(0).addEndpoints(endpoints).start()
      )
      val backend = DefaultSyncBackend()
      try
        val host = uri"http://127.0.0.1:${binding.port}"
        val status = basicRequest.get(host.addPath("api", "basemap")).send(backend)
        val fetched =
          basicRequest.post(host.addPath("api", "basemap", "fetch").addParam("layer", "vector")).send(backend)
        val busy = basicRequest.delete(host.addPath("api", "basemap").addParam("layer", "vector")).send(backend)
        val drained = composition.basemapRunner.drain()
        assertEquals(drained, Right(()))
        Vector(
          status,
          fetched,
          busy,
          basicRequest.delete(host.addPath("api", "basemap").addParam("layer", "vector")).send(backend),
          basicRequest.get(host.addPath("api", "basemap", "nope", "0", "0", "0")).send(backend),
          basicRequest.get(host.addPath("api", "basemap", "vector", "0", "0", "0")).send(backend)
        ).map(answer => (answer.code.code, answer.body.fold(identity, identity)))
      finally backend.close()
    }
    assertEquals(found.map(_._1), Vector(200, 200, 409, 200, 404, 404))
    assert(found(0)._2.contains("\"available\":false"), found(0)._2)
    assert(found(0)._2.contains("\"dir\":\"Basemap\""), found(0)._2)
    assert(found(1)._2.contains("\"kind\":\"basemap-fetch\""), found(1)._2)
    assert(found(2)._2.contains("\"case\":\"Busy\""), found(2)._2)
    assert(found(3)._2.contains("\"removed\":[]"), found(3)._2)

  test("a reader may read the basemap's status but not fetch or remove it"):
    val endpoints = TestComposition(reference, Vector(loopback), TestComposition.reader).composition.endpoints.toList
    val found = Scope.supervised {
      val binding = summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        val host = uri"http://127.0.0.1:${binding.port}"
        Vector(
          basicRequest.get(host.addPath("api", "basemap")).send(backend),
          basicRequest.post(host.addPath("api", "basemap", "fetch").addParam("layer", "vector")).send(backend),
          basicRequest.delete(host.addPath("api", "basemap").addParam("layer", "vector")).send(backend)
        ).map(answer => (answer.code.code, answer.body.fold(identity, identity)))
      finally backend.close()
    }
    assertEquals(found.map(_._1), Vector(200, 403, 403))
