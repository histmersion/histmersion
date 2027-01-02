package com.histmersion
package server

import api.library.ingest.Ingest as WireIngest
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.ingest.{Converter, Originals}
import domain.library.sources.{Body, Samples, Source}
import kernel.boundary.text.Show.shown
import util.jobs.Job
import util.jobs.verified.Stage
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Clock, Duration}
import java.util.concurrent.atomic.AtomicReference

final class ReocrSuite extends FunSuite:
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)

  test(
    "a re-OCR of an upload is accepted, runs at high quality and keeps the enrichment; without an original it is refused"
  ):
    val calls = AtomicReference(Vector.empty[Converter.Quality])
    val converter = new Converter:
      def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
        val _ = calls.updateAndGet(_ :+ quality)
        Right(
          Converter.Document(
            Body.Text("# Converted\n\nA synthetic reading.\n"),
            Converter.Pages(2),
            Converter.Images(1)
          )
        )
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val test = TestLibraryComposition.Boot(TestLibraryDefaults.bundled, Vector(loopback), TestLibraryDefaults.owner)
    val composition = test.converting(converter)
    val worker = composition.ingestQueue
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val client = DefaultSyncBackend()
      try
        val base = s"http://127.0.0.1:${binding.port}"
        val stream = getClass.getClassLoader.getResourceAsStream("ingest/zq-upload.pdf")
        val bytes = try stream.readAllBytes()
        finally stream.close()
        val upload = basicRequest
          .post(Uri.unsafeParse(s"$base/api/ingest?citekey=zqa_upload&filename=zq-upload.pdf"))
          .contentType("application/octet-stream")
          .body(bytes)
          .send(client)
        assertEquals(upload.code.code, 202)
        val first = readFromString[WireIngest.Accepted](upload.body.merge)
        val firstId: Id[Job] = Id.lift[Job].carried(first.jobId)
        val _ = worker.process(firstId)(using writer).getOrElse(fail("no upload completion"))
        assertEquals(
          basicRequest
            .patch(Uri.unsafeParse(s"$base/api/sources/zqa_upload"))
            .contentType("application/json")
            .body("""{"summary":"A person's enrichment","tags":{"add":["synthetic"]}}""")
            .send(client)
            .code
            .code,
          200
        )
        val before = composition.sources.get(Citekey("zqa_upload")).getOrElse(fail("no source"))
        val response =
          basicRequest.post(Uri.unsafeParse(s"$base/api/sources/zqa_upload/reocr?quality=true")).send(client)
        assertEquals(response.code.code, 202, response.body.merge)
        val accepted = readFromString[WireIngest.Accepted](response.body.merge)
        assertEquals(accepted.citekey.shown, "zqa_upload")
        assertEquals(accepted.sha256.map(_.shown), before.sha256.map(_.shown))
        val id: Id[Job] = Id.lift[Job].carried(accepted.jobId)
        val done = worker.process(id)(using writer).getOrElse(fail("no reocr completion"))
        assertEquals(done.kind.shown, "reocr")
        assertEquals(worker.context(done).map(_.citekey.shown), Some("zqa_upload"))
        assertEquals(worker.context(done).map(_.sha256.shown), before.sha256.map(_.shown))
        assert(Stage.same(one = done.stage, other = Stage.Done))
        assertEquals(done.progress.map(_.shown), Some("2 page(s)"))
        assertEquals(calls.get(), Vector(Converter.Quality.Fast, Converter.Quality.High))
        val revised = before
          .modify(_.updated)
          .setTo(Source.Time.of(Clock.offset(TestLibraryDefaults.clock, Duration.ofNanos(1000L))))
        assertEquals(composition.sources.get(before.citekey), Right(revised))
        assertEquals(
          composition.sources.scan(before.citekey),
          Right(Some(Body.Text("# Converted\n\nA synthetic reading.\n")))
        )
        assert(composition.sources.body(before.citekey).exists(_.chunks.nonEmpty))
        val noOriginal = Samples.bare.modify(_.citekey).setTo(Citekey("zqa_nodoi")).modify(_.sha256).setTo(None)
        val _ = test.library.updateAndGet((library: LibraryState) =>
          library.modify(_.sources).using(_.updated(noOriginal.citekey, noOriginal))
        )
        Vector("zqa_nodoi" -> 400, "zqa_missing" -> 404).foreach { (key, status) =>
          val refused = basicRequest.post(Uri.unsafeParse(s"$base/api/sources/$key/reocr")).send(client)
          assertEquals(refused.code.code, status)
        }
        assertEquals(calls.get(), Vector(Converter.Quality.Fast, Converter.Quality.High))
      finally client.close()
    }
