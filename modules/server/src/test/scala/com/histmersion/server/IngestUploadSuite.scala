package com.histmersion
package server

import domain.library.citations.{Articles, CitationService, PostgresEdgeRepository}
import domain.library.findings.{FindingService, PostgresFindingRepository}
import domain.library.ingest.StoredOriginals
import util.database.{Instance, TestDatabase}
import util.http.Status
import util.http.fixtures.EndlessUpload
import util.identity.Ids
import util.jobs.{Job, JobService, PostgresJobRepository}
import util.runtime.Scope
import util.settings.Access
import util.storage.{Files, Key, Location}

import io.netty.buffer.Unpooled
import io.netty.handler.codec.http.{DefaultHttpContent, HttpContent}
import munit.FunSuite
import org.playframework.netty.http.{DefaultStreamedHttpRequest, StreamedHttpRequest}
import org.reactivestreams.{Publisher, Subscriber, Subscription}
import org.scalacheck.{Gen, Prop, Test}
import sttp.capabilities.StreamMaxLengthExceededException
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.Uri
import sttp.shared.Identity
import sttp.tapir.server.interceptor.RequestInterceptor
import sttp.tapir.server.netty.{NettyConfig, NettyServerRequest}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.US_ASCII
import java.util.Random
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}

import scala.caps.SharedCapability
import scala.concurrent.duration.{Duration, DurationInt}

