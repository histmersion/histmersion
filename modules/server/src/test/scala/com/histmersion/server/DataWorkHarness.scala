package com.histmersion
package server

import config.catalogue.PlacesConfig
import config.settings.Layers
import kernel.boundary.text.Show.shown
import server.data.InstalledStores
import util.data.backup.{Backup, Restore}
import util.data.storage.StorageReports
import util.database.{Database, DatabaseSettings}
import util.identity.Ids
import util.log.{JournalFiles, LogInbox, LogService, LogWriter, PostgresLogRepository, Tracing}
import util.runtime.{Live, Response, Scope}
import util.storage.{Content, Files, Key, Location, Root}

import munit.Assertions.fail
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{HeaderNames, Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration}
import java.util.Random

object DataWorkHarness:
  final case class Layout(root: Root):
    def backups: Root = root / Key("work-backups")
    def originals: Root = root / Key("work-spool")
    def acquire: Root = root / Key("work-acquire")
    def bundles: Root = root / Key("work-bundles")
    def data: Root = root / Key("work-data")
    def basemap: Root = root / Key("work-basemap")
    def cache: Root = root / Key("cache")
    def home: Root = root / Key("home")
    def environment: Map[String, String] = Map("HOME" -> home.shown, "XDG_CACHE_HOME" -> cache.shown)

  def stores(layout: Layout): Vector[StorageReports.Target] =
    val places = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .left
      .map(_.toString)
      .flatMap(layers => PlacesConfig.settings(layers.resolved).left.map(_.toString))
      .fold(problem => fail(problem), identity)
    val gazetteer = GazetteerMounts
      .roots(layout.environment, userHome = layout.home.shown, dataDir = layout.data.shown, places)
      .fold(problems => fail(problems.toString), identity)
    InstalledStores.served(
      InstalledStores.Served(
        backups = layout.backups,
        originals = layout.originals,
        spool = layout.acquire,
        bundles = layout.bundles,
        basemap = layout.basemap,
        logs = layout.data / Key("logs"),
        corpus = None,
        roots = InstalledStores.Roots(data = layout.data, bundle = None, agents = Root(""), codex = Root("")),
        gazetteer = gazetteer.targets(layout.data)
      )
    )

  def discovery(layout: Layout): StorageReports.Discovery =
    StorageReports.Discovery(
      caches = Some(layout.cache / Key("histmersion")),
      data = Some(layout.data)
    )

  def backups(layout: Layout, database: DatabaseSettings, clock: Clock): BackupWiring^ =
    BackupWiring.live(
      BackupWiring.Settings(
        Live.fixed(
          Backup.Settings(
            directory = layout.backups,
            tools = Root(""),
            timeout = Duration.ofSeconds(60),
            waitForRequest = Duration.ofSeconds(25),
            keep = Backup.Keep(2),
            drain = Duration.ofSeconds(1),
            restore = Restore.Settings(timeout = Duration.ofSeconds(600), jobs = Restore.Jobs(2))
          )
        ),
        Live.fixed(BackupWiring.Chunks(Files.Count(65536L), Response.ChunkSize(65536)))
      ),
      database,
      PostgresFixture.searchPath,
      clock
    )

  def log(layout: Layout, database: Database, clock: Clock): ServerLog =
    val recording = TestComposition.recording
    val structured = Files
      .mount(Location.Logs, layout.data / Key("logs/structured"))
      .fold(problems => fail(problems.toString), identity)
    val ids = Ids(clock, Random(41))
    val journal = JournalFiles(structured)
    val service = LogService(database.transactor, PostgresLogRepository(), journal, clock, ids)
    val inbox = LogInbox(recording, clock, ids)
    ServerLog(
      service,
      LogWriter(inbox, service, journal, recording, clock),
      inbox,
      Tracing(ids),
      recording,
      clock,
      TestComposition.logPages
    )

  final case class Exchange(path: String, status: Int, body: Vector[Byte]):
    def text: String = String(body.toArray, UTF_8)

  def asked(composition: Composition^, paths: Vector[String]): Vector[Exchange] =
    sent(composition, paths.map(Method.GET -> _))

  trait Tick:
    def apply(): Unit

  object Tick:
    def still: Tick = () => ()

  final case class Call(method: Method, path: String, body: Option[Call.Body], accept: Option[String] = None)

  object Call:
    final case class Body(bytes: Vector[Byte], contentType: String)

    def plain(method: Method, path: String): Call = Call(method, path, None)
    def tool(body: String): Call =
      Call(
        Method.POST,
        "/mcp",
        Some(Body(body.getBytes(UTF_8).toVector, "application/json")),
        Some("application/json, text/event-stream")
      )
    def json(method: Method, path: String, body: String): Call =
      Call(method, path, Some(Body(body.getBytes(UTF_8).toVector, "application/json")))
    def bytes(method: Method, path: String, body: Vector[Byte]): Call =
      Call(method, path, Some(Body(body, "application/octet-stream")))

  def sent(composition: Composition^, requests: Vector[(Method, String)]): Vector[Exchange] =
    called(composition, requests.map((method, path) => Call.plain(method, path)))

  def called(composition: Composition^, requests: Vector[Call], tick: Tick = Tick.still): Vector[Exchange] =
    Scope.supervisedWith(composition) {
      val _ = Scope.fork(composition.backups.jobs.run())
      val endpoints = composition.served(using Response.Transport.within(summon[Scope]))
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options)
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(endpoints.toList)
          .start()
      )
      val client: SyncBackend = DefaultSyncBackend()
      try
        val exchanges = requests.map { call =>
          tick()
          val _ = composition.log.writer.round()
          exchanged(client, binding.port, call)
        }
        val _ = composition.log.writer.round()
        exchanges
      finally client.close()
    }

  def ownerKey: String = "zq-data-work-owner-key"

  private def exchanged(client: SyncBackend, port: Int, call: Call, keyed: Boolean = false): Exchange =
    val unkeyed = basicRequest
      .method(call.method, Uri.unsafeParse(s"http://127.0.0.1:${port.toString}${call.path}"))
      .response(asByteArrayAlways)
    val addressed = if keyed then unkeyed.header(HeaderNames.Authorization, s"Bearer $ownerKey") else unkeyed
    val request = call.accept.fold(addressed)(accepted => addressed.header("Accept", accepted))
    val answer = call.body.fold(request.send(client))(body =>
      request.body(body.bytes.toArray).contentType(body.contentType).send(client)
    )
    Exchange(call.path, answer.code.code, answer.body.toVector)

  trait Conversation:
    def apply(send: Call => Exchange): Unit

  final case class Installed(context: SystemContext^, root: String)

  final case class Served(at: Key, layout: Layout, system: Layout)

  def configured(
      files: Files^,
      served: Served,
      database: DatabaseSettings,
      settings: Vector[String],
      clock: Clock
  ): SystemContext^ =
    val layout = served.layout
    val lines = Vector(
      s"""db.url = "${database.url.shown}"""",
      s"""runtime.data-dir = "${layout.data.shown}"""",
      s"""converter.spool-dir = "${layout.originals.shown}"""",
      s"""acquire.spool-dir = "${layout.acquire.shown}"""",
      s"""backups.dir = "${layout.backups.shown}"""",
      s"""bundles.dir = "${layout.bundles.shown}"""",
      s"""basemap.dir = "${layout.basemap.shown}"""",
      "init.auto = false"
    ) ++ settings
    val _ = files
      .write(
        served.at / Key("config/histmersion/histmersion.conf"),
        Content.utf8(lines.map(line => s"  $line\n").mkString("histmersion {\n", "", "}\n"))
      )
      .fold(problems => fail(problems.toString), identity)
    SystemContext(
      environment = Map(
        "XDG_CONFIG_HOME" -> files.path(served.at / Key("config")).shown,
        "HISTMERSION_PORT" -> "0",
        "HISTMERSION_API_KEY" -> ownerKey,
        "HISTMERSION_DB_USER" -> database.login.shown,
        "HISTMERSION_DB_PASS" -> "",
        "HISTMERSION_CONVERTER_URL" -> "http://127.0.0.1:9"
      ) ++ served.system.environment ++ PostgresFixture.searchPath.map("PATH" -> _),
      userHome = served.system.home.shown,
      temporary = (served.system.root / Key("tmp")).shown,
      platform = SystemContext.Platform.Other,
      clock = clock,
      volumes = TestComposition.volumes
    )

  def installed(scratch: Files^, database: DatabaseSettings, settings: Vector[String], clock: Clock): Installed^ =
    def written(key: Key, text: String): Unit =
      val _ = scratch.write(key, Content.utf8(text)).fold(problems => fail(problems.toString), identity)
    written(Key("home/.keep"), "")
    written(Key("tmp/.keep"), "")
    val root = scratch.path(Key("run")).shown
    val lines = Vector(
      s"""db.url = "${database.url.shown}"""",
      s"""runtime.data-dir = "$root/data"""",
      s"""converter.spool-dir = "$root/spool"""",
      s"""acquire.spool-dir = "$root/acquire-spool"""",
      s"""backups.dir = "$root/backups"""",
      s"""bundles.dir = "$root/bundles"""",
      s"""basemap.dir = "$root/basemap"""",
      s"""agents.runtimes.dir = "$root/data/agents""""
    ) ++ settings
    written(
      Key("run/config/histmersion.conf"),
      lines.map(line => s"  $line\n").mkString("# the oracle's settings\nhistmersion {\n", "", "}\n")
    )
    Installed(
      SystemContext(
        environment = Map(
          "HISTMERSION_CONFIG" -> s"$root/config/histmersion.conf",
          "HISTMERSION_PORT" -> "0",
          "HISTMERSION_API_KEY" -> ownerKey,
          "HISTMERSION_DB_USER" -> database.login.shown,
          "HISTMERSION_DB_PASS" -> "",
          "HISTMERSION_CONVERTER_URL" -> "http://127.0.0.1:9",
          "XDG_CACHE_HOME" -> scratch.path(Key("cache")).shown,
          "XDG_DATA_HOME" -> scratch.path(Key("share")).shown
        ) ++ PostgresFixture.searchPath.map("PATH" -> _),
        userHome = scratch.path(Key("home")).shown,
        temporary = scratch.path(Key("tmp")).shown,
        platform = SystemContext.Platform.Other,
        clock = clock,
        volumes = TestComposition.volumes
      ),
      root
    )

  def production(context: SystemContext^, conversation: Conversation): ServerExit =
    Serving.serve(
      context,
      Serving.Bundled.read(classOf[Composition].getClassLoader),
      (_, port, _) =>
        val client: SyncBackend = DefaultSyncBackend()
        try
          conversation(call => exchanged(client, port, call, keyed = true))
          ServerExit.Stopped
        finally client.close()
    )
