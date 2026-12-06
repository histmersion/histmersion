package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.api.library.ingest.Ingest as WireIngest
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.ingest.{Converter, Originals, Worker}
import com.histmersion.domain.library.oracle.LibraryOracle
import com.histmersion.domain.library.sources.{Body, Samples}
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.jobs.Job
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite
import scala.compiletime.asMatchable
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

final class OcrReplaySuite extends FunSuite:
  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)

  test("master's re-OCR acceptance and refusals replay with a stub converter"):
    val blocks =
      OracleAnswer.blocks(LibraryOracle.resource("ingest.txt")).map(block => block.name -> block.answer).toMap
    def expected(name: String): String = blocks.getOrElse(name, fail(s"no oracle step $name"))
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
    val test = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner)
    val composition = test.converting(converter)
    val worker = composition.ingestQueue.asMatchable match
      case worker: Worker => worker
      case _              => fail("no worker")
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
        val oracle = expected("reocr zqa_upload --quality").split("\njob: ", 2)
        assertEquals(OracleAnswer(Map.empty).of(response.code.code, response.body.merge), oracle(0))
        val accepted = readFromString[WireIngest.Accepted](response.body.merge)
        val id: Id[Job] = Id.lift[Job].carried(accepted.jobId)
        val done = worker.process(id)(using writer).getOrElse(fail("no reocr completion"))
        val theirs =
          readFromString[Json](oracle(1).stripPrefix("200 ")).asObject.map(_.fields.toMap).getOrElse(fail("no job"))
        assertEquals(theirs.get("kind").flatMap(_.asString), Some(done.kind.shown))
        assertEquals(theirs.get("citekey").flatMap(_.asString), done.context.citekey.map(_.shown))
        assertEquals(theirs.get("sha256").flatMap(_.asString), done.context.sha256.map(_.shown))
        assertEquals(theirs.get("status").flatMap(_.asString), Some("done"))
        assert(Stage.same(one = done.stage, other = Stage.Done))
        assertEquals(theirs.get("progress").flatMap(_.asString).map(_.takeWhile(_ != ',')), done.progress.map(_.shown))
        assertEquals(calls.get(), Vector(Converter.Quality.Fast, Converter.Quality.High))
        assertEquals(composition.sources.get(before.citekey), Right(before))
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
        val refused = basicRequest.post(Uri.unsafeParse(s"$base/api/sources/zqa_nodoi/reocr")).send(client)
        val theirsError = readFromString[Json](expected("reocr zqa_nodoi (no original)").drop(4))
        val oursError = readFromString[Json](refused.body.merge)
        def message(json: Json): Option[String] = json.asObject
          .flatMap(_.fields.toMap.get("problems"))
          .flatMap(_.asArray)
          .flatMap(_.headOption)
          .flatMap(_.asObject)
          .flatMap(_.fields.toMap.get("text"))
          .flatMap(_.asString)
        assertEquals(message(oursError), message(theirsError))
      finally client.close()
    }
