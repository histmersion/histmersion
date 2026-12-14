package com.histmersion
package server

import config.database.DatabaseConfig
import config.settings.Layers
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, MediaItem, Name, ReadService}
import util.database.{Database, Instance, Sql}
import util.identity.Ids

import scribe.Logger
import sttp.shared.Identity
import sttp.tapir.{endpoint, stringBody, stringToPath}
import sttp.tapir.server.interceptor.metrics.MetricsRequestInterceptor
import sttp.tapir.server.metrics.{EndpointMetric, Metric}

import java.security.SecureRandom
import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicLong

@main def mediaRestoredServer(arguments: String*): Unit =
  val name = arguments.toVector match
    case Vector(name) if name.length <= 63 && name.matches("[a-z][a-z0-9_]*_test") => name
    case _ => throw IllegalArgumentException("supply one lowercase test database name")
  val settings = Layers
    .of(
      LibraryOracleServer.bundled,
      Layers.UserFile.none,
      Map(
        "HISTMERSION_DB_URL" -> s"jdbc:postgresql://127.0.0.1:55473/$name",
        "HISTMERSION_DB_USER" -> "histmersion",
        "HISTMERSION_DB_PASS" -> ""
      )
    )
    .left
    .map(_.toString)
    .flatMap(layers => DatabaseConfig.settings(layers.resolved).left.map(_.toString))
    .fold(problem => throw IllegalStateException(problem), identity)
  val finished = CountDownLatch(1)
  val done = endpoint.post.in("_m7_media_done").serverLogicSuccess[Identity](_ => finished.countDown())
  val queries = AtomicLong(0L)
  val queryNanos = AtomicLong(0L)
  val services = AtomicLong(0L)
  val serviceNanos = AtomicLong(0L)
  val decodeNanos = AtomicLong(0L)
  val handledNanos = AtomicLong(0L)
  val responseNanos = AtomicLong(0L)
  val phases = Metric[Identity, Unit](
    (),
    (request, _, _) =>
      if request.pathSegments.toVector == HttpReadiness.path ||
        request.pathSegments.headOption.exists(_.startsWith("_m7_media_"))
      then EndpointMetric[Identity]()
      else
        val received = System.nanoTime()
        val decoded = AtomicLong(received)
        EndpointMetric[Identity]()
          .onEndpointRequest { _ =>
            val now = System.nanoTime()
            decoded.set(now)
            val _ = decodeNanos.addAndGet(now - received)
          }
          .onResponseHeaders { (_, _) =>
            val _ = handledNanos.addAndGet(System.nanoTime() - decoded.get())
          }
          .onResponseBody { (_, _) =>
            val _ = responseNanos.addAndGet(System.nanoTime() - received)
          }
  )
  val starts = ThreadLocal.withInitial[Long](() => 0L)
  val observer = new Sql.Observer:
    def enter(): Unit =
      val _ = queries.incrementAndGet()
      starts.set(System.nanoTime())
    def leave(): Unit =
      val _ = queryNanos.addAndGet(System.nanoTime() - starts.get())
      starts.remove()
  def timed[A](work: => A): A =
    val started = System.nanoTime()
    val _ = services.incrementAndGet()
    try work
    finally
      val _ = serviceNanos.addAndGet(System.nanoTime() - started)
  def observe(reads: ReadService): ReadService = new ReadService:
    def figures(source: Asset.Source): Either[Problems, Vector[Asset.Description]] = timed(reads.figures(source))
    def detail(source: Asset.Source, name: Name): Either[Problems, Asset.Description] = timed(
      reads.detail(source, name)
    )
    def list(query: MediaItem.Query, paging: Paging): Either[Problems, Paging.Paged[MediaItem]] = timed(
      reads.list(query, paging)
    )
    def show(uid: Id[Asset]): Either[Problems, MediaItem] = timed(reads.show(uid))
    def facets: Either[Problems, MediaItem.Facets] = timed(reads.facets)
    def geo(query: MediaItem.GeoQuery, limit: Paging.Size): Either[Problems, Vector[MediaItem.Geo]] = timed(
      reads.geo(query, limit)
    )
  val metrics = endpoint.get
    .in("_m7_media_metrics")
    .out(stringBody)
    .serverLogicSuccess[Identity](_ =>
      s"${queries.get()},${queryNanos.get()},${services.get()},${serviceNanos.get()},${decodeNanos.get()},${handledNanos.get()},${responseNanos.get()}"
    )
  val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC)
  Database
    .open(settings, Instance.Holder("media-restored-comparison"), observer) { database =>
      val _ = database.migrate().fold(problems => throw IllegalStateException(problems.toString), identity)
      MediaOracleServer.served(
        database,
        clock = clock,
        ids = Some(Ids(clock, SecureRandom())),
        extra = Vector(done, metrics),
        observe = Some(observe),
        interceptors = Vector(MetricsRequestInterceptor[Identity](List(phases), Vector.empty))
      ) { (_, port) =>
        require(queries.get() == 0L && services.get() == 0L, "HTTP readiness performed a database or media read")
        Logger.root.info(s"M7_MEDIA_PID ${ProcessHandle.current().pid()}")
        Logger.root.info(s"M7_MEDIA_PORT $port")
        require(finished.await(15, TimeUnit.MINUTES), "the isolated media server exceeded fifteen minutes")
      }
    }
    .fold(problems => throw IllegalStateException(problems.toString), identity)
