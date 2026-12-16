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
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicLong

import scala.jdk.CollectionConverters.*

@main def mediaRestoredServer(arguments: String*): Unit =
  val (name, profiling) = arguments.toVector match
    case Vector(name) if name.length <= 63 && name.matches("[a-z][a-z0-9_]*_test")            => (name, false)
    case Vector(name, "profile") if name.length <= 63 && name.matches("[a-z][a-z0-9_]*_test") => (name, true)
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
  val sites = ThreadLocal.withInitial[String](() => "unknown")
  final class Sample:
    val count = AtomicLong(0L)
    val total = AtomicLong(0L)
    val maximum = AtomicLong(0L)
  val samples = ConcurrentHashMap[String, Sample]()
  val observer = new Sql.Observer:
    def enter(): Unit =
      val _ = queries.incrementAndGet()
      starts.set(System.nanoTime())
      if profiling then
        val frame =
          Thread.currentThread().getStackTrace.iterator.find(_.getClassName.startsWith("com.histmersion.domain."))
        sites.set(
          frame.fold("unknown")(frame => s"${frame.getClassName}.${frame.getMethodName}:${frame.getLineNumber}")
        )
    def leave(): Unit =
      val elapsed = System.nanoTime() - starts.get()
      val _ = queryNanos.addAndGet(elapsed)
      if profiling then
        val sample = samples.computeIfAbsent(sites.get(), _ => Sample())
        val _ = sample.count.incrementAndGet()
        val _ = sample.total.addAndGet(elapsed)
        val _ = sample.maximum.accumulateAndGet(elapsed, (a, b) => a.max(b))
        sites.remove()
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
  val queriesBySite = endpoint.get
    .in("_m7_media_queries")
    .out(stringBody)
    .serverLogicSuccess[Identity](_ =>
      samples
        .entrySet()
        .asScala
        .toVector
        .sortBy(_.getKey)
        .map { entry =>
          val sample = entry.getValue
          s"${entry.getKey}\t${sample.count.get()}\t${sample.total.get()}\t${sample.maximum.get()}"
        }
        .mkString("\n")
    )
  val databaseIdentity = endpoint.get.in("_m7_media_database").out(stringBody).serverLogicSuccess[Identity](_ => name)
  Database
    .open(settings, Instance.Holder("media-restored-comparison"), observer) { database =>
      val _ = database.migrate().fold(problems => throw IllegalStateException(problems.toString), identity)
      database.queryAccess { access =>
        database
          .holding {
            database.exclusively(Duration.ZERO)(database.restored(access)).flatten
          }
          .flatten
          .fold(problems => throw IllegalStateException(problems.toString), _ => ())
      }
      MediaOracleServer.served(
        database,
        clock = clock,
        ids = Some(Ids(clock, SecureRandom())),
        extra = Vector(done, metrics, queriesBySite, databaseIdentity),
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