final class IngestUploadSuite extends FunSuite:
  override val munitTimeout: Duration = 180.seconds

  final private class Site(val composition: Composition^, val files: Files) extends SharedCapability

  private val bufferBytes = 8192
  private val boundary = "histmersion-endless-boundary"
  private val prefix =
    s"--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"paper.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n"
  private val suffix = s"\r\n--$boundary--\r\n"

  private def value[A](result: Either[?, A]): A = result.fold(problems => fail(problems.toString), identity)

  final private case class ObservedBody(
      read: Long,
      cancelled: Int,
      errors: Int,
      completed: Int,
      references: Vector[Int]
  ) derives CanEqual

  private def probe(limit: Composition.BodyLimit, sizes: Vector[Int], cancel: Boolean = false): ObservedBody =
    val read = AtomicLong(0L)
    val cancelled = AtomicInteger(0)
    val errors = AtomicInteger(0)
    val completed = AtomicInteger(0)
    val chunks = sizes.map(size => DefaultHttpContent(Unpooled.buffer(size.max(1)).writeZero(size)))
    val source = new Publisher[HttpContent]:
      def subscribe(target: Subscriber[? >: HttpContent]): Unit =
        target.onSubscribe(new Subscription:
          def request(count: Long): Unit =
            val _ = count
          def cancel(): Unit =
            val _ = cancelled.incrementAndGet())
        chunks.foreach(target.onNext)
        target.onComplete()
    Composition.BodyLimit
      .stream(limit, source)
      .subscribe(new Subscriber[HttpContent]:
        def onSubscribe(subscription: Subscription): Unit =
          if cancel then subscription.cancel() else subscription.request(Long.MaxValue)
        def onNext(content: HttpContent): Unit =
          val _ = read.addAndGet(content.content().readableBytes().toLong)
          val _ = content.release()
        def onError(error: Throwable): Unit = error match
          case _: StreamMaxLengthExceededException =>
            val _ = errors.incrementAndGet()
          case _ => fail(error.toString)
        def onComplete(): Unit =
          val _ = completed.incrementAndGet())
    ObservedBody(
      read.get(),
      cancelled = cancelled.get(),
      errors = errors.get(),
      completed = completed.get(),
      chunks.map(_.refCnt())
    )

  test("the transport forwards empty and exact-sized bodies and releases their buffers"):
    assertEquals(
      probe(Composition.BodyLimit(0L), Vector.empty),
      ObservedBody(0L, cancelled = 0, errors = 0, completed = 1, Vector.empty)
    )
    Vector(Composition.BodyLimit(5L), Composition.BodyLimit(Long.MaxValue)).foreach { limit =>
      assertEquals(
        probe(limit, Vector(0, 2, 3)),
        ObservedBody(5L, cancelled = 0, errors = 0, completed = 1, Vector(0, 0, 0))
      )
    }

  test("the first excess buffer cancels once, refuses once and releases queued buffers"):
    assertEquals(
      probe(Composition.BodyLimit(5L), Vector(3, 4, 8)),
      ObservedBody(3L, cancelled = 1, errors = 1, completed = 0, Vector(0, 0, 0))
    )

  test("consumer cancellation releases in-flight buffers without another terminal signal"):
    assertEquals(
      probe(Composition.BodyLimit(5L), Vector(2, 3), cancel = true),
      ObservedBody(0L, cancelled = 1, errors = 0, completed = 0, Vector(0, 0))
    )

  test("upstream demand stays at one chunk without recursive synchronous delivery"):
    val depth = AtomicInteger(0)
    val deepest = AtomicInteger(0)
    val emitted = AtomicInteger(0)
    val read = AtomicInteger(0)
    val completed = AtomicInteger(0)
    val source = new Publisher[HttpContent]:
      def subscribe(target: Subscriber[? >: HttpContent]): Unit =
        target.onSubscribe(new Subscription:
          def request(count: Long): Unit =
            assertEquals(count, 1L)
            val entered = depth.incrementAndGet()
            val _ = deepest.updateAndGet(_.max(entered))
            try
              val next = emitted.incrementAndGet()
              target.onNext(DefaultHttpContent(Unpooled.buffer(1).writeZero(1)))
              if next == 1024 then target.onComplete()
            finally
              val _ = depth.decrementAndGet()
          def cancel(): Unit = fail("an exact-sized stream was cancelled"))
    Composition.BodyLimit
      .stream(Composition.BodyLimit(1024L), source)
      .subscribe(new Subscriber[HttpContent]:
        def onSubscribe(subscription: Subscription): Unit = subscription.request(Long.MaxValue)
        def onNext(content: HttpContent): Unit =
          val _ = read.addAndGet(content.content().readableBytes())
          val _ = content.release()
        def onError(error: Throwable): Unit = fail(error.toString)
        def onComplete(): Unit =
          val _ = completed.incrementAndGet())
    assertEquals(read.get(), 1024)
    assertEquals(completed.get(), 1)
    assertEquals(deepest.get(), 1)

  private def metered(read: AtomicLong): RequestInterceptor[Identity] =
    RequestInterceptor.transformServerRequest[Identity] { request =>
      request match
        case netty: NettyServerRequest =>
          netty.req match
            case body: StreamedHttpRequest =>
              val publisher = new Publisher[HttpContent]:
                def subscribe(subscriber: Subscriber[? >: HttpContent]): Unit =
                  body.subscribe(new Subscriber[HttpContent]:
                    def onSubscribe(subscription: Subscription): Unit = subscriber.onSubscribe(subscription)
                    def onNext(content: HttpContent): Unit =
                      val _ = read.addAndGet(content.content().readableBytes().toLong)
                      subscriber.onNext(content)
                    def onError(error: Throwable): Unit = subscriber.onError(error)
                    def onComplete(): Unit = subscriber.onComplete())
              val measured = DefaultStreamedHttpRequest(body.protocolVersion(), body.method(), body.uri(), publisher)
              val _ = measured.headers().set(body.headers())
              request.withUnderlying(measured)
            case _ => request
        case _ => request
    }

  private def served(limit: Long)(use: (SyncBackend, Int, Composition, Files, AtomicLong) -> Unit): Unit =
    TestDatabase.scratch("m4_upload_bound") { settings =>
      TestDatabase.opened(settings, Instance.Holder("ingest-upload-suite")) { database =>
        value(Files.temporary(Location.IngestOriginals) {
          val files = summon[Files]
          val sources = LibraryOracleServer.stored(database)
          val jobs = JobService(
            database.transactor,
            PostgresJobRepository(),
            TestComposition.clock,
            Ids(TestComposition.clock, Random(17))
          )
          val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no loopback"))
          val composition = TestComposition(
            LibraryOracleServer.bundled + s"\nhistmersion.limits.upload-bytes=$limit\n",
            Vector(loopback),
            TestComposition.owner,
            jobService = Some(jobs)
          ).serving(
            sources = sources,
            findings = FindingService(database.transactor, PostgresFindingRepository(), sources),
            citations = CitationService(
              database.transactor,
              PostgresEdgeRepository(),
              CitationService.Site(
                sources,
                Articles.none,
                depth = LibraryOracleServer.settings.graph.depth,
                deepest = LibraryOracleServer.settings.graph.maxDepth
              )
            ),
            originals = StoredOriginals(files, Files.inMemory(Location.Spool))
          )
          val read = AtomicLong(0L)
          val site = Site(composition, files)
          Scope.supervisedWith(site) {
            val composition = site.composition
            val files = site.files
            val binding = summon[Scope].lendingWith(composition)(
              NettySyncServer(
                composition.options.prependInterceptor(metered(read)),
                NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio)
              ).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
            )
            val client = DefaultSyncBackend()
            try use(client, binding.port, composition, files, read)
            finally client.close()
          }
        })
      }
    }

  private def health(client: SyncBackend, port: Int): Unit =
    val answer = basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/health")).send(client)
    assertEquals(answer.code.code, 200, answer.body.merge)

  private def endless(port: Int, plan: EndlessUpload.Plan): EndlessUpload =
    Scope.supervised {
      val ended = CountDownLatch(1)
      val running = Scope.fork {
        try EndlessUpload.to(port, plan)
        finally ended.countDown()
      }
      assert(ended.await(5, TimeUnit.SECONDS), "the server did not stop the endless upload within five seconds")
      running.join()
    }

  Vector(false, true).foreach { multipart =>
    test(s"an endless ${if multipart then "multipart" else "raw"} upload is cut off at the transport cap"):
      val limit = 65536L
      served(limit) { (client, port, composition, files, read) =>
        health(client, port)
        val result = endless(
          port,
          EndlessUpload.Plan(
            path = "/api/ingest?citekey=zqa_endless&filename=paper.bin",
            Vector("Content-Type" -> (if multipart then s"multipart/form-data; boundary=$boundary"
                                      else "application/octet-stream")),
            bufferBytes,
            1L << 30,
            2.seconds,
            prefix = if multipart then prefix else ""
          )
        )
        assert(
          result.ending == EndlessUpload.Ending.Answered(
            Status(413)
          ) || result.ending == EndlessUpload.Ending.PeerClosed,
          result.toString
        )
        val consumed = read.get()
        assert(consumed > limit, s"refused before the cap: $consumed; ${result.toString}")
        assert(consumed <= limit + bufferBytes, s"read $consumed bytes at limit $limit; ${result.toString}")
        assert(result.sent < (1L << 30), result.toString)
        assertEquals(value(files.list(Key.Root)), Vector.empty)
        assertEquals(composition.jobs.counts, Right(Job.Counts.none))
        health(client, port)
        assertEquals(read.get(), consumed)
        assertEquals(value(files.list(Key.Root)), Vector.empty)
        assertEquals(composition.jobs.counts, Right(Job.Counts.none))
        val accepted = basicRequest
          .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/ingest?citekey=zqa_after&filename=paper.bin"))
          .contentType("application/octet-stream")
          .body("after refusal")
          .send(client)
        assertEquals(accepted.code.code, 202, accepted.body.merge)
      }
  }

  test("for every upload cap, valid nonempty raw and multipart bodies are accepted iff they fit"):
    val caps = Gen.frequency(
      1 -> Gen.oneOf(1, 2, 8191, 8192, 8193, 65536),
      3 -> Gen.chooseNum(1, 131072)
    )
    val law = Prop.forAll(caps, Gen.chooseNum(1, 16384)) { (limit, excess) =>
      served(limit.toLong) { (client, port, composition, files, _) =>
        Vector(false, true).foreach { multipart =>
          val minimum = if multipart then prefix.length + suffix.length + 1 else 1
          Vector(limit - 1, limit, limit + 1, limit + excess, minimum).filter(_ >= minimum).distinct.foreach { size =>
            val body = if multipart then prefix + "x" * (size - prefix.length - suffix.length) + suffix else "x" * size
            assertEquals(body.length, size)
            val beforeFiles = value(files.list(Key.Root))
            val beforeJobs = composition.jobs.counts
            val answer = basicRequest
              .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/ingest?citekey=zqa_law&filename=paper.bin&force=true"))
              .contentType(if multipart then s"multipart/form-data; boundary=$boundary" else "application/octet-stream")
              .body(ByteArrayInputStream(body.getBytes(US_ASCII)))
              .send(client)
            assertEquals(
              answer.code.code,
              if size <= limit then 202 else 413,
              s"limit=$limit size=$size multipart=$multipart: ${answer.body.merge}"
            )
            if size > limit then
              assertEquals(value(files.list(Key.Root)), beforeFiles)
              assertEquals(composition.jobs.counts, beforeJobs)
          }
        }
        health(client, port)
      }
      true
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(20).withWorkers(1), law)
    assert(result.passed, result.toString)
