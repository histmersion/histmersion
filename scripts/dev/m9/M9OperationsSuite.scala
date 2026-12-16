package com.histmersion
package server.agents

import config.*
import server.{Composition, OfflineConverter}
import util.database.Migrate
import util.json.RawJson
import util.storage.{Resources, Stores}
import util.system.JvmHome

import db.{DbSuite, TestDb}
import hearth.kindlings.optics.syntax.*
import org.ekrich.config.ConfigFactory

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.file.{Files, Path}

final class M9OperationsSuite extends DbSuite with M9Fixture:
  override val munitTimeout = scala.concurrent.duration.Duration(180, "s")

  private given Stores = Stores.disk
  private given Resources = Resources.classpath(getClass.getClassLoader)
  private given java.time.Clock = java.time.Clock.systemUTC()
  private given JvmHome = JvmHome(Path.of("target/test-home").toAbsolutePath)

  test("goal, worklist and scratch operations with refusals and complete state"):
    ox.supervised(captureOperations())

  private def captureOperations()(using ox.Ox): Unit =
    val url = TestDb.url.getOrElse(fail("M9 operation capture requires its test database"))
    M9Capture.guard(url)
    val base = AppConfig.load(ConfigFactory.empty)
    val directory = Files.createDirectories(Path.of("target/m9-operations"))
    val cfg = base
      .modify(_.db)
      .setTo(base.db.modify(_.url).setTo(DbConfig.Url(url)))
      .modify(_.agents)
      .setTo(base.agents.modify(_.enabled).setTo(AgentsConfig.Enabled(false)))
      .modify(_.init)
      .setTo(base.init.modify(_.auto).setTo(InitConfig.Auto(false)))
      .modify(_.runtime)
      .setTo(base.runtime.modify(_.dataDir).setTo(RuntimeConfig.DataDir(directory.resolve("data").toString)))
      .modify(_.bundles)
      .setTo(base.bundles.modify(_.dir).setTo(BundlesConfig.Dir(directory.resolve("bundles").toString)))
      .modify(_.backups)
      .setTo(base.backups.modify(_.dir).setTo(BackupsConfig.Dir(directory.resolve("backups").toString)))
      .modify(_.basemap)
      .setTo(base.basemap.modify(_.dir).setTo(BasemapConfig.Dir(directory.resolve("basemap").toString)))
    val ds = testPool(cfg.db)
    Migrate.run(ds)
    M9Capture.checkpoint("before", ds)
    val server =
      Composition.server(cfg, ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0), OfflineConverter()).start()
    val http = HttpClient.newHttpClient()
    try
      def request(method: String, path: String, body: String, status: Int): String =
        M9Capture.checkpoint("operation-before", ds)
        val builder = HttpRequest
          .newBuilder(URI.create(s"http://127.0.0.1:${server.port}$path"))
          .header("content-type", "application/json")
        val response = http.send(
          builder.method(method, HttpRequest.BodyPublishers.ofString(body)).build(),
          HttpResponse.BodyHandlers.ofString()
        )
        M9Capture.operation(method, path, body, response.statusCode(), response.body())
        M9Capture.checkpoint("operation-after", ds)
        assertEquals(response.statusCode(), status, response.body())
        response.body()

      request("GET", "/api/goals/zzm9_capture", "", 404)
      request("PUT", "/api/goals/zzm9_capture", """{"title":"Capture goal"}""", 200)
      request("GET", "/api/goals/zzm9_capture", "", 200)
      request("PATCH", "/api/goals/zzm9_capture", """{"notes":"A deterministic fixture."}""", 200)
      request("PUT", "/api/goals/zzm9_bad", """{"title":"Bad period","periodStart":20,"periodEnd":10}""", 400)
      request("GET", "/api/goals/zzm9_bad", "", 404)
      request("PUT", "/api/goals/zzm9_bad", """{"title":"Unknown input","unexpected":true}""", 400)
      val task = request("POST", "/api/queue/tasks", """{"text":"Fixture task","goal":"zzm9_capture"}""", 200)
      val id = RawJson
        .parse(task)
        .toOption
        .flatMap(_.asObject.flatMap(_("id")))
        .flatMap(_.asNumber.flatMap(_.toInt))
        .getOrElse(fail("queue item has no id"))
      request("GET", "/api/queue/tasks", "", 200)
      request("PATCH", s"/api/queue/items/$id", """{"status":"done"}""", 200)
      request("PATCH", s"/api/queue/items/$id", """{"status":"invalid"}""", 400)
      request("DELETE", s"/api/queue/items/$id", "", 200)
      request("DELETE", s"/api/queue/items/$id", "", 404)
      request("GET", "/api/agent-state/zzm9_capture", "", 404)
      request("PUT", "/api/agent-state/zzm9_invalid", """{"value":"fixture value"}""", 500)
      request("GET", "/api/agent-state/zzm9_invalid", "", 404)
      request("PUT", "/api/agent-state/zzm9_capture", """{"value":"{\"count\":1}"}""", 200)
      request("GET", "/api/agent-state/zzm9_capture", "", 200)
      request("PUT", "/api/agent-state/zzm9_capture", """{"value":false}""", 400)
      request("DELETE", "/api/agent-state/zzm9_capture", "", 200)
      request("GET", "/api/agent-state/zzm9_capture", "", 404)
      request("DELETE", "/api/goals/zzm9_capture", "", 200)
      request("GET", "/api/goals/zzm9_capture", "", 404)
      M9Capture.checkpoint("after", ds)
    finally server.stop()
