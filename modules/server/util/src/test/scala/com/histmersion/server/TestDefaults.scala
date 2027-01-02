package com.histmersion
package server

import api.kernel.BuildId
import config.settings.Layers
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.registry.Mcp
import util.basemap.{
  Basemap,
  BasemapService,
  HttpBasemapFetch,
  PmTiles,
  RasterTerrainSampler,
  StorageBasemapStore,
  TerrainSampler
}
import util.database.SharedState
import util.http.{Http, HttpProblem, Response, Url}
import util.identity.{Ids, Origin}
import util.log.{JournalFiles, LogInbox, LogService, LogWriter, Query, Recording, Retention, Tracing}
import util.nonempty.NonEmptyVector
import util.plugins.Grants
import util.settings.{Access, Roles}
import util.storage.{Files, Location, Root}
import util.storage.inspection.{Inspector, Measurement}

import munit.Assertions
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.netty.NettyConfig

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.TimeUnit

import scala.concurrent.duration.FiniteDuration

trait TestDefaults:
  def bundled: String =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    try String(stream.readAllBytes(), UTF_8)
    finally stream.close()

  def offline: Http = Http.scripted(request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))))

  def mcpLimits: Mcp.Limits = Mcp.Limits(Mcp.ResultMaxChars(100000), Mcp.ArgumentsMaxChars(67108864))

  def basemapSite: BasemapService.Site = BasemapService.Site(
    dir = Basemap.Status.Dir("Basemap"),
    bbox = Basemap.Status.Bbox("world"),
    fetchCommand = Basemap.Status.FetchCommand("histmersion basemap fetch"),
    mapMaxZoom = Basemap.Status.MapMaxZoom(16),
    tileCacheSeconds = BasemapService.TileCacheSeconds(86400),
    language = Basemap.Language("el"),
    sources = Vector(
      BasemapService.LayerSource(
        Basemap.Layer.Vector,
        Url("https://pmtiles.test/vector.pmtiles"),
        Basemap.Text("test attribution")
      )
    )
  )

  def basemap: BasemapService =
    BasemapService(
      StorageBasemapStore.inMemory,
      HttpBasemapFetch(
        offline,
        Grants.none,
        Response.Largest(1024L),
        Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        PmTiles.ByteCount(1024L)
      ),
      basemapSite,
      terrainSampler
    )

  def terrainSampler: TerrainSampler = RasterTerrainSampler(
    TerrainSampler.Limits(
      bytes = TerrainSampler.Bytes(1048576L),
      pixels = TerrainSampler.Pixels(1048576),
      decoded = TerrainSampler.Decoded(8),
      rendered = TerrainSampler.Rendered(96),
      maximumDepth = TerrainSampler.Depth(6)
    )
  )

  def owner: Roles.Name = Roles.Name("owner")
  def reader: Roles.Name = Roles.Name("reader")
  def researcher: Roles.Name = Roles.Name("researcher")

  def build: BuildId = BuildId("0123456789abcdef0123456789abcdef")

  def tiles: WebPage.TileOrigins = WebPage.TileOrigins.of("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png")

  def netty: NettyConfig =
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .map { layers =>
        val requestTimeout = FiniteDuration(
          layers.resolved.getLong("histmersion.server.request-timeout-seconds"),
          TimeUnit.SECONDS
        )
        NettyConfig.default
          .eventLoopConfig(NettyConfig.EventLoopConfig.nio)
          .requestTimeout(requestTimeout)
          .idleTimeout(requestTimeout)
      }
      .fold(problems => Assertions.fail(problems.toString), identity)

  def sessions: SessionKey =
    new SessionKey(
      SessionKey.Material.of("a test's session secret"),
      () => SessionKey.Material.of("a nonce"),
      clock,
      SessionKey.Lifetime(168L)
    )

  def authentication(access: Access, trusted: Vector[Access.Network]): ServerAuthentication =
    val keyed = ServerAuthentication(access, sessions)
    if trusted.isEmpty then keyed else TestDefaults.TrustedAsKeyed(keyed)

  def roles: Map[Roles.Name, Vector[Roles.Permission]] = Map(
    owner -> Vector(Roles.Permission.every),
    reader -> Vector(
      Roles.Permission("instance.read"),
      Roles.Permission("settings.read"),
      Roles.Permission("catalogue.read")
    ),
    researcher -> Vector(Roles.Permission("research.read"), Roles.Permission("library.read")),
    Roles.anonymousRole -> Vector(Roles.Permission("instance.read"))
  )

  def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC)

  def volumes: Inspector.Volumes = Inspector.Volumes.fixed(
    Measurement.Volume(
      Measurement.Volume.Id("fixture-disk"),
      Measurement.Bytes(1000000000000L),
      Measurement.Bytes(100000000000L)
    )
  )

  def runTokenSeed: Long = 31L

  def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))

  def recording: Recording =
    Recording(
      dir = Root("logs"),
      retention =
        Retention(ordinary = Retention.Days(30), problems = Retention.Days(90), largest = Retention.Bytes(1073741824L)),
      queue = Recording.Queue(1000),
      batch = Recording.Batch(500),
      flush = Recording.Flush(200),
      backlog = Recording.Backlog(1000),
      pruneEvery = Retention.Minutes(60),
      counted = Recording.Counted("/api/health")
    )

  def log: ServerLog =
    val ids = Ids(clock, Random(37))
    val journal = JournalFiles(Files.inMemory(Location.Logs))
    val service = LogService.InMemory(SharedState(LogService.State.empty), journal, clock, ids)
    val inbox = LogInbox(recording, clock, ids)
    ServerLog(
      service,
      LogWriter(inbox, service, journal, recording, clock),
      inbox,
      Tracing(ids),
      recording,
      clock,
      logPages
    )

  def logPages: Query.Limits = Query.Limits(standard = Query.Limit(100), most = Query.Limit(1000))

object TestDefaults extends TestDefaults:
  final private class TrustedAsKeyed(real: ServerAuthentication) extends ServerAuthentication:
    def principal(request: ServerRequest): Either[Problems, Principal] =
      real.principal(request).map {
        case Principal.Anonymous => Principal.Local
        case known @ (Principal.Local | Principal.Delegated | Principal.Person(_) | Principal.System(_)) => known
      }
    def reached(request: ServerRequest): Either[Problems, Unit] = real.reached(request)
    def opening(request: ServerRequest): ServerAuthentication.Opening = real.opening(request)
    def keyed(request: ServerRequest): Either[Problems, ServerAuthentication.Opened] = real.keyed(request)
