package com.histmersion
package server

import api.library.ingest.Ingest as WireIngest
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.ingest.{Converter, Ingest}
import domain.library.sources.{Samples, Source}
import kernel.boundary.text.Show.shown
import util.http.Status
import util.http.fixtures.EndlessUpload
import util.jobs.Job
import util.nonempty.NonEmptyVector
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{HeaderNames, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.US_ASCII
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicBoolean

import scala.concurrent.duration.*

final class UploadIngestSuite extends FunSuite:
  private def fixture(name: String): Array[Byte] =
    val stream = getClass.getClassLoader.getResourceAsStream(s"ingest/$name.pdf")
    try stream.readAllBytes()
    finally stream.close()

  private def digest(bytes: Array[Byte]): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

  private def served[A](
      use: (SyncBackend, Int, Composition, TestComposition, AtomicBoolean) -> A,
      limit: Long = 268435456L
  ): A =
    val closed = AtomicBoolean(false)
    val items = new Ingest.Queue.Items:
      def check(item: Ingest.Item): Either[Problems, Unit] =
        if item != Ingest.Item(2) then Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item)))
        else if closed.get() then
          Left(
            NonEmptyVector.one(
              Ingest.Problem.WrongItem(item, state = Ingest.State("done"), wanted = Ingest.State("open"))
            )
          )
        else Right(())
    val network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val test = TestComposition(
      TestComposition.bundled + s"\nhistmersion.limits.upload-bytes=$limit\n",
      Vector(network),
      TestComposition.owner,
      ingestItems = items
    )
    val composition = test.composition
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options, composition.transport(Serving.netty))
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(composition.served.toList)
          .start()
      )
      val client = DefaultSyncBackend()
      try use(client, binding.port, composition, test, closed)
      finally client.close()
    }

  private def upload(client: SyncBackend, port: Int, query: String, bytes: Array[Byte]): (Int, String) =
    val response = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/ingest?$query"))
      .contentType("application/octet-stream")
      .body(bytes)
      .send(client)
    (response.code.code, response.body.merge)

  private def completed(test: TestComposition, accepted: WireIngest.Accepted): Unit =
    val key = Citekey.lift.parsed(accepted.citekey).getOrElse(fail("no citekey"))
    val source = Samples.bare
      .modify(_.citekey)
      .setTo(key)
      .modify(_.sha256)
      .setTo(accepted.sha256.map(Source.Sha256.lift.carried(_)))
    val _ =
      test.library.updateAndGet((library: LibraryState) => library.modify(_.sources).using(_.updated(key, source)))

  test("raw and multipart bodies without an ending are refused while the sender is still uploading"):
    served(
      use = { (_, port, _, _, _) =>
        Vector(
          "application/octet-stream",
          "multipart/form-data; boundary=zz-never-ends"
        ).foreach { contentType =>
          val result = EndlessUpload.to(
            port,
            EndlessUpload.Plan(
              path = "/api/ingest?citekey=zz_endless&filename=never.pdf",
              headers = Vector("Content-Type" -> contentType),
              chunkBytes = 4096,
              ceiling = 67108864L,
              stall = 5.seconds
            )
          )
          assert(result.sent < 1048576L, s"$contentType: the server read ${result.sent.toString} bytes before refusing")
          result.ending match
            case EndlessUpload.Ending.Answered(status) => assertEquals(status, Status(413))
            case EndlessUpload.Ending.PeerClosed       => ()
            case EndlessUpload.Ending.Stalled          =>
              fail(s"the server stopped reading without refusing, after ${result.sent.toString} bytes")
            case EndlessUpload.Ending.Unstopped =>
              fail(s"the server read ${result.sent.toString} bytes without refusing")
        }
      },
      limit = 8192L
    )

  test("an upload queues its job with the asked citekey, item and digest; refusals queue nothing; originals follow"):
    served { (client, port, composition, test, closed) =>
      def accepted(query: String, bytes: Array[Byte], citekey: String, item: Option[Int]): WireIngest.Accepted =
        val (status, body) = upload(client, port, query, bytes)
        assertEquals(status, 202, body)
        val result = readFromString[WireIngest.Accepted](body)
        assertEquals(result.citekey.shown, citekey)
        assertEquals(result.status.shown, "queued")
        assertEquals(result.sha256.map(_.shown), Some(digest(bytes)))
        val jobId: Id[Job] = Id.lift[Job].carried(result.jobId)
        val job = composition.jobs.find(jobId).getOrElse(fail("no recorded job"))
        assertEquals(job.kind.shown, "ingest")
        val context = composition.ingestQueue.context(job).getOrElse(fail("no job context"))
        assertEquals(context.citekey.shown, citekey)
        assertEquals(context.sha256.shown, digest(bytes))
        assertEquals(context.acquireItem.map(_.shown.toInt), item)
        assertEquals(
          composition.ingestQueue.pending(jobId).map(_.original.sha256.shown),
          Some(digest(bytes))
        )
        val shown =
          basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/jobs/${result.jobId.shown}")).send(client)
        assertEquals(shown.code.code, 200)
        val recorded =
          readFromString[Json](shown.body.merge).asObject.map(_.fields.toMap).getOrElse(fail("no job answer"))
        assertEquals(recorded.get("kind").flatMap(_.asString), Some("ingest"))
        assertEquals(recorded.get("citekey").flatMap(_.asString), Some(citekey))
        assertEquals(recorded.get("sha256").flatMap(_.asString), Some(digest(bytes)))
        assertEquals(recorded.get("acquireItem").flatMap(_.asString), item.map(_.toString))
        result
      def refused(query: String, bytes: Array[Byte], status: Int): Unit =
        val before = composition.jobs.counts
        assertEquals(upload(client, port, query, bytes)._1, status, query)
        assertEquals(composition.jobs.counts, before, query)

      val bytes = fixture("zq-upload")
      val first =
        accepted(query = "citekey=zqa_upload&filename=zq-upload.pdf", bytes, citekey = "zqa_upload", item = None)
      completed(test, first)
      refused("citekey=zqa_dup&filename=zq-upload.pdf", bytes, 409)
      val forced =
        accepted(query = "citekey=zqa_dup&filename=zq-upload.pdf&force=true", bytes, citekey = "zqa_dup", item = None)
      assertEquals(forced.sha256, first.sha256)
      refused("citekey=zqa_empty", Array.emptyByteArray, 400)
      refused("citekey=Bad%20Key", bytes, 400)
      val ledger = fixture("ledger")
      val _ = accepted(
        query = "citekey=zqa_ledger&filename=ledger.pdf&acquireItem=2",
        ledger,
        citekey = "zqa_ledger",
        item = Some(2)
      )
      closed.set(true)
      refused("citekey=zqa_ledger2&acquireItem=2", ledger, 409)
      refused("citekey=zqa_ledger3&acquireItem=99999", ledger, 404)

      val original = basicRequest
        .get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/zqa_upload/original"))
        .response(asByteArrayAlways)
        .send(client)
      assertEquals(original.code.code, 200)
      assertEquals(original.body.toVector, bytes.toVector)
      assertEquals(original.header(HeaderNames.ContentType), Some("application/pdf"))
      assertEquals(original.header("X-Content-Type-Options"), Some("nosniff"))
      assertEquals(original.header(HeaderNames.ContentDisposition), Some("""attachment; filename="zqa_upload.pdf""""))
      val missing = Samples.tell.modify(_.citekey).setTo(Citekey("zqa_nodoi")).modify(_.sha256).setTo(None)
      val _ = test.library.updateAndGet((library: LibraryState) =>
        library.modify(_.sources).using(_.updated(missing.citekey, missing))
      )
      val absent =
        basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/zqa_nodoi/original")).send(client)
      assertEquals(absent.code.code, 404)
      val renamed = basicRequest
        .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/zqa_upload/rename"))
        .contentType("application/json")
        .body("""{"newCitekey":"zqa2026_renamed"}""")
        .send(client)
      assertEquals(renamed.code.code, 200)
      val former = basicRequest
        .get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/zqa_upload/original"))
        .response(asByteArrayAlways)
        .send(client)
      assertEquals(former.body.toVector, bytes.toVector)
      assertEquals(
        former.header(HeaderNames.ContentDisposition),
        Some("""attachment; filename="zqa2026_renamed.pdf"""")
      )
      val deletion = Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/zqa2026_renamed/delete")
      assertEquals(
        basicRequest.post(deletion).contentType("application/json").body("""{"apply":false}""").send(client).code.code,
        200
      )
      val hash = first.sha256.map(Source.Sha256.lift.carried(_)).getOrElse(fail("no sha256"))
      assert(composition.originals.read(hash).exists(_.nonEmpty))
      assertEquals(
        basicRequest.post(deletion).contentType("application/json").body("""{"apply":true}""").send(client).code.code,
        200
      )
      assertEquals(composition.originals.read(hash), Right(None))
    }

  test("multipart accepts the file and form fields and refuses repeated parts"):
    served { (client, port, composition, _, _) =>
      val boundary = "histmersion-fixture-boundary"
      def part(name: String, text: String): String =
        s"--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$text\r\n"
      val body = part(name = "citekey", text = "zqa_multipart") + part(name = "force", text = "true") + part(
        name = "acquireItem",
        text = "2"
      ) +
        s"--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"paper.PDF\"\r\nContent-Type: application/pdf\r\n\r\n%PDF fixture\r\n--$boundary--\r\n"
      val response = basicRequest
        .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/ingest"))
        .contentType(s"multipart/form-data; boundary=$boundary")
        .body(body)
        .send(client)
      assertEquals(response.code.code, 202)
      val accepted = readFromString[WireIngest.Accepted](response.body.merge)
      assertEquals(accepted.citekey.shown, "zqa_multipart")
      val jobId: Id[Job] = Id.lift[Job].carried(accepted.jobId)
      assertEquals(
        composition.jobs.find(jobId).map(composition.ingestQueue.context).map(_.flatMap(_.acquireItem)),
        Right(Some(Ingest.Item(2)))
      )
      val repeated = part(name = "citekey", text = "zqa_again") + body
      val refused = basicRequest
        .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/ingest"))
        .contentType(s"multipart/form-data; boundary=$boundary")
        .body(repeated)
        .send(client)
      assertEquals(refused.code.code, 400)
    }

  test("quality asks for the slow OCR from the query, a form part or the local body, and defaults to the fast one"):
    served { (client, port, composition, _, _) =>
      def queued(status: Int, body: String): Option[Converter.Quality] =
        assertEquals(status, 202, body)
        val accepted = readFromString[WireIngest.Accepted](body)
        composition.ingestQueue.pending(Id.lift[Job].carried(accepted.jobId)).map(_.asked.quality)
      def posted(path: String, contentType: String, body: Array[Byte]): (Int, String) =
        val response = basicRequest
          .post(Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
          .contentType(contentType)
          .body(body)
          .send(client)
        (response.code.code, response.body.merge)
      val (slow, slowBody) = upload(client, port, "citekey=zqa_slow&quality=true", "slow".getBytes(US_ASCII))
      assertEquals(queued(slow, slowBody), Some(Converter.Quality.High))
      val (fast, fastBody) = upload(client, port, "citekey=zqa_fast", "fast".getBytes(US_ASCII))
      assertEquals(queued(fast, fastBody), Some(Converter.Quality.Fast))
      val boundary = "zz-quality"
      def form(quality: String, bytes: String): Array[Byte] =
        (s"--$boundary\r\nContent-Disposition: form-data; name=\"citekey\"\r\n\r\nzqa_form\r\n" +
          s"--$boundary\r\nContent-Disposition: form-data; name=\"quality\"\r\n\r\n$quality\r\n" +
          s"--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"form.pdf\"\r\n\r\n$bytes\r\n" +
          s"--$boundary--\r\n").getBytes(US_ASCII)
      val multipart = s"multipart/form-data; boundary=$boundary"
      val (formed, formedBody) =
        posted(path = "/api/ingest", contentType = multipart, body = form(quality = "true", bytes = "form"))
      assertEquals(queued(formed, formedBody), Some(Converter.Quality.High))
      val malformed = form(quality = "maybe", bytes = "maybe")
      assertEquals(posted(path = "/api/ingest", contentType = multipart, body = malformed)._1, 400)
      val local = """{"citekey":"zqa_local","base64":"bG9jYWw=","quality":true}"""
      val (inline, inlineBody) =
        posted(path = "/api/ingest/local", contentType = "application/json", body = local.getBytes(US_ASCII))
      assertEquals(queued(inline, inlineBody), Some(Converter.Quality.High))
    }

  test("the configured cap refuses raw and multipart uploads with unknown lengths"):
    served(
      use = (client, port, composition, _, _) =>
        Vector("application/octet-stream", "multipart/form-data; boundary=unfinished").foreach { contentType =>
          val part = "--unfinished\r\nContent-Disposition: form-data; name=\"file\"; filename=\"large.pdf\"\r\n\r\n"
          val input = ByteArrayInputStream((part + "x" * 2048).getBytes(US_ASCII))
          val response = basicRequest
            .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/ingest?citekey=zqa_capped"))
            .contentType(contentType)
            .body(input)
            .send(client)
          assertEquals(response.code.code, 413)
        }
        assertEquals(composition.jobs.counts, Right(Job.Counts.none))
      ,
      limit = 1024L
    )

  test("originals declare the stored kind and download protections"):
    served { (client, port, _, test, _) =>
      Vector("epub" -> "application/epub+zip", "unknown" -> "application/octet-stream").foreach {
        (extension, mediaType) =>
          val key = s"zqa_$extension"
          val (status, body) =
            upload(client, port, s"citekey=$key&filename=document.$extension", extension.getBytes(US_ASCII))
          assertEquals(status, 202)
          completed(test, readFromString[WireIngest.Accepted](body))
          val response = basicRequest
            .get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/$key/original"))
            .response(asByteArrayAlways)
            .send(client)
          assertEquals(response.code.code, 200)
          assertEquals(response.header(HeaderNames.ContentType), Some(mediaType))
          assertEquals(
            response.header(HeaderNames.ContentDisposition),
            Some(s"attachment; filename=\"$key.$extension\"")
          )
          assertEquals(response.header("X-Content-Type-Options"), Some("nosniff"))
      }
    }
