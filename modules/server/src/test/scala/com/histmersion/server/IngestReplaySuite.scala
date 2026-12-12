package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.api.library.ingest.Ingest as WireIngest
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.ingest.Ingest
import com.histmersion.domain.library.oracle.LibraryOracle
import com.histmersion.domain.library.sources.{Samples, Source}
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.jobs.Job
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import java.nio.charset.StandardCharsets.US_ASCII
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{HeaderNames, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class IngestReplaySuite extends FunSuite:
  private def fixture(name: String): Array[Byte] =
    val stream = getClass.getClassLoader.getResourceAsStream(s"ingest/$name.pdf")
    try stream.readAllBytes()
    finally stream.close()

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
      LibraryOracleServer.bundled + s"\nhistmersion.limits.upload-bytes=$limit\n",
      Vector(network),
      TestComposition.owner,
      ingestItems = items
    )
    val composition = test.composition
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options)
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

  test("master's upload responses, stored originals and queued job context replay over HTTP"):
    val blocks =
      OracleAnswer.blocks(LibraryOracle.resource("ingest.txt")).map(block => block.name -> block.answer).toMap
    def expected(name: String): String = blocks.getOrElse(name, fail(s"no oracle step $name"))
    served { (client, port, composition, test, closed) =>
      def accepted(name: String, query: String, bytes: Array[Byte]): WireIngest.Accepted =
        val (status, body) = upload(client, port, query, bytes)
        val oracle = expected(name).split("\njob: ", 2)
        assertEquals(OracleAnswer(Map.empty).of(status, body), oracle(0))
        val result = readFromString[WireIngest.Accepted](body)
        val jobId: Id[Job] = Id.lift[Job].carried(result.jobId)
        val job = composition.jobs.find(jobId).getOrElse(fail("no recorded job"))
        val theirs = readFromString[Json](oracle(1).stripPrefix("200 ")).asObject
          .map(_.fields.toMap)
          .getOrElse(fail("no oracle job"))
        assertEquals(theirs.get("kind").flatMap(_.asString), Some(job.kind.shown))
        assertEquals(
          theirs.get("citekey").flatMap(_.asString),
          composition.ingestQueue.context(job).map(_.citekey.shown)
        )
        assertEquals(theirs.get("sha256").flatMap(_.asString), composition.ingestQueue.context(job).map(_.sha256.shown))
        assertEquals(
          theirs.get("acquireItem").flatMap(_.asNumber).flatMap(_.toInt),
          composition.ingestQueue.context(job).flatMap(_.acquireItem).map(_.shown.toInt)
        )
        assertEquals(
          composition.ingestQueue.pending(jobId).map(_.original.sha256),
          result.sha256.map(Source.Sha256.lift.carried(_))
        )
        val shown =
          basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/jobs/${result.jobId.shown}")).send(client)
        assertEquals(shown.code.code, 200)
        val recorded =
          readFromString[Json](shown.body.merge).asObject.map(_.fields.toMap).getOrElse(fail("no job answer"))
        assertEquals(recorded.get("citekey").flatMap(_.asString), Some(result.citekey.shown))
        assertEquals(recorded.get("sha256").flatMap(_.asString), result.sha256.map(_.shown))
        assertEquals(
          recorded.get("acquireItem").flatMap(_.asString),
          composition.ingestQueue.context(job).flatMap(_.acquireItem).map(_.shown)
        )
        result

      val bytes = fixture("zq-upload")
      val first = accepted(name = "upload zqa_upload", query = "citekey=zqa_upload&filename=zq-upload.pdf", bytes)
      completed(test, first)
      assertEquals(upload(client, port, "citekey=zqa_dup&filename=zq-upload.pdf", bytes)._1, 409)
      val _ =
        accepted(
          name = "upload the same bytes as zqa_dup --force",
          query = "citekey=zqa_dup&filename=zq-upload.pdf&force=true",
          bytes
        )
      assertEquals(upload(client, port, "citekey=zqa_empty", Array.emptyByteArray)._1, 400)
      assertEquals(upload(client, port, "citekey=Bad%20Key", bytes)._1, 400)
      val _ = accepted(
        name = "upload zqa_ledger --acquire-item",
        query = "citekey=zqa_ledger&filename=ledger.pdf&acquireItem=2",
        fixture("ledger")
      )
      closed.set(true)
      assertEquals(upload(client, port, "citekey=zqa_ledger2&acquireItem=2", fixture("ledger"))._1, 409)
      assertEquals(upload(client, port, "citekey=zqa_ledger3&acquireItem=99999", fixture("ledger"))._1, 404)

      val original = basicRequest
        .get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/zqa_upload/original"))
        .response(asByteArrayAlways)
        .send(client)
      assertEquals(original.body.toVector, bytes.toVector)
      assertEquals(original.header(HeaderNames.ContentType), Some("application/pdf"))
      assertEquals(original.header("X-Content-Type-Options"), Some("nosniff"))
      val sha = first.sha256.map(_.shown.take(16)).getOrElse(fail("no sha256"))
      val line =
        s"${original.code.code} ${original.body.length} bytes, sha256 $sha, ${original.header(HeaderNames.ContentDisposition).getOrElse(fail("no disposition"))}"
      assertEquals(line, expected("original zqa_upload"))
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
