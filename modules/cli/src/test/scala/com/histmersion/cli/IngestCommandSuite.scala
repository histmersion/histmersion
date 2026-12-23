package com.histmersion
package cli

import api.kernel.operation.Command
import api.library.ingest.IngestOperations
import cli.kernel.{Exit, FileAccess, Shell, Transport}
import util.console.Console
import util.settings.Cli

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
import scala.collection.mutable.ArrayBuffer

final class IngestCommandSuite extends FunSuite:
  private def reach: Shell.Reach = Shell.Reach(server = Some("http://127.0.0.1:1"), key = None)
  private def listing: String = writeToString(
    Command.Listing(
      Vector(IngestOperations.command(IngestOperations.Upload), IngestOperations.command(IngestOperations.Reocr))
    )
  )

  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text

  private val accepted =
    """{"jobId":"0190a2b4-0000-7000-8000-000000000001","citekey":"zz_scan1999","status":"queued","sha256":null}"""

  private def job(status: String): String =
    s"""{"id":"0190a2b4-0000-7000-8000-000000000001","kind":"ingest","status":"$status","citekey":"zz_scan1999",""" +
      """"progress":null,"problems":null,"sha256":null,"createdAt":"2026-12-05T10:15:30Z",""" +
      """"updatedAt":"2026-12-05T10:15:30Z","acquireItem":null,"detail":null}"""

  final private class Server extends Transport:
    val sent: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    val uploaded: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    val bodies: ArrayBuffer[String] = ArrayBuffer.empty
    private val states = Iterator("running", "done")
    def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer] =
      sent += request
      request.url.path.lastOption match
        case Some("commands") => Right(Transport.Answer(200, listing))
        case Some("reocr")    => Right(Transport.Answer(202, accepted))
        case _                => Right(Transport.Answer(200, job(states.nextOption().getOrElse("done"))))
    override def upload(
        request: Transport.Request,
        source: FileAccess.Source^
    ): Either[Transport.Unreachable, Transport.Answer] =
      @tailrec def drained(read: Vector[Byte]): Vector[Byte] = source.next() match
        case Right(Some(chunk)) => drained(read ++ chunk)
        case Right(None)        => read
        case Left(_)            => read
      uploaded += request
      bodies += drained(Vector.empty).map(_.toChar).mkString
      Right(Transport.Answer(202, accepted))

  private def files: FileAccess = new FileAccess:
    override def source[A](path: String)(work: FileAccess.Source^ => Either[String, A]): Either[String, A] =
      if path != "scans/zz.pdf" then Left(s"cannot read: $path")
      else
        val chunks = AtomicReference(Vector(Vector[Byte](37, 80, 68, 70)))
        work(new FileAccess.Source:
          def next(): Either[String, Option[Vector[Byte]]] = Right(chunks.getAndUpdate(_.drop(1)).headOption))
    def prepare(directory: String): Either[String, Unit] = Left(directory)
    def read(path: String): Either[String, FileAccess.Note] = Left(path)
    def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] = Left(directory)
    def write(directory: String, relative: String, text: String): Either[String, Unit] = Left(directory)

  private def following: JobFollowing =
    JobFollowing.every(
      Cli.Following(
        timeout = Cli.Following.Timeout(60L),
        poll = Cli.Following.Poll(1000L),
        backoff = Cli.Following.Backoff(30L),
        failedPolls = Cli.Following.FailedPolls(5)
      ),
      new JobFollowing.Pause:
        def pause(period: Duration): Unit =
          val _ = period
    )

  test("ingest uploads the local file with its citekey, quality and the source's description as parameters"):
    val server = Server()
    given Recorded = Recorded()
    val exit = Shell(server, reach, Shell.Rendering.raw, files).run(
      Vector(
        "ingest",
        "file",
        "scans/zz.pdf",
        "--citekey",
        "zz_scan1999",
        "--quality",
        "--title",
        "A walled city",
        "--author",
        "Ada Writer",
        "--author",
        "Bo Reader",
        "--year",
        "1999",
        "--doi",
        "10.1000/zz",
        "--no-wait"
      )
    )
    assertEquals(exit, Exit.Done)
    val request = server.uploaded.headOption.getOrElse(fail("nothing uploaded"))
    assertEquals(server.bodies.toVector, Vector("%PDF"))
    assertEquals(request.url.path.mkString("/"), "api/ingest")
    val parameters = request.url.params.toMultiSeq.toMap
    assertEquals(parameters.get("citekey"), Some(Seq("zz_scan1999")))
    assertEquals(parameters.get("quality"), Some(Seq("true")))
    assertEquals(parameters.get("title"), Some(Seq("A walled city")))
    assertEquals(parameters.get("author"), Some(Seq("Ada Writer", "Bo Reader")))
    assertEquals(parameters.get("year"), Some(Seq("1999")))
    assertEquals(parameters.get("doi"), Some(Seq("10.1000/zz")))

  test("ingest follows the job it queued until it is done, and an unreadable file uploads nothing"):
    val server = Server()
    val recorded = Recorded()
    given Recorded = recorded
    val shell = Shell(server, reach, Shell.Rendering.raw, files, following)
    assertEquals(shell.run(Vector("ingest", "file", "scans/zz.pdf", "--citekey", "zz_scan1999")), Exit.Done)
    assert(server.sent.exists(_.url.path.lastOption.contains("0190a2b4-0000-7000-8000-000000000001")))
    assert(recorded.problems.exists(_.contains("queued")), recorded.problems.toString)
    assertNotEquals(shell.run(Vector("ingest", "file", "missing.pdf", "--citekey", "zz_x2000")), Exit.Done)
    assertEquals(server.uploaded.size, 1)

  test("reocr queues the OCR of the stored original, with quality, and follows it"):
    val server = Server()
    given Recorded = Recorded()
    val exit = Shell(server, reach, Shell.Rendering.raw, files, following)
      .run(Vector("reocr", "zz_scan1999", "--quality"))
    assertEquals(exit, Exit.Done)
    val asked = server.sent.find(_.url.path.lastOption.contains("reocr")).getOrElse(fail("no reocr"))
    assertEquals(asked.url.toString, "http://127.0.0.1:1/api/sources/zz_scan1999/reocr?quality=true")
